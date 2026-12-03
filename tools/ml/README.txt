PageNet - CamPDF's own page-finding network (training tools only; nothing here is part of the app build)

The app runs the trained network with plain Kotlin (app/src/main/java/com/campdf/app/PageNet.kt), offline,
no ML library. It only becomes active when app/src/main/assets/pagenet.bin exists; without that file the app
uses the straight-edge detector (LineQuad.kt) alone.

1. One-time setup on the Mac (M1/M2: PyTorch trains on the GPU through "mps"):
     cd tools/ml
     python3 -m venv .venv && source .venv/bin/activate
     pip install torch numpy opencv-python pillow
     mkdir -p fonts && cd fonts
     for f in NotoSansSinhala/hinted/ttf/NotoSansSinhala-Regular.ttf NotoSansSinhala/hinted/ttf/NotoSansSinhala-Bold.ttf \
              NotoSerifSinhala/hinted/ttf/NotoSerifSinhala-Regular.ttf NotoSansTamil/hinted/ttf/NotoSansTamil-Regular.ttf \
              NotoSerif/hinted/ttf/NotoSerif-Regular.ttf NotoSans/hinted/ttf/NotoSans-Bold.ttf; do
       curl -sSfLO "https://raw.githubusercontent.com/notofonts/notofonts.github.io/main/fonts/$f"; done
     cd ..

2. Real backgrounds (most important for white cloth / beds / tables / walls / books):
   put 30-100 photos of EMPTY backgrounds (no document) in ../../tune/bg/  (git-ignored).

3. Synthetic training data (documents on backgrounds, hands, shadows, folds, blur):
     python3 gen.py data 20000 --bg ../../tune/bg
   (several in parallel: --start 0 / --start 10000 with different --seed)

4. Train (writes pagenet.pt and pagenet.bin):
     python3 train.py data --epochs 30
   Resume / fine-tune: run again with the same --out (it loads pagenet.pt); --lr 1e-3 for fine-tuning.

5. Use in the app: copy pagenet.bin to app/src/main/assets/pagenet.bin
   PC check before that: tools/jvmtest/Detect.kt with -Dmodel=tools/ml/pagenet.bin on the /tune photos.

Model: tiny U-Net, 15 conv3x3 layers (BatchNorm folded at export), 248k parameters, ~0.5 MB float16,
256x256 RGB in -> 64x64 page probability out. Kotlin output was checked against PyTorch (max diff 6e-4).

6. PageNet Lab - watch training and label your own photos in the browser (local only):
     python3 lab/lab.py serve                 # then open http://127.0.0.1:8765
     python3 train.py data --epochs 30        # in a second terminal; the page updates after every epoch
   - Dashboard: loss and IoU charts, the model's page mask on every photo in ../../tune (and tune/bg),
     "got worse" list against the model you started from, Pause / Resume / Stop, "Export best -> .bin".
   - http://127.0.0.1:8765/label : drag the 4 corners (the model's guess is the start), Enter = save,
     N = not a page, S = skip, Z = undo, G = model guess. Saved as tune/labels/<photo>.json (git-ignored).
   - Real photos for training: first hold some out as the test set, then turn the rest into samples:
       python3 lab/lab.py split --test 10            # tune/labels/split.json (the dashboard then shows only these)
       python3 lab/lab.py corners > real_corners.txt # labels of the other photos, real_aug.py format
       python3 real_aug.py data <next index> 40 real_corners.txt ../../tune $(cut -d' ' -f1 real_corners.txt | paste -sd, -)
   - Every run writes lab_runs/<run>/progress.json + pred/*.png (git-ignored). train.py --no-lab turns it off.
   - Only Python's own http.server, bound to 127.0.0.1 (use --lan only on a trusted network).
     No internet, no external scripts or fonts: photos and labels never leave the Mac.
   - v3.17: the dashboard also shows the CORNER ERROR (median, % of the photo diagonal, and how many test photos are
     within 2 %): PageNet's mask -> 4 corners (OpenCV) compared with your labels. This is PageNet alone; the app
     adds straight-edge refinement (LineQuad).
   - v3.17: train.py weights the page outline 5x in the loss (--edge-weight 4, 0 = off); its train loss is therefore
     higher than in older runs - compare runs by validation IoU / corner error, not train loss.
   - v3.17: real_aug.py keeps the bottom watermark strip as "not page" (CROP_BOTTOM=0.07 gives the old crop).
