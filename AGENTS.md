# AGENTS.md — Reglas permanentes de Traductor

Valen para cualquiera que desarrolle Traductor. El desarrollo lo llevó
Freebuff hasta la 0.3.0 y Claude Code desde la 0.4.0.

## Comunicación
- Al propietario, siempre en español latino, claro y directo.
- Una función no está verificada porque el código exista ni porque compile.
- Lo probado en un emulador se dice así: nunca como probado en la consola.
- Nunca inventar resultados, tiempos ni capturas.

## Origen y licencia
- Adaptación independiente de PlayTranslate 4.1.1
  (https://github.com/dominostars/playtranslate), GPL-3.0.
- Conservar `LICENSE`, `TRADEMARK.md`, las atribuciones y
  `app/src/main/assets/TERCEROS.md`, que se lee desde la app.
- No usar la marca, el icono ni el identificador de PlayTranslate.
- Documentar cada cambio en `CHANGELOG.md`, `DECISIONS.md` y `PROGRESS.md`.

## Qué no debe volver
- Root, Shizuku, servidores propios, anuncios, suscripciones, cuentas,
  telemetría ni pagos.
- Funciones educativas (Anki, Yomitan, diccionarios, furigana, cámara).
- El icono o botón flotante.
- Descargas o permisos pedidos al abrir la app.

## Reglas técnicas
- Lo básico funciona sin Internet.
- Detener es detener: `CaptureService.stopCaptureSession` es la única salida y
  nunca se captura sin notificación visible.
- Nada sale del aparato si la persona no activó un servicio en línea. Nunca
  imágenes.
- Solo APIs legítimas: MediaProjection con consentimiento y
  AccessibilityService. No eludir `FLAG_SECURE`.
- El rendimiento del juego va antes que la velocidad de traducción.
- Cada permiso nuevo se justifica en `DECISIONS.md`.
- Sin actualizador: nunca ofrecer APK de otro repositorio.
- Pedir los `WindowManager` a `OwnWindows`: directo puede bloquear la app en AYN.
- Los nombres que no se pueden cambiar están al final de
  `docs/0.4.0/ARQUITECTURA.md`.

## Interfaz
- Oscura, negro y grafito, acento morado por defecto, esquinas redondeadas.
- Mando y pantalla táctil. Sin botones que no hagan nada.
- Solo en español latino. Los textos, en `strings.xml` o junto a su pantalla.

## Compilar y probar
- `BUILD.md`. Hacen falta NDK 28.2.13676358 y CMake 3.22.1.
- `./gradlew :app:testDebugUnitTest` en verde antes de entregar.
- Subir `versionCode` en cada APK entregado.
- No instalar programas ni cambiar la configuración global de Windows sin
  consultar.

## Flujo de trabajo
- Al terminar un bloque, dejar SIEMPRE en el chat las notas del parche y la guía
  de pruebas para la AYN Thor: qué tocar, qué debe pasar, qué anotar si falla y
  qué no está disponible todavía.
- No instalar nada en la consola del propietario: las pruebas físicas son suyas.
- Entregas: `docs/ENTREGAS.md`. Todo APK para auditoría física sale como
  Pre-release firmada en GitHub Actions; en el chat, el APK adjunto, su enlace y el directo.
- Nunca una release definitiva sin que el propietario apruebe esa versión
  expresamente. No reescribir el historial sin autorización.
- No subir claves, `local.properties` ni capturas de juegos, ni APK a las
  ramas: el repositorio es público.
- No tocar otros proyectos.
