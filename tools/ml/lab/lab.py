"""
PageNet Lab - a small local dashboard for training PageNet, and a corner-labelling page.
Standard library + what train.py already uses (numpy, Pillow, torch). Nothing leaves this computer.

  Reporter (used by train.py):   lab = Lab(run_dir, ...); lab.epoch(...); lab.poll()
  Dashboard / labelling server:  python3 lab/lab.py serve            -> http://127.0.0.1:8765
                                 python3 lab/lab.py serve --lan      (also from a phone on the same Wi-Fi)
  Labels -> real_aug.py format:  python3 lab/lab.py corners > corners.txt

Files
  lab_runs/<run>/progress.json   everything the dashboard shows (rewritten after every epoch)
  lab_runs/<run>/pred/<photo>.png  prediction overlay for every test photo (latest epoch)
  lab_runs/<run>/control.json    Pause / Resume / Stop / Export requests from the dashboard
  lab_runs/latest.txt            name of the newest run (the dashboard follows it)
  <photos>/labels/<photo>.json   {"quad": [[x,y] x4]} in photo pixels (TL, TR, BR, BL), or {"page": false}
"""
import argparse, random, glob, http.server, io, json, math, os, socketserver, sys, threading, time, urllib.parse

import numpy as np
from PIL import Image, ImageDraw, ImageOps

HERE = os.path.dirname(os.path.abspath(__file__))
ML = os.path.dirname(HERE)
DEFAULT_PHOTOS = os.path.normpath(os.path.join(ML, "..", "..", "tune"))
RUNS = os.path.join(ML, "lab_runs")
EXTS = (".jpg", ".jpeg", ".png")


# ----------------------------------------------------------------------------------------------- photos and labels

def list_photos(photos):
    if not os.path.isdir(photos):
        return []
    return sorted(f for f in os.listdir(photos) if f.lower().endswith(EXTS) and not f.startswith("."))


def safe_name(name):
    """A photo file name from the browser: no folders, must exist in the photo folder's list."""
    name = os.path.basename(urllib.parse.unquote(name or ""))
    return name if name and not name.startswith(".") and name.lower().endswith(EXTS) else None


def label_path(photos, name):
    return os.path.join(photos, "labels", os.path.splitext(name)[0] + ".json")


def split_path(photos):
    return os.path.join(photos, "labels", "split.json")


def load_split(photos):
    """Names of the held-out test photos (labels/split.json), or None when there is no split yet."""
    try:
        return set(json.load(open(split_path(photos)))["test"])
    except (OSError, ValueError, KeyError, TypeError):
        return None


def read_corners_txt(photos):
    """Older labels: corners.txt lines 'name ... C x0,y0,...,x3,y3' (normalised 0..1)."""
    out = {}
    for p in [os.path.join(photos, "corners.txt"), os.path.join(photos, "labels", "corners.txt")]:
        if not os.path.exists(p):
            continue
        for line in open(p, encoding="utf-8"):
            if " C " not in line:
                continue
            try:
                v = [float(t) for t in line.split(" C ")[1].split(",")]
                out[line.split()[0]] = np.array(v, np.float32).reshape(4, 2)
            except ValueError:
                pass
    return out


def load_label(photos, name, size=None, legacy=None):
    """-> ("page", quad Nx2 in photo pixels) | ("none", None) | (None, None)"""
    p = label_path(photos, name)
    if os.path.exists(p):
        try:
            d = json.load(open(p))
            if d.get("page") is False:
                return "none", None
            q = np.array(d["quad"], np.float32).reshape(4, 2)
            return "page", q
        except (ValueError, KeyError):
            return None, None
    stem = os.path.splitext(name)[0]
    if legacy and stem in legacy and size:
        return "page", legacy[stem] * np.array(size, np.float32)
    if os.path.basename(os.path.dirname(os.path.join(photos, name))) == "bg":
        return "none", None
    return None, None


