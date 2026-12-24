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

huella=$("$herramientas/apksigner" verify --min-sdk-version 29 --print-certs "$borrador" | sed -n 's/^Signer.*certificate SHA-256 digest: //p')
paquete=$("$herramientas/aapt2" dump badging "$borrador" | sed -n 1p)
codigo=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<< "$paquete")
[ "$huella" = "$(tr -d ' \r\n' < "$firma/certificado.sha256")" ] || { echo "El certificado no es el permanente: $huella" >&2; exit 1; }
[[ "$paquete" == *"name='com.yumikata.app'"* ]] || { echo "No es Traductor: $paquete" >&2; exit 1; }
[ "$codigo" -gt "$(cat "$firma/ultima-entrega")" ] || { echo "versionCode $codigo no es mayor que el último entregado" >&2; exit 1; }
# Sin el traspaso dentro, Android rechazaría el APK sobre una instalación con la clave anterior.
traspaso() { "$herramientas/apksigner" lineage --in "$1" --print-certs | grep -E 'SHA-256|installed data'; }
dentro=$(traspaso "$borrador")
[ "$dentro" = "$(traspaso "$firma/traductor.lineage")" ] || { echo "El APK no lleva el traspaso de firma" >&2; exit 1; }
mv "$borrador" "$2"
echo "$paquete"
echo "Traspaso dentro del APK:"; echo "$dentro"
echo "Correcto: versionCode $codigo (último entregado: $(cat "$firma/ultima-entrega")), certificado $huella"
sha256sum "$2"
