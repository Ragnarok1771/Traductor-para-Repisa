# PROGRESS — Traductor (antes Yumikata)

## 0.4.11 — 2027-01-02 (entrega para revisión, candidata a definitiva)
- Prueba física de la 0.4.10: aprobada como base. Última versión de desarrollo ordinario. Informes en `docs/0.4.11/`.
- **Verificado con pruebas unitarias y simulación (JVM):** 1.611 pruebas, 0 fallos, 1 omitida. Veinte escenas comparadas con la 0.4.10: igual.
- **Verificado en emulador (compilación de prueba):** instalada sobre la 0.4.10 con los 34 archivos de la app idénticos, seis sesiones seguidas con Bergamot en dos idiomas, cambio de lector y memoria soltada al minuto. Sin juego ni captura.
- **Abierto:** orden de apertura, copias propias de los repositorios nativos, traductor de ML Kit sin probar en emulador, y «Kurken».
- **No verificado en ningún aparato real:** `docs/0.4.11/PRUEBAS_AYN_THOR.md`.
- **Entrega:** [Pre-release v0.4.11](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.11), `Traductor-0.4.11-arm64.apk`, 70.123.309 bytes, SHA-256 `fa0fc991eebf0dd149cf9f657ee97796d8bc9b4e4c2b4f3ae06d280fb600ffac`, confirmación `9dfffa5`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/53254506117).

## 0.4.10 — 2026-12-30 (entrega para revisión)
- Prueba física de la 0.4.9: aprobación parcial. Menos FPS si Traductor se abre antes que el juego, y selectores apretados. Informes en `docs/0.4.10/`.
- **Verificado con pruebas unitarias y simulación (JVM):** 1.610 pruebas, 0 fallos, 1 omitida. Veinte escenas de partida comparadas con la 0.4.9.
- **Medido en servidor con los modelos reales:** japonés con los tres lectores en 14 estilos de letra, y segundas lecturas.
- **Verificado en emulador (compilación de prueba):** Una compilación de prueba (x86_64) se instaló sobre la anterior y conservó ajustes, glosario y modelos. Lectura con Rápido, Adaptativo y ML Kit, cambio de lector, soltar los modelos y lectura en modo avión. Selectores abiertos y recorridos con la cruceta. **Sin juego, sin captura y sin traducción en pantalla.**
- **Abierto:** si el orden de apertura ya da igual, cuánto bajan procesador y calor en la consola, Rápido como automático en japonés, y «Kurken».
- **No verificado en ningún aparato real:** `docs/0.4.10/PRUEBAS_AYN_THOR.md`.
- **Entrega:** [Pre-release v0.4.10](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.10), `Traductor-0.4.10-arm64.apk`, 70.111.021 bytes, SHA-256 `86b73952b50a8669d5b4ad87d049aee8ac25cfe088c200693ccdd64d34fc5058`, confirmación `738fbaf`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52827290092).

## 0.4.9 — 2026-12-30 (entrega para revisión)
- Prueba física de la 0.4.8: aprobación parcial. Lenta al explorar, parpadeos al recoger objetos y calor. Esta versión lee menos mientras se juega. Informes en `docs/0.4.9/`.
- **Verificado con pruebas unitarias y simulación (JVM):** 1.595 pruebas, 0 fallos, 1 omitida. Diecisiete escenas de partida comparadas con la 0.4.8.
- **Medido en servidor con los modelos reales:** márgenes, segunda lectura, media precisión y letra retro.
- **Verificado en emulador (compilación de prueba):** «Comparar motores» completo con ML Kit. Sin juego ni traducción en pantalla.
- **Abierto:** cuánto bajan calor y procesador en la consola, tiempo del lector híbrido, y «Kurken».
- **No verificado en ningún aparato real:** `docs/0.4.9/PRUEBAS_AYN_THOR.md`.
- **Entrega:** [Pre-release v0.4.9](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.9), `Traductor-0.4.9-arm64.apk`, 70.090.485 bytes, SHA-256 `76a68bc22a95a2dc7b73aebe27f719f32786ac56b98738f7739d6b604e2e1d8a`, confirmación `a6120f6`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52650710740).

