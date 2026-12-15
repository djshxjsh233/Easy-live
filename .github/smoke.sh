#!/bin/bash
set -u
mkdir -p evidence
adb install -r app-debug.apk || exit 1
for SITE in bilibili huya douyin kuaishou douyu; do
  case $SITE in
    bilibili) NAME="哔哩哔哩";; huya) NAME="虎牙";; douyin) NAME="抖音";;
    kuaishou) NAME="快手";; douyu) NAME="斗鱼";;
  esac
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "$NAME"
  sleep 12
  adb shell screencap -p /sdcard/${SITE}-list.png
  adb pull /sdcard/${SITE}-list.png evidence/${SITE}-list.png
  adb logcat -d > evidence/${SITE}-list-log.txt
  grep "siteList" evidence/${SITE}-list-log.txt | tail -3 || true
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "$NAME" --ez auto_first_room true
  sleep 18
  adb shell screencap -p /sdcard/${SITE}-room.png
  adb pull /sdcard/${SITE}-room.png evidence/${SITE}-room.png
  adb logcat -d > evidence/${SITE}-room-log.txt
  echo "=== $SITE playback ==="
  grep -E "PureLiveNative|isPlaying" evidence/${SITE}-room-log.txt | tail -10 || true
  if [ "$SITE" != "douyu" ]; then
    grep -q "isPlaying=true" evidence/${SITE}-room-log.txt || echo "WARN $SITE isPlaying not seen"
  fi
done
adb shell pidof com.muse.purelive || exit 1
ls -la evidence/
