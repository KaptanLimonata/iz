#!/bin/bash
# Emulator helper: ./tools/emu.sh install | launch [s] | stop | shot <name> [wait] | tap x y [wait] | swipe x1 y1 x2 y2 [ms] | back | key K | text "..." | log [n] | clearlog
export MSYS_NO_PATHCONV=1
ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WROOT="$(cygpath -m "$ROOT")"
PKG=io.github.kaptanlimonata.iz.debug
case "$1" in
  up) (cd "$LOCALAPPDATA/Android/Sdk/emulator" && (./emulator.exe -avd Pixel_8 -no-window -no-audio -no-boot-anim -gpu ${EMU_GPU:-swiftshader_indirect} -no-snapshot-load > "$TEMP/emu.log" 2>&1 &)); for i in $(seq 1 80); do b=$("$ADB" -e shell getprop sys.boot_completed 2>/dev/null | tr -d ''); if [ "$b" = "1" ]; then echo "boot ok ($((i*3))s)"; sleep 8; break; fi; sleep 3; done ;;
  install) "$ADB" -e install -r "$(cygpath -w "$ROOT/android/app/build/outputs/apk/debug/app-debug.apk")" | tail -1 ;;
  launch) "$ADB" -e shell am start -n $PKG/io.github.kaptanlimonata.iz.MainActivity >/dev/null; sleep ${2:-3} ;;
  stop) "$ADB" -e shell am force-stop $PKG ;;
  shot) sleep ${3:-1}; "$ADB" -e exec-out screencap -p > "$ROOT/design/shots/$2.png"
        python -c "from PIL import Image; im=Image.open('$WROOT/design/shots/$2.png'); im.resize((450,1000)).save('$WROOT/design/shots/$2_s.png')"; echo "shot $2" ;;
  tap) "$ADB" -e shell input tap $2 $3; sleep ${4:-1} ;;
  swipe) "$ADB" -e shell input swipe $2 $3 $4 $5 ${6:-300}; sleep 1 ;;
  back) "$ADB" -e shell input keyevent KEYCODE_BACK; sleep 1 ;;
  key) "$ADB" -e shell input keyevent $2; sleep 1 ;;
  text) "$ADB" -e shell input text "$2"; sleep 1 ;;
  log) "$ADB" -e logcat -d -s AndroidRuntime:E System.err:W | tail -${2:-30} ;;
  clearlog) "$ADB" -e logcat -c ;;
esac