## 0.4.8 — 2026-12-29 (entrega para revisión)
- Prueba física de la 0.4.7: aprobada salvo el calor. Esta versión reduce el trabajo de OCR. Informes en `docs/0.4.8/`.
- **Verificado con pruebas unitarias y simulación (JVM):** 1.552 pruebas, 0 fallos, 1 omitida. Comparadas con la 0.4.7 en las mismas situaciones.
- **Medido en servidor con los modelos reales:** acierto y coste de Preciso y Adaptativo, y de uno a cuatro hilos.
- **Verificado en emulador (compilación de prueba):** actualización sobre la 0.4.7 con ajustes y modelos idénticos, una lectura con Adaptativo y parada. Sin juego ni traducción en pantalla.
- **Entrega:** [Pre-release v0.4.8](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.8), `Traductor-0.4.8-arm64.apk`, 70.057.717 bytes, SHA-256 `ce5b3d67e4e9d75a50c4f834f524b3a1dde7750956b17b3537693b9f11177561`, confirmación `10c6c62`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52429193348).
- **Abierto:** cuánto baja el calor en la consola, y «Kurken».
- **No verificado en ningún aparato real:** `docs/0.4.8/PRUEBAS_AYN_THOR.md`.

## 0.4.7 — 2026-12-28 (entrega para revisión)
- Prueba física de la 0.4.6: textos flotantes, lentitud, calor, palabras fantasma y nombres de objetos. Informes en `docs/0.4.7/`.
- **Verificado con pruebas unitarias y simulación (JVM):** 1.538 pruebas, 0 fallos, 1 omitida.
- **Verificado con pantallas sintéticas:** 41 de 41 sin fallos contados.
- **Medido en servidor con los modelos reales:** PaddleOCR Preciso, Rápido y Adaptativo, con dos y cuatro hilos, y lectura parcial.
- **Verificado en emulador (compilación de prueba):** actualización sobre la 0.4.6 con todo conservado, pausa de 9 s corregida, arranques y paradas, y lectura sin conexión. Sin juego ni traducción en pantalla.
- **Abierto:** origen del calor y «Kurken».
- **Entrega:** [Pre-release v0.4.7](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.7), `Traductor-0.4.7-arm64.apk`, 70.041.333 bytes, SHA-256 `7dd81702d26214ea9fe8c558a5ce831b7f92ec207ef84bc7749264a0dac1dc16`, confirmación `904b264`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52404730401).
- **No verificado en ningún aparato real:** `docs/0.4.7/PRUEBAS_AYN_THOR.md`.

## 0.4.6 — 2026-12-24 (entrega para revisión)
- Segunda prueba física de la 0.4.5: doble traducción, espera tras cada botón, barras de botones, vocabulario, consumo y tamaño. Informes en `docs/0.4.6/`.
- APK: `Traductor-0.4.6-arm64.apk` (versionCode 109, 69.992.181 bytes), SHA-256 `672e90d672dcbcd77846a8a36362d2b7a7d699b916d1181af62cb59983df79b5`, en la [Pre-release v0.4.6](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.6). [Compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/51649198417) (confirmación `41b3cc8`). Mapa guardado.
- **Verificado con pruebas unitarias y simulación (JVM):** 1.507 pruebas, 0 fallos, 1 omitida.
- **Verificado con pantallas sintéticas:** 41 de 41 sin fallos contados.
- **Verificado en GitHub Actions:** el OpenCV reducido de la entrega da los mismos bytes que el completo.
- **Verificado en emulador (compilación de prueba):** actualización sobre la 0.4.5 con los ajustes conservados, apertura y lectura de una frase japonesa. Sin traducción en marcha.
- **Abierto:** «Kurken» / «sudores» y el cierre del editor de la 0.4.4.
- **No verificado en ningún aparato real:** `docs/0.4.6/PRUEBAS_AYN_THOR.md`, incluida la tabla de calor.