def open_photo(path):
    im = Image.open(path)
    im = ImageOps.exif_transpose(im)  # same orientation as the browser shows
    return im.convert("RGB")


# ----------------------------------------------------------------------------------------------- the reporter

class Lab:
    """Writes progress.json + prediction PNGs for the dashboard, reads Pause/Stop/Export requests."""

    def __init__(self, name, args, device, params, photos=DEFAULT_PHOTOS, bg_dirs=None, data_counts=None):
        os.makedirs(RUNS, exist_ok=True)
        self.dir = os.path.join(RUNS, name)
        os.makedirs(os.path.join(self.dir, "pred"), exist_ok=True)
        open(os.path.join(RUNS, "latest.txt"), "w").write(name)
        self.photos = photos
        self.p = {
            "run": {"name": name, "started": time.strftime("%Y-%m-%d %H:%M"), "args": args, "device": device,
                    "params": params, "baseline": None},
            "status": "starting", "epoch": 0, "epochs": args.get("epochs", 0), "history": [], "best": None,
            "eta_sec": None, "test": {"items": []}, "data": data_counts or {}, "exports": [], "message": "",
        }
        self._ctl_mtime = 0
        self.paused = False
        # test photos: <photos>/*.jpg (labelled or not) + <photos>/bg/*.jpg (no page)
        legacy = read_corners_txt(photos)
        self.test = []
        held = load_split(photos)   # with a split, photos used for training (real_aug.py) are not test photos
        train_photos = 0
        for name_ in list_photos(photos):
            if held is not None and name_ not in held:
                train_photos += 1
                continue
            self._add_test(os.path.join(photos, name_), name_, legacy)
        for d in (bg_dirs if bg_dirs is not None else [os.path.join(photos, "bg")]):
            for name_ in list_photos(d)[:40]:
                self.test.append({"name": "bg/" + name_, "path": os.path.join(d, name_), "kind": "none", "quad": None})
        self.p["data"].update({
            "test_labelled": sum(1 for t in self.test if t["kind"] == "page"),
            "test_backgrounds": sum(1 for t in self.test if t["kind"] == "none"),
            "test_unlabelled": sum(1 for t in self.test if t["kind"] is None),
            "train_photos": train_photos if held is not None else None,
        })
        self.base = {}
        self.cbase = {}
        self.write()

    def _add_test(self, path, name, legacy):
        try:
            size = Image.open(path).size
            im = Image.open(path)
            o = ImageOps.exif_transpose(im)
            size = o.size
        except OSError:
            return
        kind, quad = load_label(self.photos, name, size, legacy)
        self.test.append({"name": name, "path": path, "kind": kind, "quad": quad})

    # -- writing
    def write(self):
        self.p["updated"] = time.time()
        tmp = os.path.join(self.dir, "progress.json.tmp")
        with open(tmp, "w") as f:
            json.dump(self.p, f)
        os.replace(tmp, os.path.join(self.dir, "progress.json"))

    def status(self, s, message=""):
        self.p["status"] = s
        self.p["message"] = message
        self.write()

    # -- evaluation on the test photos
    def _inputs(self):
        if not hasattr(self, "_x"):
            xs = []
            for t in self.test:
                im = open_photo(t["path"])
                t["size"] = im.size
                t["thumb"] = im.resize((192, 192), Image.BILINEAR)
                xs.append(np.asarray(im.resize((256, 256), Image.BILINEAR), np.float32) / 255.0)
                if t["kind"] == "page":
                    m = Image.new("L", (64, 64), 0)
                    W, H = im.size
                    ImageDraw.Draw(m).polygon([(x / W * 64, y / H * 64) for x, y in t["quad"]], fill=255)
                    t["gt"] = np.asarray(m) > 127
            self._x = np.stack(xs).transpose(0, 3, 1, 2) if xs else np.zeros((0, 3, 256, 256), np.float32)
        return self._x

    def predict(self, model, device):
        import torch
        x = self._inputs()
        out = []
        model.eval()
        with torch.no_grad():
            for i in range(0, len(x), 16):
                b = torch.from_numpy(x[i:i + 16]).to(device)
                out.append(torch.sigmoid(model(b)).float().cpu().numpy()[:, 0])
        return np.concatenate(out) if out else np.zeros((0, 64, 64), np.float32)

    def corners(self, prob):
        """Corner error (% of the diagonal) per labelled page photo, None for the others."""
        out = []
        for t, p in zip(self.test, prob):
            if t["kind"] == "page":
                W, H = t["size"]
                out.append(corner_error(mask_to_quad(p, W, H), t["quad"], W, H))
            else:
                out.append(None)
        return out

    def score(self, prob):
        s = []
        for t, p in zip(self.test, prob):
            pb = p > 0.5
            if t["kind"] == "page":
                inter = (pb & t["gt"]).sum(); uni = (pb | t["gt"]).sum()
                s.append(float(inter / max(1, uni)))
            elif t["kind"] == "none":
                s.append(float(1.0 - pb.mean()))
            else:
                s.append(None)
        return s

    def set_baseline(self, model, device, label="start"):
        if not self.test:
            return
        prob = self.predict(model, device)
        for t, sc, ce in zip(self.test, self.score(prob), self.corners(prob)):
            self.base[t["name"]] = sc
            self.cbase[t["name"]] = ce
        self.p["run"]["baseline"] = label
        self.write()

    def _overlay(self, t, p, sc):
        im = t["thumb"].copy().convert("RGBA")
        m = Image.fromarray((np.clip(p, 0, 1) * 255).astype(np.uint8)).resize((192, 192), Image.BILINEAR)
        blue = Image.new("RGBA", (192, 192), (59, 130, 246, 0))
        blue.putalpha(m.point(lambda v: int(v * 0.42)))
        im = Image.alpha_composite(im, blue)
        d = ImageDraw.Draw(im)
        if t["kind"] == "page":
            W, H = t["size"]
            pts = [(x / W * 192, y / H * 192) for x, y in t["quad"]]
            d.line(pts + [pts[0]], fill=(255, 255, 255, 230), width=2)
        col = (148, 163, 184) if sc is None else ((52, 211, 153) if sc >= 0.95 else ((251, 191, 36) if sc >= 0.9 else (248, 113, 113)))
        d.rectangle([0, 0, 191, 191], outline=col + (255,), width=4)
        safe = t["name"].replace("/", "__")
        im.convert("RGB").save(os.path.join(self.dir, "pred", os.path.splitext(safe)[0] + ".png"))
        return "pred/" + os.path.splitext(safe)[0] + ".png"

    # -- one epoch
    def epoch(self, ep, train_loss, val_loss, val_iou, lr, sec, model=None, device="cpu", is_best=False):
        h = self.p["history"]
        h.append({"epoch": ep, "train": round(train_loss, 5), "val": round(val_loss, 5), "iou": round(val_iou, 5),
                  "lr": lr, "sec": round(sec, 1)})
        self.p["epoch"] = ep
        if is_best or not self.p["best"]:
            self.p["best"] = {"epoch": ep, "iou": round(val_iou, 5), "val": round(val_loss, 5)}
        left = self.p["epochs"] - ep
        avg = sum(e["sec"] for e in h[-3:]) / len(h[-3:])
        self.p["eta_sec"] = int(left * avg)
        if model is not None and self.test:
            prob = self.predict(model, device)
            scores = self.score(prob)
            cerrs = self.corners(prob)
            items, better, worse, same, regress = [], 0, 0, 0, []
            for t, p, sc, ce in zip(self.test, prob, scores, cerrs):
                b = self.base.get(t["name"])
                png = self._overlay(t, p, sc)
                items.append({"name": t["name"], "kind": t["kind"], "score": sc, "base": b, "png": png,
                              "cerr": None if ce is None else round(ce, 2),
                              "cbase": None if self.cbase.get(t["name"]) is None else round(self.cbase[t["name"]], 2)})
                if sc is None or b is None:
                    continue
                d = sc - b
                if d > 0.01: better += 1
                elif d < -0.01:
                    worse += 1
                    if b >= 0.95: regress.append({"name": t["name"], "base": b, "score": sc})
                else: same += 1
            sc_page = [i["score"] for i in items if i["kind"] == "page"]
            sc_none = [i["score"] for i in items if i["kind"] == "none"]
            ce = [i["cerr"] for i in items if i["cerr"] is not None]
            cb = [i["cbase"] for i in items if i["cbase"] is not None]
            corner = None
            if ce:
                corner = {"mean": round(float(np.median(ce)), 2), "le2": sum(e <= 2 for e in ce), "le5": sum(e <= 5 for e in ce),
                          "n": len(ce)}
                if cb:
                    corner.update({"base_mean": round(float(np.median(cb)), 2), "base_le2": sum(e <= 2 for e in cb),
                                   "base_le5": sum(e <= 5 for e in cb)})
            self.p["test"] = {
                "items": items, "better": better, "worse": worse, "same": same, "regressions": regress,
                "mean_iou": round(float(np.mean(sc_page)), 5) if sc_page else None,
                "bg_clean": round(float(np.mean([s > 0.97 for s in sc_none])), 3) if sc_none else None,
                "corner": corner,
            }
        self.write()

    def exported(self, path, ep):
        self.p["exports"].append({"time": time.strftime("%H:%M:%S"), "path": os.path.relpath(path, ML), "epoch": ep})
        self.write()

    # -- requests from the dashboard
    def poll(self, on_export=None):
        """Returns "stop" when the dashboard asked to stop; blocks while paused."""
        cpath = os.path.join(self.dir, "control.json")
        while True:
            try:
                mt = os.path.getmtime(cpath)
            except OSError:
                mt = 0
            if mt and mt != self._ctl_mtime:
                self._ctl_mtime = mt
                try:
                    cmd = json.load(open(cpath)).get("cmd")
                except ValueError:
                    cmd = None
                if cmd == "pause":
                    self.paused = True; self.status("paused")
                elif cmd == "resume":
                    self.paused = False; self.status("training")
                elif cmd == "stop":
                    self.paused = False; self.status("stopping", "stopping after this step")
                    return "stop"
                elif cmd == "export" and on_export:
                    on_export()
            if not self.paused:
                return None
            time.sleep(0.5)


