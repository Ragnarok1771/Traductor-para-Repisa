package com.yumikata.app.ocr

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.yumikata.app.OcrManager
import com.yumikata.app.language.SourceLangId
import kotlinx.coroutines.CoroutineScope

private const val TAG = "FrameReaders"

/** Traductor 0.3.0: all OCR reads stay on the device. */
object FrameReaders {

    private lateinit var appContext: Context

    val device: DeviceFrameReader by lazy { DeviceFrameReader(OcrManager.instance, appContext) }

    @VisibleForTesting
    @Volatile
    var overrideForTest: FrameReader? = null

    @Synchronized
    fun init(context: Context, scope: CoroutineScope) {
        if (this::appContext.isInitialized) return
        appContext = context.applicationContext
    }

    fun readerFor(srcId: SourceLangId, deviceOnly: Boolean): FrameReader {
        overrideForTest?.let { return it }
        Log.d(TAG, "on-device reader (src=${srcId.code}, deviceOnly=$deviceOnly)")
        return device
    }

    fun warm(srcId: SourceLangId, deviceOnly: Boolean) {
        // No remote warm-up: Traductor works on-device.
    }

    fun frameId(tag: String): String = "$tag-${android.os.SystemClock.elapsedRealtime()}"
}
