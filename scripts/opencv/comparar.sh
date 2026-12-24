#!/usr/bin/env bash
# Comprueba que el OpenCV reducido dé los mismos bytes que el completo en todo lo que usa la app, con ARM simulado.
#   scripts/opencv/comparar.sh   (después de compilar.sh y de compilar la app; necesita qemu-user y e2fsprogs)
# Los milisegundos que escribe son del simulador: no dicen nada de la velocidad en una consola.
set -euo pipefail
raiz=$(cd "$(dirname "$0")/../.." && pwd)
version=$(sed -n 's/^opencv = "\(.*\)"/\1/p' "$raiz/gradle/libs.versions.toml")
obra="${OPENCV_OBRA:-$raiz/app/build/opencv/obra}/comparar"
nueva="$raiz/app/build/opencv/arm64-v8a/libopencv_java4.so"
ndk="${ANDROID_HOME:?}/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin"
mkdir -p "$obra"/{sistema,completa,reducida}; cd "$obra"

# El cargador y la biblioteca de C de Android, de su imagen oficial.
if [ ! -s sistema/linker64 ]; then
  curl -fsSL -o imagen.zip https://dl.google.com/android/repository/sys-img/aosp_atd/arm64-v8a-30_r02.zip
  # La partición «system» empieza a 3 MiB y ocupa 736.
  unzip -p imagen.zip arm64-v8a/system.img | { head -c 3145728 > /dev/null; head -c 771751936 > system.ext4; cat > /dev/null; }
  for f in lib64/bootstrap/{libc,libm,libdl,libdl_android}.so lib64/{liblog,libz,libc++,libbase}.so bin/bootstrap/linker64; do
    debugfs -R "dump /system/$f sistema/$(basename "$f")" system.ext4 2> /dev/null
  done
  chmod +x sistema/linker64; rm -f imagen.zip system.ext4
fi
# La completa, de donde la dejó Gradle al compilar.
completa=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches" -name "opencv-$version.aar" | head -1)
unzip -qoj "${completa:?compila antes la app}" 'jni/arm64-v8a/*' -d completa
cp "$nueva" completa/libc++_shared.so reducida/

# Lo que solo la completa necesita para cargarse, vacío: nada de eso se llama.
"$ndk/llvm-nm" -D --undefined-only completa/libopencv_java4.so | sed -n 's/.* U \(A[A-Za-z0-9_]*\).*/\1/p' | sort -u |
  sed 's/.*/int &(){return -1;}/' > vacias.c
for l in mediandk android jnigraphics; do "$ndk/aarch64-linux-android29-clang" -w -shared -o "sistema/lib$l.so" vacias.c; done
"$ndk/aarch64-linux-android29-clang++" -O2 -static-libstdc++ -w -o comparar "$raiz/scripts/opencv/comparar.cpp" -ldl

python3 -m venv py && py/bin/pip -q install pillow
py/bin/python - "$raiz/app/src/test/resources/escenas/01.jpg" <<'P'
import struct, sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGBA")
open("pantalla.raw", "wb").write(struct.pack("ii", *im.size) + im.tobytes())
P
for v in completa reducida; do
  echo "== $v"
  qemu-aarch64 -E LD_LIBRARY_PATH="$obra/$v:$obra/sistema" sistema/linker64 "$obra/comparar" "$obra/$v/libopencv_java4.so" pantalla.raw "$v.bin" 3 2>&1 | tee "$v.log" | grep -v "unused DT"
  grep -qx fin "$v.log"
done
cmp completa.bin reducida.bin && echo "Idénticas: $(stat -c %s reducida.bin) bytes de resultados"
