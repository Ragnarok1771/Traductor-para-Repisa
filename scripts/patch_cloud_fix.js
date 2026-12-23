const fs = require('fs');
const base = 'app/src/main/java/com/yumikata/app/';
function edit(rel, fn) {
  const p = base + rel;
  let s = fs.readFileSync(p, 'utf8').replace(/\r\n/g, '\n');
  const before = s;
  s = fn(s);
  fs.writeFileSync(p, s);
  console.log(rel, before === s ? 'NO CHANGE' : 'ok');
}

edit('CaptureService.kt', s => s.replace('import com.yumikata.app.cloud.PtCloudService\n', ''));
edit('PlayTranslateApplication.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudBackend\n', '')
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\n\s*PtCloudService\.init\(this\)/, '')
  .replace(/\n\s*PtCloudBackend\(\),/, ''));
edit('Prefs.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudConfig\n', '')
  .replace('PtCloudConfig.DEFAULT_UPLOAD_LONG_SIDE_CAP', '1920'));
for (const rel of ['imageimport/ImageImportActivity.kt', 'camera/CameraActivity.kt']) {
  edit(rel, s => s.replace(/\|cloudOcr=\$\{prefs\.ptCloudOcrEnabled\}\|cloudTr=\$\{prefs\.ptCloudTranslateEnabled\}/, ''));
}
edit('ui/SettingsBottomSheet.kt', s => s.replace(/override fun openCloudSettings\(\) \{[\s\S]*?\n\s*\}/, 'override fun openCloudSettings() {\n                    // Removed in Traductor 0.3.0.\n                }'));
edit('translation/OnlineServiceMutations.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/TranslationBackendRegistry\.setOrder\(listOf\(PtCloudService\.ID\) \+ OnlineServiceStore\.all\(\)\.map \{ it\.id \}\)/, 'TranslationBackendRegistry.setOrder(OnlineServiceStore.all().map { it.id })'));
edit('translation/TranslationErrors.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\(it == PtCloudService\.ID && PtCloudService\.config\.hasKey\)/, 'false'));
edit('ui/TranslationResultFragment.kt', s => s.replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.show\(\))/, ''));
edit('ui/CaptureResultOverlay.kt', s => s.replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.showAsOverlay\(\))/, ''));
edit('ui/DetachedPage.kt', s => s.replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.showAsOverlay\(\))/, ''));
edit('ui/TranslationServicesActivity.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\n\s*\/\/ PlayTranslate Cloud's row repaints[\s\S]*?PtCloudService\.changes\.collect \{ onlineController\.bindCloudRow\(\) \}\s*\}/, ''));
edit('ui/CaptureOverlaySettingsActivity.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/setupOcrSection\(\)\n\s*\/\/ The cloud row follows the service:[\s\S]*?\n\s*setupDisplays\(\)/, 'setupOcrSection()\n        setupDisplays()')
  .replace(/R\.id\.cardPtCloud, /g, '')
  .replace(/private fun bindCloudOcrRow\(\): Boolean \{[\s\S]*?\n    \}\n\n/, 'private fun bindCloudOcrRow(): Boolean {\n        findViewById<View>(R.id.cardPtCloud)?.visibility = View.GONE\n        return false\n    }\n\n')
  .replace(/\n\s*private fun renderCloudOcrRow\(\) \{[\s\S]*?\n    \}\n\n/, '\n'));
edit('ui/OnlineServicesController.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/private val cloudRow: View\? = root\.findViewById<View>\(R\.id\.rowPtCloud\)\.let \{ row ->[\s\S]*?\n    \}\n/, 'private val cloudRow: View? = null\n'));
edit('ui/OcrPicker.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/\/\/ The one gate on the entry:[\s\S]*?fun deviceTurnsCloudOff\(\) \{\n\s*if \(cloudEntry != null && PtCloudService\.config\.ocrEnabled\) PtCloudService\.setOcrEnabled\(false\)\n\s*\}/, 'fun deviceTurnsCloudOff() { /* no cloud in Traductor 0.3.0 */ }')
  .replace(/\n\s*val cloudEntry = cloud\?\.takeIf \{ BuildConfig\.DEBUG \}/, '\n        @Suppress("UNUSED_VARIABLE") val cloudEntry: CloudChoice? = null'));
edit('ui/FloatingIconMenu.kt', s => s.replace(/val cloudRowHeight = \(26 \* dp\)\.toInt\(\)/, 'val cloudRowHeight = 0'));
edit('ui/RootSettingsViewModel.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudAccount\n', '')
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/Prefs\.KEY_PT_CLOUD_OCR_ENABLED, Prefs\.KEY_PT_CLOUD_TRANSLATE_ENABLED,\n\s*Prefs\.KEY_PT_CLOUD_CLIENT_KEY, Prefs\.KEY_PT_CLOUD_ACCOUNT,\n/, '')
  .replace(/cloudSummary = cloudDigest\(\),/g, 'cloudSummary = "",')
  .replace(/cloudAdmitted = PtCloudService\.config\.admitted,/g, 'cloudAdmitted = false,')
  .replace(/if \(PtCloudService\.config\.ocrEnabled\) parts \+= PtCloudService\.DISPLAY_NAME\n\s*else OcrModelManager\.selectedBackend\(ctx, prefs\.sourceLangId\)\?\.let \{ parts \+= it\.ocrLabel\(ctx\) \}/, 'OcrModelManager.selectedBackend(ctx, prefs.sourceLangId)?.let { parts += it.ocrLabel(ctx) }'));
edit('OverlayUiController.kt', s => s
  .replace('import com.yumikata.app.cloud.PtCloudService\n', '')
  .replace(/import com\.yumikata\.app\.ui\.PtCloudSettingsActivity\n/, '')
  .replace(/\n\s*val ocrName =\n\s*if \(PtCloudService\.config\.ocrEnabled\) PtCloudService\.DISPLAY_NAME\n\s*else OcrModelManager\.selectedBackend\(context, prefs\.sourceLangId\)\?\.ocrLabel\(context\) \?: "ML Kit"/, '\n        val ocrName = OcrModelManager.selectedBackend(context, prefs.sourceLangId)?.ocrLabel(context) ?: "ML Kit"')
  .replace(/\n\s*val applied =\n\s*if \(PtCloudService\.config\.ocrEnabled\) PtCloudService\.ID\n\s*else OcrModelManager\.selectedBackend\(context, id\)\?\.selectionToken \?: ""/, '\n        val applied = OcrModelManager.selectedBackend(context, id)?.selectionToken ?: ""')
  .replace(/\n\s*cloud = OcrPicker\.CloudChoice\([\s\S]*?\n\s*\),(?=\n\s*\)\.showAsOverlay\(\))/g, '')
  .replace(/\n\s*\/\/ The cloud reader[^\n]*[\s\S]*?(?=\n\s*(?:private|override|fun|val|@|\}))/, '\n'));
