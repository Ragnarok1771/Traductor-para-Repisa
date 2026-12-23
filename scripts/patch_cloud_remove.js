const fs = require('fs');
const base = 'app/src/main/java/com/yumikata/app/';
function edit(rel, fn) {
  const p = base + rel;
  let s = fs.readFileSync(p, 'utf8');
  const before = s;
  s = fn(s);
  fs.writeFileSync(p, s);
  console.log(rel, before === s ? 'NO CHANGE' : 'ok');
}

// CaptureService
edit('CaptureService.kt', s => s.replace('import com.yumikata.app.cloud.PtCloudService\n', ''));

// PlayTranslateApplication
edit('PlayTranslateApplication.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudBackend\n', '')
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\n\s*PtCloudService\.init\(this\)/, '')
  .replace(/\n\s*PtCloudBackend\(\),/, ''));

// Prefs
edit('Prefs.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudConfig\n', '')
  .replace('PtCloudConfig.DEFAULT_UPLOAD_LONG_SIDE_CAP', '1920'));

// FrameReaders
fs.writeFileSync(base + 'ocr/FrameReaders.kt', `package com.yumikata.app.ocr

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.yumikata.app.OcrManager
import com.yumikata.app.language.SourceLangId
import kotlinx.coroutines.CoroutineScope

private const val TAG = "FrameReaders"

/**
 * Traductor 0.3.0: all OCR reads stay on the device. The legacy cloud reader
 * and its routing were removed; this object keeps the on-device reader and
 * the test seam used by the capture pipeline.
 */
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
        Log.d(TAG, "on-device reader (src=\${srcId.code}, deviceOnly=\$deviceOnly)")
        return device
    }

    fun warm(srcId: SourceLangId, deviceOnly: Boolean) {
        // No remote warm-up: Traductor works on-device.
    }

    fun frameId(tag: String): String = "\$tag-\${android.os.SystemClock.elapsedRealtime()}"
}
`);

// ImageImportActivity / CameraActivity debug digests
for (const rel of ['imageimport/ImageImportActivity.kt', 'camera/CameraActivity.kt']) {
  edit(rel, s => s.replace(/\|\|cloudOcr=\$\{prefs\.ptCloudOcrEnabled\}\|cloudTr=\$\{prefs\.ptCloudTranslateEnabled\}/, ''));
}

// SettingsBottomSheet
edit('ui/SettingsBottomSheet.kt', s => s.replace(/override fun openCloudSettings\(\) \{\s*startActivity\(\s*android\.content\.Intent\(requireContext\(\), PtCloudSettingsActivity::class\.java\)\s*\)\s*\}/, 'override fun openCloudSettings() { /* removed in 0.3.0 */ }'));

// OnlineServiceMutations
edit('translation/OnlineServiceMutations.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace('TranslationBackendRegistry.setOrder(listOf(PtCloudService.ID) + OnlineServiceStore.all().map { it.id })', 'TranslationBackendRegistry.setOrder(OnlineServiceStore.all().map { it.id })'));

// TranslationErrors
edit('translation/TranslationErrors.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\(it == PtCloudService\.ID && PtCloudService\.config\.hasKey\)/, 'false'));

// TranslationResultFragment / CaptureResultOverlay / DetachedPage: drop CloudChoice argument
edit('ui/TranslationResultFragment.kt', s => s.replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.show\(\))/, ''));
edit('ui/CaptureResultOverlay.kt', s => s.replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.showAsOverlay\(\))/, ''));
edit('ui/DetachedPage.kt', s => s.replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.showAsOverlay\(\))/, ''));

// TranslationServicesActivity
edit('ui/TranslationServicesActivity.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\n\s*\/\/ PlayTranslate Cloud's row repaints[\s\S]*?PtCloudService\.changes\.collect \{ onlineController\.bindCloudRow\(\) \}\s*\}/, ''));

// CaptureOverlaySettingsActivity
edit('ui/CaptureOverlaySettingsActivity.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\n\s*\/\/[^\n]*PtCloudService\.changes[\s\S]*?PtCloudService\.changes\.collect \{ renderCloudOcrRow\(\) \}\s*\}/, '')
  .replace('R.id.cardPtCloud, ', '')
  .replace(/private fun bindCloudOcrRow\(\): Boolean \{[\s\S]*?\n    \}\n\n/, 'private fun bindCloudOcrRow(): Boolean {\n        findViewById<View>(R.id.cardPtCloud)?.visibility = View.GONE\n        return false\n    }\n\n')
  .replace(/\n\s*private fun renderCloudOcrRow\(\) \{[\s\S]*?\n    \}\n\n/, '\n'));

