# Compilar Traductor

## Qué hace falta

| Herramienta | Versión |
|---|---|
| JDK | 17 |
| Android SDK Platform | 36 |
| Android NDK | 28.2.13676358 |
| CMake (del SDK) | 3.22.1 |
| Git, con los submódulos | — |

Todo se instala con el SDK Manager de Android Studio o con `sdkmanager`:

```bash
sdkmanager "platforms;android-36" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
```

## Preparar

```bash
git clone --recurse-submodules https://github.com/ragnarok1771/traductor-para-repisa.git
```

Si ya lo tenías clonado:

```bash
git submodule update --init --recursive
```

Indica dónde está el SDK con `ANDROID_HOME` o con `sdk.dir=…` en
`local.properties`, que no se sube.

## Compilar y probar

```bash
./gradlew :app:assembleRelease
```

```bash
./gradlew :app:testDebugUnitTest
```

El APK queda en `app/build/outputs/apk/release/`. Lleva R8 y va firmado con la
clave de depuración de **este equipo** (`~/.android/debug.keystore`): dos
equipos distintos producen firmas distintas, y Android no deja actualizar entre
ellas sin desinstalar. Cada compilación deja en `releases/` el archivo que
traduce los nombres acortados de un error (`scripts/retrace.sh`).

- **Firma de las entregas:** `firma/README.md`.
- **Emulador x86_64:** añade `-Pemulador`.
- **La primera compilación** construye MNN y slimt desde su código y tarda
  bastante más que las siguientes.

## Comprobar motores en un aparato

```bash
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.yumikata.app.EngineComparisonTest -Pandroid.testInstrumentationRunnerArguments.recursos=bergamot-ja-en,bergamot-en-es -Pandroid.testInstrumentationRunnerArguments.motor=bergamot
```

Las traducciones y los tiempos salen en el registro con la etiqueta
`COMPARATIVA`. Desinstala la app al terminar: usa un emulador o un aparato de
pruebas, no la consola con tus datos.

## Catálogo de descargas

`app/src/main/assets/langpack_catalog.json` guarda dirección, tamaño y huella
SHA-256 de cada modelo. Para comprobar que siguen ahí:

```bash
python3 scripts/verify_catalog_urls.py
```
