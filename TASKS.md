# TASKS — Traductor (antes Yumikata)

## Dónde se está (24-12-2026, versión 0.4.5)
Para retomar en otra sesión, leer en este orden: `AGENTS.md` (reglas), `PROGRESS.md` (qué está
comprobado y qué no), `docs/0.4.5/INFORME_TECNICO.md`, `docs/0.4.0/ARQUITECTURA.md` y `DECISIONS.md`.

- [ ] Pruebas físicas en la AYN Thor: `docs/0.4.5/PRUEBAS_AYN_THOR.md`. En la 0.4.4 funcionaron iniciar,
  detener, nombres, niveles, iconos y la actualización; fallaron regiones, presentación y rapidez.
- [ ] Causa del cierre del editor en la 0.4.4: hace falta el informe de cierre de la consola.
- [ ] Medir PWR, temperatura y FPS en la consola (prueba 17) antes de volver a tocar el rendimiento.
- [ ] Averiguar qué interrumpe la traducción al hacer una captura de pantalla (prueba 29).
- [x] Clave de firma permanente, validada en la AYN Thor el 24-12-2026; clave temporal eliminada: `firma/README.md`.
- [ ] Comprobar en la consola que el historial se conserva al actualizar: en la 0.4.4 estaba vacío.
- [ ] OpenCV reducido a dos módulos (ahorraría unos 20 MB): exige compilar OpenCV aparte.
- [ ] Decidir con pruebas en la Thor si alguno de los modelos grandes sobra.

---

# Historial (hasta 0.3.0, sin actualizar)

## Versión 0.3.0 — Entrega para revisión (PARCIAL)
- [x] Nombre Traductor, icono A/あ, versionCode 102, versionName 0.3.0.
- [x] Panel de control en Inicio (estado, idioma, motor, chips de control).
- [x] Inicio directo en Inicio/Traducir; `HomeDecisionTest` actualizado.
- [x] Código de cierre real de sesión (Detener, notificación, `ACTION_STOP_SESSION`).
- [x] Icono flotante neutralizado en superposiciones.
- [x] Eliminación completa de Yumikata Cloud (código, pantallas, filas, manifiesto) y de sus pruebas obsoletas.
- [x] Ajustes separados: hub de 9 categorías y páginas Captura / OCR / Superposición.
- [x] Estilos en vivo: tamaño mínimo, opacidad, color de letra, color de recuadro, colores adaptados, vertical.
- [x] Filtros de texto y glosario (`TextFilter`, `TextFilterTest` 13 pruebas, `TextFilterSettingsActivity`).
- [x] Detección automática tras OCR (solo etapa de traducción).
- [x] Preparar para viajar; fusión de textos de información y nuevos strings.
- [x] Migración `v030_migrated`.
- [x] APK ARM64 en `releases/Traductor-0.3.0-debug.apk` (120.683.966 bytes; SHA-256 `a460314c...c6bc8`).
- [x] Documentación: notas del parche, informe técnico, capturas reales, CHANGELOG, PROGRESS, TASKS, DECISIONS.
- [ ] Verificar ciclo real inicio/parada, Detener a mitad, notificación y revocación de permiso.
- [ ] Verificar superposición sobre juego real, filtros y estilos en vivo sobre overlay activo.
- [ ] Completar estilos en vivo: fuente, tamaño auto/manual, contorno, sombra, márgenes, alineación, duración, vista previa.
- [ ] Mostrar/corregir idioma detectado en la interfaz; OCR con idioma detectado.
- [ ] Exclusión de zonas persistentes (HUD/contador) y regresiones visuales de filtros.
- [ ] Retirar del todo código/recursos de aprendizaje sin uso.
- [ ] Recuperar módulos nativos (NDK 28.2.13676358, CMake 3.22.1, MNN/slimt/OpenCL).
- [ ] Pruebas físicas en AYN Thor (incluida actualización real desde 0.2.0 ARM64).

## Bloque 0 — Análisis técnico (COMPLETADO)
- [x] Inspeccionar carpeta del proyecto (vacía, solo `.freebuff`).
- [x] Verificar última versión upstream: v4.1.1 (release más reciente, 2026-12).
- [x] Descargar fuente v4.1.1 en el proyecto.
- [x] Auditar arquitectura: 1.368 archivos Kotlin (~50.500 líneas de pruebas incluidas; ~672 archivos en main), 89 layouts, módulos `app`, `mnn`, `bergamot`, `audioprobe`, `build-tools`.
- [x] Identificar motores: OCR ML Kit (incluido) + Paddle/Meiki/MangaOCR (MNN, descargables); traducción ML Kit local + Lingva/DeepL/LLM online + Bergamot/MNN offline; captura MediaProjection o AccessibilityService; overlays con SYSTEM_ALERT_WINDOW; doble pantalla vía display IDs.
- [x] Revisar permisos del manifiesto.
- [x] Revisar licencia GPL-3.0 y atribuciones (LICENSE, TRADEMARK.md, README).
- [x] Preparar entorno: JDK 17, Gradle 9.5.1, AGP 9.2.0; SDK 36 descargado automáticamente; NDK/CMake ausentes.
- [x] Lograr compilación de la base (tras renombrar paquete e identidad).