// OcrPicker: ignore cloud param and never offer it
edit('ui/OcrPicker.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\/\/ The one gate on the entry:[\s\S]*?\/\/ A device pick while the cloud reads: the switch goes off \(the radio\n\s*\/\/ rule\), after the token write when there is one\.\n\s*fun deviceTurnsCloudOff\(\) \{\n\s*if \(cloudEntry != null && PtCloudService\.config\.ocrEnabled\) PtCloudService\.setOcrEnabled\(false\)\n\s*\}/, 'fun deviceTurnsCloudOff() { /* no cloud in 0.3.0 */ }')
  .replace(/\n\s*val cloudEntry = cloud\?\.takeIf \{ BuildConfig\.DEBUG \}/, '\n        @Suppress("UNUSED_VARIABLE") val cloudEntry: CloudChoice? = null'));

// OnlineServicesController: remove cloud row wiring and keep bindCloudRow no-op (call sites remain)
edit('ui/OnlineServicesController.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/private val cloudRow: View\? = root\.findViewById<View>\(R\.id\.rowPtCloud\)\.let \{ row ->[\s\S]*?\n    \}\n/, 'private val cloudRow: View? = null\n'));

// TranslationBackendRegistry comments only (no code)
// FloatingIconMenu: hide cloud header always
edit('ui/FloatingIconMenu.kt', s => s.replace(/val cloudRowHeight = \(26 \* dp\)\.toInt\(\)/, 'val cloudRowHeight = 0'));

// RootSettingsViewModel: drop cloud values and functions
edit('ui/RootSettingsViewModel.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudAccount\n', '')
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/Prefs\.KEY_PT_CLOUD_OCR_ENABLED, Prefs\.KEY_PT_CLOUD_TRANSLATE_ENABLED,\n\s*Prefs\.KEY_PT_CLOUD_CLIENT_KEY, Prefs\.KEY_PT_CLOUD_ACCOUNT,\n/, '')
  .replace(/cloudSummary = cloudDigest\(\),/g, 'cloudSummary = "",')
  .replace(/cloudAdmitted = PtCloudService\.config\.admitted,/g, 'cloudAdmitted = false,')
  .replace(/if \(PtCloudService\.config\.ocrEnabled\) parts \+= PtCloudService\.DISPLAY_NAME\n\s*else OcrModelManager\.selectedBackend\(ctx, prefs\.sourceLangId\)\?\.let \{ parts \+= it\.ocrLabel\(ctx\) \}/, 'OcrModelManager.selectedBackend(ctx, prefs.sourceLangId)?.let { parts += it.ocrLabel(ctx) }'));

// OverlayUiController: cloud picker entries and OCR label branches
edit('OverlayUiController.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace('import com.yumikata.app.ui.PtCloudSettingsActivity\n', '')
  .replace(/\n\s*val ocrName =\n\s*if \(PtCloudService\.config\.ocrEnabled\) PtCloudService\.DISPLAY_NAME\n\s*else OcrModelManager\.selectedBackend\(context, prefs\.sourceLangId\)\?\.ocrLabel\(context\) \?: "ML Kit"/, '\n        val ocrName = OcrModelManager.selectedBackend(context, prefs.sourceLangId)?.ocrLabel(context) ?: "ML Kit"')
  .replace(/\n\s*val applied =\n\s*if \(PtCloudService\.config\.ocrEnabled\) PtCloudService\.ID\n\s*else OcrModelManager\.selectedBackend\(context, id\)\?\.selectionToken \?: ""/, '\n        val applied = OcrModelManager.selectedBackend(context, id)?.selectionToken ?: ""')
  .replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.showAsOverlay\(\))/g, '')
  .replace(/\.takeIf \{[^}]*PtCloudService\.config\.ocrEnabled[^}]*\}/g, '.takeIf { false }')
  .replace(/OkHttpClient[^\n]*PtCloud[\s\S]*?\n/g, ''));
