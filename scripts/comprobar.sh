#!/usr/bin/env bash
# Comprueba que un APK firmado es Traductor, lleva la clave permanente y el traspaso, y no es más viejo que lo entregado.
#   scripts/comprobar.sh Traductor.apk        (MINIMO=n exige otro versionCode mínimo)
set -euo pipefail
firma="${FIRMA:-$(dirname "$0")/../firma}"
herramientas="${ANDROID_HOME:?}/build-tools/36.0.0"
entregado=$(cat "$firma/ultima-entrega")

huella=$("$herramientas/apksigner" verify --min-sdk-version 29 --print-certs "$1" | sed -n 's/^Signer.*certificate SHA-256 digest: //p')
paquete=$("$herramientas/aapt2" dump badging "$1" | sed -n 1p)
codigo=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<< "$paquete")
[ "$huella" = "$(tr -d ' \r\n' < "$firma/certificado.sha256")" ] || { echo "El certificado no es el permanente: $huella" >&2; exit 1; }
[[ "$paquete" == *"name='com.yumikata.app'"* ]] || { echo "No es Traductor: $paquete" >&2; exit 1; }
[ "$codigo" -ge "${MINIMO:-$entregado}" ] || { echo "versionCode $codigo no vale: el último entregado es $entregado" >&2; exit 1; }
# Sin el traspaso dentro, Android rechazaría el APK sobre una instalación con la clave anterior.
traspaso() { "$herramientas/apksigner" lineage --in "$1" --print-certs | grep -E 'SHA-256|installed data'; }
dentro=$(traspaso "$1")
[ "$dentro" = "$(traspaso "$firma/traductor.lineage")" ] || { echo "El APK no lleva el traspaso de firma" >&2; exit 1; }
echo "$paquete"
echo "Traspaso dentro del APK:"; echo "$dentro"
echo "Correcto: versionCode $codigo (último entregado: $entregado), certificado $huella"