## Bloque 1 — Primera versión funcional (COMPLETADO, pendiente revisión del propietario)
- [x] Identidad independiente (nombre, paquete, icono provisional, tema oscuro/morado).
- [x] Interfaz principal en español forzado.
- [x] Idioma destino predeterminado español; 26 idiomas de origen y 59 de destino conservados.
- [x] Captura de pantalla (MediaProjection verificado en emulador; AccessibilityService heredado sin verificar en dispositivo).
- [x] OCR funcional con ML Kit (verificado con imagen japonesa real en emulador).
- [x] Traducción manual y automática heredadas; verificado con Lingva (online) y con ML Kit local (sin servicios online).
- [x] Superposición de traducción sobre el texto original (verificado en la vista de resultado; dibujo sobre ventana de juego en AYN Thor no verificado).
- [x] Botón flotante / icono flotante heredado y menú rápido (visible en emulador; interacción en juego real pendiente).
- [x] Ocultar funciones de aprendizaje en Bienvenida, Onboarding, Ajustes y panel de resultado.
- [x] APK instalable de prueba generada: `releases/Yumikata-0.1.0-debug.apk`.
- [ ] Pruebas físicas en AYN Thor (doble pantalla, permisos OEM, rendimiento).

## Versión 0.2.0 — Auditoría oficial (COMPLETADO PARCIAL, en revisión)
- [x] Inicio directo sin onboarding obligatorio.
- [x] Identidad visual: encabezado, icono de lanzador, icono de tarjeta rápida, icono de notificación.
- [x] Hub de Ajustes de 12 categorías con descripciones y páginas informativas (General, Doble pantalla, Almacenamiento, Privacidad, Acerca de).
- [x] Superposición: fondo opaco adaptado + color de texto estimado + contraste WCAG; interruptores en Ajustes.
- [x] Ocultar restos de aprendizaje (Atajos, Furigana, Definiciones, filtro furigana, MangaOCR, Cloud OCR).
- [x] Corregir estado de motores nativos ("No incluido en esta compilación").
- [x] Eliminar permisos sin uso (cámara, micrófono, Anki, instalar apps).
- [x] APK solo ARM64 y reducción de tamaño (157 MB → 121 MB).
- [x] Corregir afirmación sobre GPL-3.0.
- [ ] Intercambio de idiomas y controles rápidos en la portada.
- [ ] Dividir Captura, OCR y Superposición en tres páginas independientes.
- [ ] Ajustes de tipografía, contorno, sombra, márgenes, alineación, duración y color manual.
- [ ] Revisar descripciones explicativas en todas las filas heredadas.
- [ ] Excluir `assets/ocr` y `assets/vad` de la APK y borrar código de aprendizaje sin uso.
- [ ] Recuperar módulos nativos (NDK 28.2.13676358, CMake 3.22.1, submódulos) con autorización.
- [ ] Pruebas físicas en AYN Thor: actualización desde 0.1.0, superposición sobre juego, doble pantalla.

## Bloque 2 — Rediseño completo de la interfaz (PENDIENTE, no iniciar sin revisión)
- [ ] Navegación de 5 secciones: Inicio, Traducción, Perfiles, Diccionarios, Ajustes.
- [ ] Ocultar/retirar restos de aprendizaje: sección Furigana en Atajos, ajustes de OCR MNN, definiciones del menú flotante, cámara, diccionario, TTS si no se mantiene.
- [ ] Pantalla de inicio con inicio de sesión en pocos pasos.
- [ ] Control por mando y foco visible.
- [ ] Animaciones ligeras.

## Bloque 3 — Perfiles por videojuego (PENDIENTE)
- [ ] Modelo de perfil (idiomas, motores, región, overlay, frecuencia, diccionario, palabras protegidas).
- [ ] Selección por juego, no solo por paquete (emuladores).
- [ ] Detección/selección manual de juego activo.

## Bloque 4 — Diccionarios, términos protegidos y memoria terminológica (PENDIENTE)
- [ ] Protección de fechas, horas, números, AM/PM, estadísticas, nombres, monedas, HUD, palabras propias.
- [ ] Memoria terminológica persistente, correcciones manuales, importar/exportar por juego.
- [ ] Diccionarios personalizados.

## Bloque 5 — Optimización y doble pantalla (PENDIENTE)
- [ ] Medir consumo real en AYN Thor.
- [ ] Detección de cambios de imagen, caché de traducciones, pausa en estático.
- [ ] Pantalla inferior con controles/traducciones completas.
- [ ] Restaurar módulos nativos (NDK + CMake + submódulos) para OCR Paddle/Meiki y traducción offline Bergamot/MNN.
- [ ] Endurecer permisos y retirar código/permisos de Anki, cámara y audio.

## Bloque 6 — Auditoría integral (PENDIENTE)
- [ ] Pruebas unitarias/instrumentadas, revisión de seguridad y licencias, pruebas en dispositivo.
