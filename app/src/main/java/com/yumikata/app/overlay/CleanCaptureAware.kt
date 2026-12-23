package com.yumikata.app.overlay

/**
 * The window roots that hold text fields are such views: a field's Cut / Copy / Paste bar is a window
 * of its own ([com.yumikata.app.ui.OverlayWindowRoot]), whose words would otherwise be in the frame
 * for the OCR to read.
 */
interface CleanCaptureAware {
    fun beforeCleanCapture()
}