## 0.4.5 — 2026-12-24 (entrega para revisión)
- Correcciones de la prueba física de la 0.4.4: sesión que dejaba de traducir, editor de regiones, presentación en un paso y menús secundarios. Informes en `docs/0.4.5/`.
- APK: `Traductor-arm64.apk` (arm64-v8a, optimizado, versionCode 108), compilado, probado y firmado con la clave permanente en GitHub Actions. Ejecución: https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/51533676958 (confirmación `6f3c02b`). SHA-256 `3c3dc17655154700aef5f8d56efa45123e4dae9a4989e04aa5ebad97303c1c51`. Publicada el 24-12-2026 como [Pre-release v0.4.5](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.5), con el mismo APK y sin recompilar; mapas de la 0.4.4 y la 0.4.5 guardados (`docs/ENTREGAS.md`).
- **Verificado con pruebas unitarias (JVM):** 1.485 pruebas, 0 fallos, 1 omitida.
- **Verificado con pantallas sintéticas:** 38 de 38 sin fallos contados.
- **Verificado en emulador:** instalación sobre la anterior y editor de regiones (abrir, mover, confirmar, cancelar, eliminar), sin traducción en marcha.
- **Causa no demostrada:** el cierre del editor en la AYN Thor. Falta su informe de cierre.
- **No verificado en ningún aparato real:** pruebas 1 a 22 de `docs/0.4.5/PRUEBAS_AYN_THOR.md`.

## 0.4.4 — 2026-12-24 (terminada; se entrega con la firma permanente)
- Reúne la 0.4.2, la 0.4.3 y la 0.4.4. Informes en `docs/0.4.4/`.
- APK: `Traductor-arm64.apk` (arm64-v8a, optimizado, versionCode 107, SHA-256 `65841a6ef77c8a8897b3a821472d4fbb69f49cbc5db4ab5daffbe7b2c5e7cee4`), compilado, probado y firmado con la clave permanente en [GitHub Actions](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/51517014645). La misma versión con la clave temporal ocupaba 85.854.117 bytes; la 0.4.1, 86.185.615. Actualización en la AYN Thor: **validada por el propietario** (0.4.1 → 0.4.4 sin desinstalar, firma `1a8c9f33` activa y `648dc484` en el historial; se conservan idiomas, modelos y ajustes; el historial estaba vacío, sin verificar).
- **Verificado con pruebas unitarias (JVM):** 1.405 pruebas, 0 fallos, 1 omitida. Son menos que en la 0.4.1 porque se borraron las del código retirado.
- **Verificado con pantallas sintéticas:** 32 de 32 sin fallos contados. Antes de ajustar nada, 5 de las 6 últimas (`docs/0.4.4/COMPATIBILIDAD.md`).
- **Verificado en GitHub Actions:** una máquina limpia, solo con el repositorio, compila y pasa las pruebas en 9 minutos. El paso de firma se detiene porque la clave permanente todavía no existe.
- **Verificado en emulador Android 11 x86_64 con la compilación optimizada:** abre sin pedir nada, muestra modos, ajustes y Diagnóstico, cambia a «Subtítulos», descarga Bergamot, lee y traduce la muestra, inicia con notificación y Detener retira la captura y la notificación. Sin cierres. Tras detener, la lectura ya empezada termina sola: ahí son minutos, porque el procesador es simulado. La actualización con otra firma mediante traspaso conserva modelos, ajustes e historial, y Android rechaza volver a la anterior.
- **No verificado en emulador:** superposición (esa imagen de Android no dibuja), tiempos, mando, doble pantalla y el guardado de la captura comparativa: con accesibilidad esa imagen no da captura (la app lo avisa bien) y con proyección la lectura no terminó en 15 minutos.
- **No verificado en ningún aparato real:** pruebas 1 a 31 de `docs/0.4.4/PRUEBAS_AYN_THOR.md`.

## 0.4.1 — 2026-12-23 (entrega para revisión)
- Corregidos los 16 puntos de la auditoría de la 0.4.0 (`CHANGELOG.md`, `DECISIONS.md` D-039 a D-042).
- APK: `releases/Traductor-0.4.1-arm64.apk` (arm64-v8a, optimizado, versionCode 104, 86.185.615 bytes, SHA-256 `bd5c640d05718b0ede897b03048341b9d7cca5c38bf17944d4e4d22d95052c87`). Misma clave de depuración que el APK de la 0.4.0: hay que refirmarlo igual (`docs/0.4.0/COMPILACION_Y_FIRMA.md`).
- **Verificado con pruebas unitarias (JVM):** 1.681 pruebas, 0 fallos, 1 omitida. Son menos que en la 0.4.0 porque se borraron las del código retirado.
- **Verificado en el servidor de compilación:** el APK optimizado compila y Gradle acepta una clave propia de fuera del repositorio.
- **Emulador:** no se pudo comprobar esta versión. Android 11 se colgó dos veces al instalar el APK en el servidor, antes de abrir la aplicación. Lo verificado ahí en la 0.4.0 no se ha repetido.
- **No verificado en ningún aparato real:** pruebas 1 a 24 de `docs/0.4.0/PRUEBAS_AYN_THOR.md`. En particular, el cambio de texto UTF-8 de los modelos grandes solo está compilado.

