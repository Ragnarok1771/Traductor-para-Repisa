#!/usr/bin/env bash
# Compila OpenCV con solo lo que usan PaddleOCR y Meiki (core e imgproc), en lugar de la biblioteca completa.
#   scripts/opencv/compilar.sh [abi]      → app/build/opencv/<abi>/libopencv_java4.so
# app/build.gradle.kts la usa si está; si no, usa la completa que publica OpenCV. Las clases Java son siempre las suyas.
set -euo pipefail
abi="${1:-arm64-v8a}"
raiz=$(cd "$(dirname "$0")/../.." && pwd)
version=$(sed -n 's/^opencv = "\(.*\)"/\1/p' "$raiz/gradle/libs.versions.toml")
huella=1d40ca017ea51c533cf9fd5cbde5b5fe7ae248291ddf2af99d4c17cf8e13017d
ndk="${ANDROID_HOME:?}/ndk/28.2.13676358"
cmake="$ANDROID_HOME/cmake/3.22.1/bin/cmake"; [ -x "$cmake" ] || cmake=cmake
obra="${OPENCV_OBRA:-$raiz/app/build/opencv/obra}"
salida="$raiz/app/build/opencv/$abi"
export PATH="$ANDROID_HOME/cmake/3.22.1/bin:$PATH"
# KleidiCV acelera el ARM y la oficial lo lleva. Viene de gitlab.arm.com: SIN_KLEIDICV=1 donde no se pueda descargar.
kleidi=OFF; [ "$abi" = arm64-v8a ] && [ -z "${SIN_KLEIDICV:-}" ] && kleidi=ON
mkdir -p "$obra" "$salida"

[ -s "$obra/fuente.tgz" ] || curl -fsSL -o "$obra/fuente.tgz" "https://codeload.github.com/opencv/opencv/tar.gz/refs/tags/$version"
echo "$huella  $obra/fuente.tgz" | sha256sum -c --quiet
[ -d "$obra/opencv-$version" ] || tar -xzf "$obra/fuente.tgz" -C "$obra"

"$cmake" -S "$obra/opencv-$version" -B "$obra/$abi" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-29 \
  -DANDROID_STL=c++_shared -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DBUILD_LIST=core,imgproc,java -DBUILD_JAVA=ON -DBUILD_ANDROID_PROJECTS=OFF -DJava_FOUND=ON -DANDROID_PROJECTS_BUILD_TYPE=NINGUNO -DANDROID_BUILD_BASE_DIR="$obra/$abi/android" -DANDROID_TMP_INSTALL_BASE_DIR="$obra/$abi/instalar" -DBUILD_ANDROID_EXAMPLES=OFF \
  -DBUILD_TESTS=OFF -DBUILD_PERF_TESTS=OFF -DBUILD_EXAMPLES=OFF -DBUILD_DOCS=OFF -DBUILD_opencv_apps=OFF \
  -DWITH_OPENCL=OFF -DWITH_ITT=OFF -DBUILD_ITT=OFF -DWITH_EIGEN=OFF -DWITH_TBB=OFF -DWITH_PROTOBUF=OFF -DWITH_KLEIDICV="$kleidi" -DWITH_CAROTENE=ON \
  -DOPENCV_ENABLE_NONFREE=OFF -DBUILD_ZLIB=ON \
  -DCMAKE_C_FLAGS="-ffile-prefix-map=$obra/=" -DCMAKE_CXX_FLAGS="-ffile-prefix-map=$obra/=" > "$obra/cmake.log"
[ $kleidi = OFF ] || grep -qi "Custom HAL.*kleidicv" "$obra/cmake.log" || { echo "Falta KleidiCV: no se pudo descargar" >&2; exit 1; }
"$cmake" --build "$obra/$abi" --target opencv_java -j "${HILOS:-$(nproc)}" > "$obra/compilar.log"
lib=$(find "$obra/$abi" -name libopencv_java4.so | head -1)
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded -o "$salida/libopencv_java4.so" "$lib"
ls -l "$salida/libopencv_java4.so"