# ----------------------------------------------------------------------------------------------- model guesses

_model = None
_model_lock = threading.Lock()


def guess_quad(path, model_path):
    """Model's corner guess for the labelling page: (quad in photo pixels, confidence) or (None, 0)."""
    global _model
    try:
        import torch
        sys.path.insert(0, ML)
        from train import PageNet
        with _model_lock:
            if _model is None:
                m = PageNet()
                m.load_state_dict(torch.load(model_path, map_location="cpu"))
                _model = m.eval()
            im = open_photo(path)
            W, H = im.size
            x = torch.from_numpy(np.asarray(im.resize((256, 256), Image.BILINEAR), np.float32).transpose(2, 0, 1)[None] / 255.0)
            with torch.no_grad():
                p = torch.sigmoid(_model(x))[0, 0].numpy()
    except Exception:
        return None, 0.0
    quad = mask_to_quad(p, W, H)
    if quad is None:
        return None, float(p.max())
    return quad, float(p[p > 0.5].mean())


# ----------------------------------------------------------------------------------------------- page mask -> corners

def _order_tl_tr_br_bl(pts):
    pts = np.asarray(pts, np.float64)
    c = pts.mean(0)
    pts = pts[np.argsort(np.arctan2(pts[:, 1] - c[1], pts[:, 0] - c[0]))]   # clockwise in image coordinates
    k = int(np.argmin(pts.sum(1)))                                           # top-left = smallest x + y
    return np.roll(pts, -k, 0)


