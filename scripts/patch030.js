const fs = require('fs');
function rw(p, fn) { let s = fs.readFileSync(p, 'utf8'); s = fn(s); fs.writeFileSync(p, s); }
for (const loc of ['app/src/main/res/values/strings.xml', 'app/src/main/res/values-es/strings.xml']) {
  rw(loc, s => s.replace(/Yumikata/g, 'Traductor'));
}
rw('app/src/main/res/values-es/strings.xml', s => {
  if (!s.includes('name="app_name"')) {
    s = s.replace('<string name="btn_translate_once">Usar sin guardar</string>',
      '<string name="app_name" translatable="false">Traductor</string>\n    <string name="tile_label" translatable="false">Traductor</string>\n\n    <string name="btn_translate_once">Usar sin guardar</string>');
  }
  return s;
});
for (const d of ['mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi']) {
  for (const n of ['ic_launcher.xml','ic_launcher_round.xml']) {
    const p = `app/src/main/res/mipmap-${d}/${n}`;
    if (fs.existsSync(p)) rw(p, s => s.replace(/@drawable\/ic_yumikata_background/g, '@drawable/ic_traductor_background').replace(/@drawable\/ic_yumikata_foreground/g, '@drawable/ic_traductor_foreground'));
  }
}
rw('app/build.gradle.kts', s => s.replace('versionCode = 101', 'versionCode = 102').replace('versionName = "0.2.0"', 'versionName = "0.3.0"'));
rw('settings.gradle.kts', s => s.replace('rootProject.name = "PlayTranslate"', 'rootProject.name = "Traductor"'));
rw('app/src/main/res/layout/dialog_settings.xml', s => s.replace('android:text="Traductor"', 'android:text="@string/app_name"').replace(/@drawable\/ic_yumikata_foreground/g, '@drawable/ic_traductor_foreground'));
console.log('ok');
