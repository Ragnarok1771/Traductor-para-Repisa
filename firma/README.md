# Firma permanente de Traductor

Android solo instala una actualización encima si reconoce la firma anterior. Aquí solo hay datos
públicos: **la clave y su contraseña no se guardan nunca en el repositorio.**

| Archivo | Qué es |
|---|---|
| `certificado.sha256` | Huella del certificado permanente. Clave RSA de 4096 bits, válida hasta mayo de 2054. |
| `traductor.lineage` | Traspaso de la clave de depuración a la permanente, hecho el 24-12-2026. |
| `ultima-entrega` | versionCode del último APK entregado. Se sube en cada entrega. |

## Situación

- **Hecho:** clave permanente creada por el propietario en su Windows, y traspaso generado y validado.
  Huella permanente: `a13c2996cee5bd34265794e4bf8bda6de7af9bdd81c48636625f95d41a5f0421`.
  En la AYN Thor estaba instalada la 0.4.1 con `648dc484` (caso 2A).
  Secretos creados. La 0.4.4 (versionCode 107) se firmó en GitHub Actions el 24-12-2026
  ([ejecución](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/51517014645), APK `65841a6ef77c8a8897b3a821472d4fbb69f49cbc5db4ab5daffbe7b2c5e7cee4`).
- **Validado en la AYN Thor** (24-12-2026, por el propietario, con ADB): actualización directa de la
  0.4.1 a la 0.4.4 sin desinstalar, versionCode 107, firma activa `1a8c9f33` y firma anterior
  `648dc484` reconocida en el historial de firmas. Se conservaron idiomas descargados, modelos,
  configuraciones y demás datos. El historial de traducciones estaba vacío: su conservación queda
  **sin verificar** en la consola.
- **Clave temporal eliminada** ese mismo día con autorización expresa, tras comprobar que era la de
  `06fc2af5…8172`, que no había otra copia en el contenedor y que solo había firmado Traductor.
  Ya no hace falta: `traductor.lineage` conserva el traspaso.
- **Definitivo:** todas las versiones se firman con la clave permanente en GitHub Actions. Se conservan
  siempre `traductor.lineage`, `certificado.sha256`, los dos secretos, `scripts/firmar.sh`,
  `scripts/Traspaso.java`, esta guía y las copias de la clave del propietario.
- Los APK entregados hasta la 0.4.1 llevan una clave de depuración creada en un contenedor temporal:
  `06fc2af55ef765b46bf470d5467c063cb480f9c657a44b571ab7ae8373098172`.
- Android 9 o posterior admite cambiar de clave **sin desinstalar** si la vieja firma un traspaso a
  la nueva (firma v3). Hace falta la vieja una sola vez, para crear `traductor.lineage`.
- Con el traspaso hecho, perder la clave vieja da igual, y perder la nueva no: sin ella no hay más
  actualizaciones.

## Qué firma tiene la aplicación instalada

Con la consola conectada por USB. Solo lee: no instala ni cambia nada.

```powershell
adb shell "dumpsys package com.yumikata.app | grep -E 'versionCode|signatures='"
```

- `signatures:[648dc484]` → clave temporal de los APK entregados. Traspaso: paso 2A.
- Otro valor → casi seguro la clave de depuración de Windows (`aa872f7b…9f2e`). Para confirmarlo:

```powershell
adb pull ((adb shell pm path com.yumikata.app) -replace '^package:','').Trim() "$env:TEMP\traductor-instalado.apk"
```

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs "$env:TEMP\traductor-instalado.apk"
```

Si es la de Windows, el traspaso se hace en Windows (paso 2B). En los dos casos se conservan
ajustes, historial y modelos. Solo habría que desinstalar si se perdiera la clave que firmó lo
instalado antes de hacer el traspaso.

El cambio de clave es de ida: después, Android rechaza un APK con la firma vieja. Probado en un
emulador Android 11 con una clave desechable y en la AYN Thor con la permanente: conserva los datos.

## 1. Crear la clave (la persona propietaria, en su Windows)

En PowerShell. Pide la contraseña sin mostrarla. Es exclusiva de Traductor: no usar la de otra
aplicación. Si `JAVA_HOME` no existe, `keytool.exe` está también en
`C:\Program Files\Android\Android Studio\jbr\bin`.

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -storetype PKCS12 -keystore "$env:USERPROFILE\traductor.jks" -alias traductor -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Traductor"
```

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -exportcert -keystore "$env:USERPROFILE\traductor.jks" -alias traductor -file "$env:USERPROFILE\traductor.cer"
```

- `traductor.cer` es **público**: es lo único que se entrega para hacer el traspaso.
- `traductor.jks` y la contraseña **no se comparten**, ni en un chat. Guardar el archivo en dos sitios
  (por ejemplo, un disco externo y una nube privada) y la contraseña en un gestor de contraseñas.

## 2. Hacer el traspaso (una sola vez)

**2A. Lo instalado lleva la clave temporal.** En el contenedor que la conserva, con el `.cer`:

```bash
java -cp "$ANDROID_HOME/build-tools/36.0.0/lib/apksigner.jar" scripts/Traspaso.java ~/.android/debug.keystore traductor.cer firma/traductor.lineage
```

**2B. Lo instalado lleva la clave de Windows.** En ese Windows (pide la contraseña de la nueva):

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" rotate --out "$env:USERPROFILE\traductor.lineage" --old-signer --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android --new-signer --ks "$env:USERPROFILE\traductor.jks" --ks-key-alias traductor
```

`traductor.lineage` es público y se guarda en esta carpeta.

La huella nueva, en minúsculas y sin dos puntos, va en `certificado.sha256`.

## 3. Guardar la clave en GitHub (la persona propietaria)

Copia el archivo como texto en el portapapeles:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\traductor.jks")) | Set-Clipboard
```

En el repositorio: **Settings → Secrets and variables → Actions → New repository secret**.

- `TRADUCTOR_KEYSTORE_BASE64`: pegar el portapapeles.
- `TRADUCTOR_KEYSTORE_PASSWORD`: la contraseña.

GitHub no vuelve a enseñar un secreto: **no sirve como única copia.**

## 4. Sacar un APK

1. Subir `versionCode` en `app/build.gradle.kts` y subir el cambio.
2. **Actions → APK firmado → Run workflow**, o desde una sesión de Claude Code:
   `gh api -X POST repos/Ragnarok1771/Traductor-para-Repisa/actions/workflows/apk.yml/dispatches -f ref=RAMA`.
   Compila, pasa las pruebas y firma en otra máquina.
3. `scripts/firmar.sh` se niega a entregar si el certificado, el paquete o el versionCode no cuadran.
4. El APK queda tres días en «Artifacts». No se publica ninguna versión, pero **en un repositorio
   público puede descargarlo cualquiera con cuenta de GitHub.**
5. Una sesión de Claude Code puede lanzar la compilación, pero no bajar el APK mientras su entorno no
   permita el almacén de GitHub (`*.blob.core.windows.net`). Se baja a mano desde «Artifacts».
6. Al entregarlo, poner su versionCode en `ultima-entrega`.

Para firmar en un equipo propio, sin GitHub: `scripts/firmar.sh` con las dos variables que explica.

## Si se pierde el contenedor

El código, las reglas y los dos archivos públicos están en el repositorio, y la clave, en GitHub y
en las copias. Un contenedor nuevo no necesita la clave.
