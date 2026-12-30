#!/usr/bin/env bash
set -euo pipefail
case "$1" in
  arm64) abi=arm64-v8a; platform=linux/arm64; arch=aarch64; cc=aarch64-linux-android24-clang ;;
  armv7) abi=armeabi-v7a; platform=linux/arm/v7; arch=arm; cc=armv7a-linux-androideabi24-clang ;;
  emulator) abi=x86_64; platform=linux/amd64; arch=x86_64; cc=x86_64-linux-android24-clang ;;
  *) exit 2 ;;
esac
src=app/src/$1
assets=$src/assets
libs=$src/jniLibs/$abi
mkdir -p "$assets" "$libs" .work
python3 tools/native.py "$arch" "$libs"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/$cc" -fPIE -pie -Os -Wl,-z,max-page-size=16384 -o "$libs/libsession.so" tools/session.c
cid=$(docker run -d --platform "$platform" --volume "$PWD/guest:/opt/setup:ro" alpine:3.22 sleep 2400)
trap 'docker rm -f "$cid" >/dev/null' EXIT
docker exec "$cid" sh /opt/setup/install.sh
docker exec "$cid" apk info -v > "$assets/installed.txt"
docker export "$cid" -o ".work/$1.tar"
python3 tools/pack.py ".work/$1.tar" "$assets/rootfs.zip"
du -h "$assets/rootfs.zip"
docker exec "$cid" sh /opt/setup/check.sh