## 0.4.0 — 2026-12-23 (entrega para revisión)
- Punto de recuperación de la 0.3.0: commit `eeca097`.
- Informes: `docs/0.4.0/` (auditoría, modificaciones, motores, arquitectura, firma y pruebas en la Thor).
- APK: `releases/Traductor-0.4.0-arm64.apk` (arm64-v8a, optimizado, versionCode 103, 86.218.047 bytes, SHA-256 `2c08f033d92c1584199cf2a640c47a7fbce5057e4d644d754a4d7034ad93d369`). Firmado con una clave de depuración distinta de la de la 0.3.0: hay que volver a firmarlo para actualizar sin perder datos (`docs/0.4.0/COMPILACION_Y_FIRMA.md`).
- **Verificado con pruebas unitarias (JVM):** 1.705 pruebas, 0 fallos, 2 omitidas. Cubren filtro, glosario, agrupado, caché, sesión, motores, descargas y ajustes.
- **Verificado en servidor Linux con los modelos reales:** traducciones de Bergamot, HY-MT2, Qwen y Gemma; lectura de PaddleOCR y Meiki; 163 de 163 descargas del catálogo disponibles.
- **Verificado en emulador Android 11 x86_64 con el APK optimizado:** se instala encima de la versión anterior y abre sin fallos. Descarga los modelos desde sus servidores y comprueba su huella. «Preparar para viajar» leyó «今日はいい天気ですね» y la tradujo como «Hoy hace buen tiempo.» con PaddleOCR y Bergamot. **Iniciar** muestra la notificación y pide el permiso de Android. **Detener** retira la captura, el servicio en primer plano y la notificación. Los diez apartados de Ajustes abren sin cierres. ML Kit leyó 15 de 16 frases sin errores. No se registran estadísticas de ML Kit. El emulador no dibuja la imagen, así que la superposición, los colores y las capturas de pantalla no se pudieron revisar ahí; sus tiempos tampoco valen.
- **No verificado en ningún aparato real:** nada se ha probado en la AYN Thor. Faltan captura sobre un juego, doble pantalla, mando, rendimiento, batería y modelos grandes en ARM64.

## 0.3.0 — 2026-12-21 (entrega para revisión)
- APK: `releases/Traductor-0.3.0-debug.apk` (arm64-v8a, 120.683.966 bytes, SHA-256 `a460314c1431e4e5fe3e277fcbc0ab3ef8d97186e6104e6b2f41ccdca52c6bc8`).
- Hecho: identidad Traductor e icono A/あ; panel de control en Inicio; Detener real (código); icono flotante neutralizado (código); Cloud eliminado; ajustes separados en Captura/OCR/Superposición con hub de 9 categorías; estilos en vivo (opacidad, colores, tamaño mínimo, adaptación, vertical); filtros de texto y glosario; detección automática tras OCR; Preparar para viajar; textos eInfo actualizados; migración v030.
- Verificado en emulador x86_64 API 34: compilación; pruebas unitarias enfocadas (18); arranque limpio en Inicio con panel; chip Detectar auto y par Automático → Español; hub de Ajustes; apertura de páginas Captura, OCR (ML Kit visible) y Superposición con controles nuevos; diálogo de accesibilidad al pulsar Traducir; actualización real 101→102 con datos y prefs migradas (0.2.0 recompilada x86_64).
- No verificado: captura real inicio/parada, Detener a mitad, notificación, superposición sobre juego, filtros en captura real, estilos en vivo sobre overlay activo, traducción offline en esta versión, doble pantalla, rendimiento, físico AYN Thor.
- Bloqueado: módulos nativos (NDK 28.2.13676358, CMake 3.22.1, fuentes MNN/slimt/OpenCL); AYN Thor física.
- Capturas reales: `docs/capturas_v030/` (6 imágenes). Detalle: `docs/NOTAS_PARCHE_0.3.0.md` e `docs/INFORME_TECNICO_0.3.0.md`.

