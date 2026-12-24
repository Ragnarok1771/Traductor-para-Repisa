#!/usr/bin/env bash
# Firma un APK con la clave permanente y se niega a dejarlo si no se puede instalar encima del anterior.
#   TRADUCTOR_KEYSTORE=ruta.jks TRADUCTOR_KEYSTORE_PASSWORD=… scripts/firmar.sh entrada.apk salida.apk
set -euo pipefail
firma="${FIRMA:-$(dirname "$0")/../firma}"
herramientas="${ANDROID_HOME:?}/build-tools/36.0.0"
: "${TRADUCTOR_KEYSTORE:?falta la ruta de la clave}" "${TRADUCTOR_KEYSTORE_PASSWORD:?falta la contraseña}"
export TRADUCTOR_KEYSTORE_PASSWORD
[ -s "$firma/traductor.lineage" ] && [ -s "$firma/certificado.sha256" ] || { echo "Falta el traspaso de firma: firma/README.md" >&2; exit 1; }

borrador="$2.sin-comprobar"
trap 'rm -f "$borrador" "$borrador.idsig"' EXIT
# Solo v3: es la que lleva el traspaso, y vale desde Android 9 (la app pide 10).
"$herramientas/apksigner" sign --ks "$TRADUCTOR_KEYSTORE" --ks-key-alias traductor --ks-pass env:TRADUCTOR_KEYSTORE_PASSWORD \
  --lineage "$firma/traductor.lineage" --rotation-min-sdk-version 28 \
  --v1-signing-enabled false --v2-signing-enabled false --out "$borrador" "$1"

# Un APK nuevo tiene que subir el versionCode.
MINIMO=$(( $(cat "$firma/ultima-entrega") + 1 )) "$(dirname "$0")/comprobar.sh" "$borrador"
mv "$borrador" "$2"
sha256sum "$2"
