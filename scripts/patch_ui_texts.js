const fs = require('fs');
// SettingsRenderer: remove cloud UI block
{
  const p = 'app/src/main/java/com/yumikata/app/ui/SettingsRenderer.kt';
  let s = fs.readFileSync(p, 'utf8').replace(/\r\n/g, '\n');
  const re = /        \/\/ PlayTranslate Cloud exists only in debug builds[\s\S]*?        \}\n(?=\s*bindHubCell\(\n\s*root\.findViewById<View>\(R\.id\.rowConfigCaptureOverlay\))/;
  if (!re.test(s)) console.error('SettingsRenderer: cloud block not matched');
  s = s.replace(re, '        // Yumikata Cloud was removed in Traductor 0.3.0.\n        root.findViewById<View>(R.id.rowConfigCloud)?.isGone = true\n');
  fs.writeFileSync(p, s);
  console.log('SettingsRenderer cloud', !s.includes('if (com.yumikata.app.YumikataFeatures.CLOUD'));
}

// Info pages: Traductor 0.3.0 texts, no General page (mapped to Ayuda)
{
  const p = 'app/src/main/java/com/yumikata/app/ui/YumikataInfoActivity.kt';
  let s = fs.readFileSync(p, 'utf8').replace(/\r\n/g, '\n');
  const start = s.indexOf('        val (title, body) = when (page) {');
  const end = s.indexOf('        val root = LinearLayout(this).apply {');
  if (start < 0 || end < 0) { console.error('info block not found'); process.exit(1); }
  const block = `        val (title, body) = when (page) {
            "dualscreen" -> "Doble pantalla" to
                "Traductor está pensada para la AYN Thor: el juego en la pantalla superior y los controles en la inferior.\\\\n\\\\n" +
                "• Pantalla de captura: elige qué pantalla se analiza en Inicio → Pantalla o en Ajustes → Captura.\\\\n" +
                "• Pantalla de resultados: la ventana de resultado aparece en la pantalla donde abres Traductor.\\\\n" +
                "• Superposición: activa «Mostrar en pantalla» en el resultado para pintar la traducción sobre el juego.\\\\n" +
                "• Controles: el panel de Inicio y los atajos controlan la captura. No hay botón flotante sobre el juego: la pantalla superior queda limpia para el juego y la traducción.\\\\n\\\\n" +
                "Este comportamiento viene de la versión base de PlayTranslate y falta confirmarlo en una AYN Thor física."
            "storage" -> "Rendimiento y almacenamiento" to
                "• La traducción y el OCR usan modelos locales (ML Kit) que se descargan una sola vez y funcionan sin internet.\\\\n" +
                "• «Preparar para viajar» (en Inicio) descarga solo los recursos que faltan para el par de idiomas elegido y comprueba que cargan.\\\\n" +
                "• El historial y la caché de traducciones se pueden borrar desde la app o desde Ajustes del sistema.\\\\n" +
                "• La captura automática analiza la pantalla solo cuando hay cambios; una frecuencia mayor consume más batería.\\\\n" +
                "• Esta versión usa los motores locales de ML Kit para OCR y traducción. Los motores nativos (PaddleOCR, Bergamot, MNN) no están incluidos en este APK.\\\\n\\\\n" +
                "Para ver el espacio usado o borrar datos, usa el botón de abajo."
            "privacy" -> "Privacidad y permisos" to
                "Traductor procesa todo en el teléfono por defecto («Solo dispositivo»). Ningún texto ni captura sale del equipo salvo que tú actives expresamente un servicio online (Lingva), y en ese caso solo se envía el texto reconocido, nunca la imagen.\\\\n\\\\n" +
                "Permisos que usa la app:\\\\n" +
                "• Notificaciones: muestra el aviso de la sesión de captura activa y permite detenerla.\\\\n" +
                "• Mostrar sobre otras apps: dibuja la traducción sobre el juego.\\\\n" +
                "• Servicio de accesibilidad: captura la pantalla superior en la AYN Thor y detecta los botones del mando. Solo se usa para la captura cuando tú la inicias.\\\\n" +
                "• Captura de pantalla (MediaProjection): alternativa para capturar la pantalla con tu consentimiento explícito cada vez.\\\\n" +
                "• Internet: solo se usa para descargar modelos o si activas un servicio online.\\\\n\\\\n" +
                "No hay cuentas, publicidad, suscripciones ni telemetría propia. La app no elude protecciones de contenido (FLAG_SECURE).\\\\n" +
                "El historial de traducciones está desactivado de fábrica."
            "about" -> "Ayuda y créditos" to
                "Traductor \${BuildConfig.VERSION_NAME} (compilación \${BuildConfig.VERSION_CODE})\\\\n\\\\n" +
                "Traductor de videojuegos en tiempo real para Android, optimizado para la AYN Thor.\\\\n\\\\n" +
                "Licencia: GPL-3.0. Traductor es una obra derivada de PlayTranslate v4.1.1 (https://github.com/dominostars/playtranslate), también bajo GPL-3.0. Se conservan sus avisos de licencia y créditos.\\\\n\\\\n" +
                "Traducción automática local: Google ML Kit (OCR y traducción), modelos descargables de idioma.\\\\n" +
                "Detección de idioma: ML Kit Language ID (modelo incluido, funciona sin conexión).\\\\n" +
                "Traducción online opcional y gratuita: Lingva (solo si la activas).\\\\n" +
                "Componentes de interfaz: AndroidX y Material Components.\\\\n\\\\n" +
                "Créditos: PlayTranslate (https://github.com/dominostars/playtranslate), proyecto base bajo GPL-3.0."
            else -> "Ayuda y créditos" to
                "Traductor abre directamente en la pantalla principal, sin asistentes de configuración ni permisos anticipados.\\\\n\\\\n" +
                "• Idioma de destino inicial: español.\\\\n" +
                "• Idioma de origen: el que elijas en Inicio → Origen. Puedes activar «Detectar auto» para que ML Kit identifique el idioma del texto ya reconocido; el resultado ambiguo mantiene el idioma manual.\\\\n" +
                "• Panel de control inferior: estado de sesión, idioma, intercambio, motor, pantalla, región, presentación, captura puntual, iniciar automático, detener, «Preparar para viajar», filtros y ajustes.\\\\n" +
                "• La pantalla superior queda libre para el juego y la traducción; el icono flotante se retiró en la versión 0.3.0.\\\\n" +
                "• Ajustes separados: Captura, Reconocimiento de texto, Traducción, Superposición, Controles y atajos, Descargas y rendimiento, Apariencia, Privacidad y Ayuda y créditos.\\\\n" +
                "• El mosaico de Ajustes rápidos «Traductor» es opcional y se añade desde Ajustes → Controles y atajos.\\\\n\\\\n" +
                "La detección automática y la traducción locales no son perfectas: pueden fallar con texto muy corto, cifras o escenas mixtas."
        }

`;
  s = s.slice(0, start) + block + s.slice(end);
  s = s.replace(/ \* Yumikata 0\.2\.0: small explanatory pages/, ' * Traductor 0.3.0: small explanatory pages');
  fs.writeFileSync(p, s);
  console.log('Info pages updated');
}
