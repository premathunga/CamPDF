package com.campdf.app

import java.io.File

enum class FilterMode { ORIGINAL, LIGHTEN, ENHANCE, NO_SHADOW, BW, MAGIC }

/** v3.13 the "Unsorted" chip on All documents (documents that are in no folder). */
const val UNSORTED = "~unsorted"

enum class Screen { Welcome, Home, Viewer, Camera, Crop, Review, SignPad, SignPlace, Export, Settings, PageTool, IdIntro, Tools, Documents, Folders, Trash }

/** v3.6 page tools on a saved document: pick pages to extract, or tap pages in their new order. */
enum class PageToolMode { EXTRACT, REORDER }

class PageToolState(val doc: DocItem, val mode: PageToolMode, val pages: PageSource)

/**
 * One scanned page.
 * rawPath  = original capture/import (used for re-cropping)
 * basePath = cropped + perspective-corrected image (before rotation/filter)
 * corners  = normalized TL,TR,BR,BL (x,y) used for the crop, 8 floats
 */
data class PageItem(
    val id: Long,
    val rawPath: String,
    val basePath: String,
    val corners: List<Float>?,
    val rotation: Int = 0,
    val filter: FilterMode = FilterMode.MAGIC,
    val rev: Int = 0,
    val stamps: List<SigStamp> = emptyList(),
    /** v3.9: the page is a whole A4 sheet at true scale (re-opened ID copy) - saved without the A4 margin. */
    val exactA4: Boolean = false,
    /** v3.16: Magic strength, -2 (lighter) .. 0 (auto) .. +2 (stronger). Only used by the Magic filter. */
    val magicLevel: Int = 0,
    /**
     * v3.19: 0 = the page fills the PDF page (documents). > 0 = a small item (ticket, tag, photo, card) placed on an
     * A4 page with its long side this many millimetres - a photo cannot tell the real size, so this is a sensible
     * guess the user can change (Size in the Review screen).
     */
    val sizeMm: Float = 0f,
    /** v3.20: the page looks like a colour item but got Magic - Review offers to keep it in colour. */
    val colorHint: Boolean = false
)

/** A signature placed on a page: centre (fx, fy) and width fw as fractions of the page; drawn after the filter. */
data class SigStamp(val sigPath: String, val fx: Float, val fy: Float, val fw: Float)

data class DocItem(
    val file: File,
    val name: String,
    val pages: Int,
    val size: Long,
    val modified: Long,
    val thumb: File?,
    // v3.13: folder id (null = Unsorted) and pinned to the top
    val folder: String? = null,
    val pinned: Boolean = false
)