## 0.2.0 — 2026-12-21 (auditoría oficial, entrega para revisión)
- APK: `releases/Yumikata-0.2.0-debug.apk` (arm64-v8a, 121.075.774 bytes, SHA-256 `aa26041c611be63b612aef278ec1cf49339f706889257f6f1af02651496e3156`).
- Hecho: inicio directo; identidad visual (encabezado e iconos propios); hub de 12 categorías; superposición con colores adaptados (fondo opaco + color de texto); eliminación de Furigana/Definiciones/OCR aprendizaje de la UI; Lingva desactivado por defecto; estados de motores corregidos; permisos reducidos; APK solo ARM64; documentación de licencia corregida.
- Verificado en emulador: arranque directo en español; instalación -r conserva preferencias; inglés→español con ML Kit local; superposición sobre fondo oscuro y claro; Lingva off en instalación limpia.
- Pendiente: controles rápidos (intercambio de idiomas, motor, pantalla, región, modo) en portada; dividir Captura/OCR/Superposición en páginas; ajustes de tipografía/contorno/sombra/duración/color manual; borrar código de aprendizaje; recuperar módulos nativos; pruebas en AYN Thor física (incluida actualización desde 0.1.0).

---

# Historial 0.1.0

Última actualización: 2026-12-20 (fin del Bloque 0 y Bloque 1).

## Estado general
- Versión: 0.1.0 (versionCode 100).
- APK de prueba: `releases/Yumikata-0.1.0-debug.apk`
  (debug, arm64-v8a + armeabi-v7a, 156.998.818 bytes,
  SHA-256 `47dcedc27f1461c812ec3275783b29257a82a210aafd460777adde45573b31af`).
- Compilación final: `./gradlew assembleDebug` → BUILD SUCCESSFUL.
- Bloque 2 no iniciado (a la espera de revisión del propietario).

## Verificado con pruebas reales (emulador x86_64, API 34, imagen propia de prueba con texto japonés)
- Instalación y arranque de la APK.
- Onboarding completo: bienvenida en español con tema oscuro/morado, descarga de paquete de japonés, descarga del modelo de traducción ML Kit, permiso de notificaciones.
- Ajustes en español: "Captura y superposición: ML Kit → Traducción", "Servicios de traducción: Ninguno · Firefox Translations", "Apariencia: Oscuro · Violeta", sin filas de aprendizaje, sin Cloud.
- OCR con ML Kit sobre imagen japonesa (horizontal): texto reconocido correctamente (RPGの世界へようこそ, ユウキ, おはようございます、勇者さま。, 今日は冒険に出かけますか？, はい／いいえ).
- Traducción con Lingva (online): correcta.
- Traducción con ML Kit local sin ningún servicio online activo: correcta
  ("Bienvenido al mundo de RPG", "Yuuki", "Buenos días, héroe.", "¿Puedes ir a una aventura hoy?", "Si / no") con aviso de traducción sin conexión.
- Superposición de la traducción encima del texto original en la vista de imagen.
- Corrección de cierre inesperado por `libbergamot_jni.so` ausente y nueva prueba sin cierre.

## No verificado (requiere dispositivo físico AYN Thor)
- Captura de la pantalla superior por AccessibilityService y doble pantalla.
- Ventana de superposición sobre un juego real y paso de toques al juego.
- Icono flotante y menú rápido sobre un juego real, tamaño/transparencia/posición.
- Renderizado de superposición sobre MediaProjection en juego (solo se probó la vista de resultado de importación de imagen).
- OCR vertical japonés y fuentes estilizadas.
- Rendimiento, consumo de batería, RAM y latencia reales.
- Instalación junto a PlayTranslate en el mismo dispositivo (paquete distinto; no probado en físico).

## Limitaciones conocidas de 0.1.0
- Sin módulos nativos (MNN/Bergamot/AudioProbe): OCR PaddleOCR/Meiki/MangaOCR y traducción offline Bergamot/MNN no disponibles; cámara/audio/VAD asociados tampoco.
- La página "Atajos" aún muestra acciones de Furigana.
- El cronómetro de "se cerró inesperadamente" se disparó en pruebas por `am force-stop`, no por fallos reales.
- El paquete de idioma japonés se descarga desde `packs.playtranslate.com` (CDN público del upstream).
- La APK es debug (firmada con keystore de depuración), no de producción.
