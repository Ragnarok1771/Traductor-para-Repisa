# Firma permanente de Traductor

Android solo instala una actualización encima si reconoce la firma anterior. Aquí solo hay datos
públicos: **la clave y su contraseña no se guardan nunca en el repositorio.**

| Archivo | Qué es |
|---|---|
| `certificado.sha256` | Huella del certificado permanente. *Pendiente: falta crear la clave.* |
| `traductor.lineage` | Traspaso de la clave de depuración a la permanente. *Pendiente.* |
| `ultima-entrega` | versionCode del último APK entregado. Se sube en cada entrega. |

## Situación

- Los APK 0.4.0, 0.4.1 y 0.4.4 llevan una clave de depuración creada en un contenedor temporal:
  `06fc2af55ef765b46bf470d5467c063cb480f9c657a44b571ab7ae8373098172`.
- Android 9 o posterior admite cambiar de clave **sin desinstalar** si la vieja firma un traspaso a
  la nueva (firma v3). Hace falta la vieja una sola vez, para crear `traductor.lineage`.
- Desde ese momento perder la clave vieja da igual, y perder la nueva no: sin ella no hay más
  actualizaciones.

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

## 2. Hacer el traspaso (una vez, donde esté la clave vieja)

```bash
java -cp "$ANDROID_HOME/build-tools/36.0.0/lib/apksigner.jar" scripts/Traspaso.java ~/.android/debug.keystore traductor.cer firma/traductor.lineage
```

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
2. **Actions → APK firmado → Run workflow.** Compila, pasa las pruebas y firma en otra máquina.
3. `scripts/firmar.sh` se niega a entregar si el certificado, el paquete o el versionCode no cuadran.
4. El APK queda tres días en «Artifacts». No se publica ninguna versión, pero **en un repositorio
   público puede descargarlo cualquiera con cuenta de GitHub.**
5. Al entregarlo, poner su versionCode en `ultima-entrega`.

Para firmar en un equipo propio, sin GitHub: `scripts/firmar.sh` con las dos variables que explica.

## Si se pierde el contenedor

El código, las reglas y los dos archivos públicos están en el repositorio, y la clave, en GitHub y
en las copias. Un contenedor nuevo no necesita la clave.
