# Actualizar sin perder tus ajustes

Android solo instala encima si la firma es la misma. Tu 0.3.0 lleva la clave de
depuración de tu Windows. El APK entregado lleva otra, así que hay dos caminos.

## A. Refirmar con tu clave (conserva los ajustes)

En PowerShell, dentro de la carpeta del proyecto. Cambia `36.0.0` por la versión
de `build-tools` que tengas.

```bash
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" sign --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android --out releases\Traductor-0.4.0-firmado.apk releases\Traductor-0.4.0-arm64.apk
```

Comprueba la firma:

```bash
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs releases\Traductor-0.4.0-firmado.apk
```

Tiene que mostrar este SHA-256, el de tu 0.3.0 instalada:

`aa872f7b62e4bf86bf4bbc74827c66fd30eb2eff0f2bc516264fbbc7360f9f2e`

Si sale otro, no lo instales encima: usa el camino B.

## B. Desinstalar e instalar

Más simple, pero se pierden los ajustes, el historial y los modelos descargados.

## Para el futuro

Conviene crear una clave propia de Traductor antes de publicar nada y guardarla
fuera del repositorio con copia de seguridad: si se pierde, nadie podrá
actualizar.