def mask_to_quad(prob, W, H):
    """PageNet's 64x64 page probability -> 4 corners (TL, TR, BR, BL) in photo pixels, or None.
    The mask is upsampled to 256 first (sub-cell corners), then the largest blob's outline is reduced to 4 points
    (OpenCV when installed, else the extreme points). This is PageNet alone - the app refines the result with
    straight edges (LineQuad), so its crop is usually a little better than this."""
    p = np.asarray(Image.fromarray(np.clip(prob * 255, 0, 255).astype(np.uint8)).resize((256, 256), Image.BILINEAR)) > 127
    if p.sum() < 256:
        return None
    sx, sy = W / 256.0, H / 256.0
    try:
        import cv2
        cs, _ = cv2.findContours(p.astype(np.uint8), cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
        hull = cv2.convexHull(max(cs, key=cv2.contourArea))
        peri = cv2.arcLength(hull, True)
        quad = None
        for f in (0.02, 0.03, 0.04, 0.06, 0.08, 0.1):
            a = cv2.approxPolyDP(hull, f * peri, True)
            if len(a) == 4:
                quad = a[:, 0, :].astype(np.float64); break
        if quad is None:
            quad = cv2.boxPoints(cv2.minAreaRect(hull)).astype(np.float64)
    except ImportError:
        ys, xs = np.nonzero(p)
        s, d = xs + ys, xs - ys
        quad = np.array([[xs[i], ys[i]] for i in (np.argmin(s), np.argmax(d), np.argmax(s), np.argmin(d))], np.float64)
    quad = (quad + 0.5) * [sx, sy]
    return _order_tl_tr_br_bl(quad).tolist()


def corner_error(quad, gt, W, H):
    """Largest corner distance, in % of the photo diagonal (the best of the 4 rotations of the corner order)."""
    if quad is None:
        return 100.0
    q, g = np.asarray(quad, np.float64), np.asarray(gt, np.float64)
    diag = (W * W + H * H) ** 0.5
    return float(min(np.hypot(*(np.roll(q, k, 0) - g).T).max() for k in range(4)) / diag * 100)


# ----------------------------------------------------------------------------------------------- the server

def make_handler(photos, model_path):
    class H(http.server.BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send(self, code, body, ctype="application/json", cache=False):
            if isinstance(body, (dict, list)):
                body = json.dumps(body).encode()
            elif isinstance(body, str):
                body = body.encode()
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "max-age=60" if cache else "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            self.wfile.write(body)

        def run_dir(self):
            try:
                name = open(os.path.join(RUNS, "latest.txt")).read().strip()
            except OSError:
                return None
            d = os.path.join(RUNS, os.path.basename(name))
            return d if os.path.isdir(d) else None

        def do_GET(self):
            u = urllib.parse.urlparse(self.path)
            q = urllib.parse.parse_qs(u.query)
            path = u.path
            if path in ("/", "/index.html"):
                return self.send(200, open(os.path.join(HERE, "index.html"), "rb").read(), "text/html; charset=utf-8")
            if path in ("/label", "/label.html"):
                return self.send(200, open(os.path.join(HERE, "label.html"), "rb").read(), "text/html; charset=utf-8")
            if path.startswith("/run/"):
                rd = self.run_dir()
                rel = os.path.normpath(urllib.parse.unquote(path[5:]))
                if not rd or rel.startswith("..") or os.path.isabs(rel):
                    return self.send(404, {"error": "no run"})
                f = os.path.join(rd, rel)
                if not os.path.isfile(f):
                    return self.send(404, {"error": "not found"})
                ctype = "application/json" if f.endswith(".json") else "image/png"
                return self.send(200, open(f, "rb").read(), ctype)
            if path == "/api/photos":
                out = []
                names = list_photos(photos)
                since = None
                if q.get("review"):
                    # v3.18: labels/review.json = photos whose label should be checked again (written by the corner
                    # evaluation). A photo counts as checked once its label was saved after that list was made.
                    rp = os.path.join(photos, "labels", "review.json")
                    try:
                        want = [n for n in json.load(open(rp)) if n in set(names)]
                        since = os.path.getmtime(rp)
                        names = want
                    except (OSError, ValueError):
                        names = []
                for n in names:
                    lp = label_path(photos, n)
                    st = None
                    if os.path.exists(lp):
                        try:
                            st = "none" if json.load(open(lp)).get("page") is False else "done"
                        except ValueError:
                            st = None
                        if since is not None and os.path.getmtime(lp) <= since:
                            st = None
                    out.append({"name": n, "state": st})
                return self.send(200, {"photos": out, "folder": photos, "review": since is not None})
            if path == "/api/label":
                n = safe_name(q.get("name", [""])[0])
                if not n or n not in list_photos(photos):
                    return self.send(404, {"error": "no such photo"})
                lp = label_path(photos, n)
                if os.path.exists(lp) and not q.get("guess"):
                    try:
                        d = json.load(open(lp)); d["source"] = "saved"; return self.send(200, d)
                    except ValueError:
                        pass
                quad, conf = guess_quad(os.path.join(photos, n), model_path)
                return self.send(200, {"quad": quad, "confidence": conf, "source": "model" if quad else "none"})
            if path.startswith("/photo/"):
                n = safe_name(path[7:])
                if not n or n not in list_photos(photos):
                    return self.send(404, {"error": "no such photo"})
                im = open_photo(os.path.join(photos, n))
                im.thumbnail((1600, 1600))
                buf = io.BytesIO(); im.save(buf, "JPEG", quality=88)
                # oriented + downscaled; the page gets the real size separately so labels stay in photo pixels
                return self.send(200, buf.getvalue(), "image/jpeg", cache=True)
            if path == "/api/size":
                n = safe_name(q.get("name", [""])[0])
                if not n or n not in list_photos(photos):
                    return self.send(404, {"error": "no such photo"})
                return self.send(200, {"size": open_photo(os.path.join(photos, n)).size})
            return self.send(404, {"error": "not found"})

        def do_POST(self):
            u = urllib.parse.urlparse(self.path)
            # same-origin only: refuse requests a web page on another site could make
            origin = self.headers.get("Origin")
            if origin and urllib.parse.urlparse(origin).netloc != self.headers.get("Host"):
                return self.send(403, {"error": "cross-origin"})
            n = int(self.headers.get("Content-Length") or 0)
            if n > 100_000:
                return self.send(413, {"error": "too big"})
            try:
                body = json.loads(self.rfile.read(n) or b"{}")
            except ValueError:
                return self.send(400, {"error": "bad json"})
            if u.path == "/api/control":
                cmd = body.get("cmd")
                rd = self.run_dir()
                if cmd not in ("pause", "resume", "stop", "export") or not rd:
                    return self.send(400, {"error": "bad command"})
                with open(os.path.join(rd, "control.json"), "w") as f:
                    json.dump({"cmd": cmd, "at": time.time()}, f)
                return self.send(200, {"ok": True})
            if u.path == "/api/label":
                name = safe_name(body.get("name"))
                if not name or name not in list_photos(photos):
                    return self.send(404, {"error": "no such photo"})
                os.makedirs(os.path.join(photos, "labels"), exist_ok=True)
                if body.get("page") is False:
                    d = {"page": False}
                else:
                    try:
                        quad = [[float(x), float(y)] for x, y in body["quad"]]
                        assert len(quad) == 4
                    except (KeyError, TypeError, ValueError, AssertionError):
                        return self.send(400, {"error": "need 4 corners"})
                    d = {"quad": quad}
                if isinstance(body.get("color"), bool):
                    d["color"] = body["color"]   # v3.19: the page should stay in colour (photo, ticket, certificate)
                d["saved"] = time.strftime("%Y-%m-%d %H:%M:%S")
                with open(label_path(photos, name), "w") as f:
                    json.dump(d, f)
                return self.send(200, {"ok": True})
            return self.send(404, {"error": "not found"})

    return H


class Server(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def serve(a):
    host = "0.0.0.0" if a.lan else "127.0.0.1"
    srv = Server((host, a.port), make_handler(os.path.abspath(a.photos), a.model))
    print(f"PageNet Lab on http://127.0.0.1:{a.port}  (labelling: /label)")
    if a.lan:
        print("Also open to other devices on this network - photos are visible to them. Use only on your own Wi-Fi.")
    print(f"photos: {os.path.abspath(a.photos)}   runs: {RUNS}")
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


def split(a):
    """Hold out N labelled photos as the test set (labels/split.json); the rest may be used for training."""
    sp = split_path(a.photos)
    if os.path.exists(sp) and not a.force:
        print("split exists:", sp, "(use --force to make a new one)")
        print("test:", ", ".join(sorted(load_split(a.photos) or [])))
        return
    pages = []
    for n in list_photos(a.photos):
        try:
            d = json.load(open(label_path(a.photos, n)))
        except (OSError, ValueError):
            continue
        if "quad" in d:
            pages.append(n)
    if len(pages) < a.test + 5:
        print(f"only {len(pages)} labelled photos - label more first"); return
    # v3.19: copies / bursts of one shot (IMG_x.jpg, IMG_x(1).jpg, IMG_x_1.jpg) go to the same side, else the
    # test set would contain photos the network was trained on
    import re
    groups = {}
    for n in pages:
        groups.setdefault(re.sub(r"(\(\d+\)|_\d)$", "", os.path.splitext(n)[0]), []).append(n)
    keys = sorted(groups)
    random.Random(a.seed).shuffle(keys)
    test = []
    for k in keys:
        if len(test) >= a.test:
            break
        test += groups[k]
    test = sorted(test)
    os.makedirs(os.path.dirname(sp), exist_ok=True)
    json.dump({"test": test, "made": time.strftime("%Y-%m-%d %H:%M")}, open(sp, "w"), indent=1)
    print(f"test ({len(test)}):", ", ".join(test))
    print(f"train ({len(pages) - len(test)}): the other labelled photos")


def corners(a):
    """Labels -> 'name C x0,y0,...' lines (normalised, TL TR BR BL) for real_aug.py (test photos left out)."""
    held = None if a.all else load_split(a.photos)
    for n in list_photos(a.photos):
        if held is not None and n in held:
            continue
        lp = label_path(a.photos, n)
        if not os.path.exists(lp):
            continue
        try:
            d = json.load(open(lp))
        except ValueError:
            continue
        if d.get("page") is False or "quad" not in d:
            continue
        W, H = open_photo(os.path.join(a.photos, n)).size
        v = ",".join(f"{x / W:.5f},{y / H:.5f}" for x, y in d["quad"])
        print(f"{os.path.splitext(n)[0]} C {v}")


def main():
    ap = argparse.ArgumentParser(description="PageNet Lab")
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("serve", help="dashboard + labelling page")
    s.add_argument("--port", type=int, default=8765)
    s.add_argument("--lan", action="store_true", help="also reachable from other devices on this network")
    s.add_argument("--photos", default=DEFAULT_PHOTOS)
    s.add_argument("--model", default=os.path.join(ML, "pagenet.pt"), help="checkpoint used for corner guesses")
    c = sub.add_parser("corners", help="print labels in real_aug.py format")
    c.add_argument("--photos", default=DEFAULT_PHOTOS)
    c.add_argument("--all", action="store_true", help="include the held-out test photos too")
    t = sub.add_parser("split", help="hold out labelled photos as the test set")
    t.add_argument("--photos", default=DEFAULT_PHOTOS)
    t.add_argument("--test", type=int, default=10)
    t.add_argument("--seed", type=int, default=7)
    t.add_argument("--force", action="store_true")
    a = ap.parse_args()
    {"serve": serve, "corners": corners, "split": split}[a.cmd](a)


if __name__ == "__main__":
    main()
