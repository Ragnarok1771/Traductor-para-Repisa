# AGENTS.md — Reglas permanentes de Yumikata

Estas reglas aplican a todo el desarrollo de Yumikata.

## Idioma y comunicación
- Comunicar siempre al propietario en español latino, claro y directo.
- No declarar una función como verificada solo porque el código existe.
- Una compilación exitosa no es una prueba funcional.
- Nunca inventar resultados de rendimiento, capturas ni pruebas.

## Origen y licencia
- Yumikata es una adaptación independiente de PlayTranslate v4.1.1
  (https://github.com/dominostars/playtranslate), bajo GPL-3.0.
- Conservar `LICENSE`, `TRADEMARK.md` y las atribuciones del proyecto original.
- Toda modificación debe quedar documentada en `CHANGELOG.md`,
  `DECISIONS.md` y `PROGRESS.md`.
- No reutilizar la marca, el icono ni el identificador de PlayTranslate.
- Si se distribuye Yumikata, debe hacerse bajo GPL-3.0 con el código fuente.

## Arquitectura
- Lenguaje: Kotlin. Mantener las tecnologías del proyecto original cuando convengan.
- Paquete de la app: `com.yumikata.app`. Los módulos internos `mnn`, `bergamot`
  y `audioprobe` conservan su paquete Kotlin `com.playtranslate.*` para reducir
  cambios; su namespace Android es `com.yumikata.*`.
- Almacenamiento propio: preferencias `yumikata_prefs`, FileProvider
  `com.yumikata.app.fileprovider`.
- No reescribir módulos completos si basta una adaptación.
- Antes de eliminar código de aprendizaje (Anki, Yomitan, cámara, furigana,
  pinyin), verificar si OCR o traducción dependen de él. Si dependen, conservar
  la parte interna y ocultar solo la interfaz.

## Restricciones técnicas
- Sin root, sin Shizuku, sin servidores propios, sin publicidad, sin
  suscripciones, sin cuentas obligatorias, sin telemetría añadida.
- Sin dependencia permanente de Internet para la función básica.
- Solo APIs legítimas de Android: MediaProjection con consentimiento del sistema
  y AccessibilityService para capturar la pantalla de juego en doble pantalla.
- No eludir protecciones de contenido (`FLAG_SECURE`).
- Priorizar el rendimiento del juego sobre la velocidad de traducción.
- Pedir solo permisos necesarios. Cada permiso nuevo se justifica en `DECISIONS.md`.
- La auto-actualización está desactivada: nunca ofrecer APK de otro repositorio.

## Interfaz
- Tema oscuro, negro/grafito, acento morado, bordes redondeados.
- Navegación por mando y táctil.
- No agregar botones decorativos sin función real.
- Textos visibles en español latino; el resto de idiomas del upstream se conserva.

## Entorno de compilación
- `./gradlew assembleDebug` con JDK 17.
- `local.properties` contiene `sdk.dir` (no se versiona).
- Plataforma de compilación: Android SDK 36 (se descargó automáticamente con
  AGP 9.2.0 y la licencia existente).
- NDK 28.2 y CMake 3.22.1 NO están instalados: por ahora los módulos nativos
  `mnn`, `bergamot` y `audioprobe` compilan solo sus envoltorios Kotlin.
- No instalar programas externos ni cambiar configuración global de Windows
  sin consultar al propietario.

## Flujo de trabajo
- Al terminar cada bloque, entregar SIEMPRE en el chat (no solo en un archivo) unas notas del parche desarrolladas y una guía de pruebas paso a paso para el teléfono del propietario (AYN Thor): qué tocar, qué debe pasar, qué anotar si falla y qué funciones no están disponibles todavía. El propietario usa esas notas en el chat para auditar el trabajo.
- No avanzar al bloque siguiente sin revisión del propietario de la APK.
- No publicar código ni APK en Internet. No conectar cuentas externas.
- No tocar otros proyectos del computador.
- Mantener actualizados `PROGRESS.md`, `TASKS.md`, `DECISIONS.md`, `CHANGELOG.md`.
