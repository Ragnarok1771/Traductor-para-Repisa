# Actualizar sin perder tus ajustes

Android solo instala encima si la firma es la misma. Tu 0.3.0 lleva la clave de
depuración de tu Windows. El APK entregado lleva otra, así que hay dos caminos.

## A. Refirmar con tu clave (conserva los ajustes)

En PowerShell, dentro de la carpeta del proyecto. Cambia `36.0.0` por la versión
de `build-tools` que tengas.

```bash
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" sign --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android --out releases\Traductor-0.4.1-firmado.apk releases\Traductor-0.4.1-arm64.apk
```

Comprueba la firma:

```bash
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs releases\Traductor-0.4.1-firmado.apk
```

Tiene que mostrar este SHA-256, el de tu 0.3.0 instalada:

`aa872f7b62e4bf86bf4bbc74827c66fd30eb2eff0f2bc516264fbbc7360f9f2e`

Si sale otro, no lo instales encima: usa el camino B.

## B. Desinstalar e instalar

Más simple, pero se pierden los ajustes, el historial y los modelos descargados.

## Clave propia

Mientras la app sea solo para ti, no hace falta cambiar nada: compilando en tu
Windows, Gradle firma siempre con `%USERPROFILE%\.android\debug.keystore`. Guarda
una copia de ese archivo; si se pierde, no podrás actualizar encima.

Antes de publicarla, crea una clave propia. Pide una contraseña y se guarda en tu
carpeta de usuario, nunca en el proyecto:

```bash
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore "$env:USERPROFILE\traductor.jks" -alias traductor -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Traductor"
```

Después añade estas dos líneas a `%USERPROFILE%\.gradle\gradle.properties` (con
barras `/` en la ruta):

```properties
traductor.keystore=C:/Users/TU_USUARIO/traductor.jks
traductor.keystore.password=TU_CONTRASEÑA
```

Desde ahí `assembleRelease` firma con ella. Cambiar de clave obliga a desinstalar
una vez, con lo que se pierden ajustes, historial y modelos. Guarda el archivo y
la contraseña en dos sitios: sin ellos nadie podrá actualizar la aplicación.
