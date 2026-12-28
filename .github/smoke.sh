#!/bin/bash
set -u
mkdir -p evidence
adb install -r app-debug.apk || exit 1
# Grant notifications up front: the first manually-opened room
# (category drill-down) otherwise pops the POST_NOTIFICATIONS
# dialog and the smoke back key dismisses the dialog instead of
# leaving the player (v0.9.95 category-back WARN root cause).
adb shell pm grant com.muse.purelive android.permission.POST_NOTIFICATIONS || true
# Pre-confirm the immersive-mode hint: the first fullscreen entry
# otherwise pops "Viewing full screen / GOT IT" over the centre and
# swallows the exit double-tap.
adb shell settings put secure immersive_mode_confirmations confirmed || true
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
  # Kuaishou list fetch is slow from the overseas emulator; give the
  # first room time to actually enter before judging first frame.
  if [ "$SITE" = "kuaishou" ]; then sleep 18; fi
  adb shell screencap -p /sdcard/${SITE}-room.png
  adb pull /sdcard/${SITE}-room.png evidence/${SITE}-room.png
  sleep 8
  adb shell screencap -p /sdcard/${SITE}-room-later.png
  adb pull /sdcard/${SITE}-room-later.png evidence/${SITE}-room-later.png
  if cmp -s evidence/${SITE}-room.png evidence/${SITE}-room-later.png; then
    echo "WARN $SITE picture static over 8s"
  else
    echo "PICTURE_UPDATING_OK $SITE"
  fi
  adb logcat -d > evidence/${SITE}-room-log.txt
  echo "=== $SITE playback ==="
  grep -E "PureLiveNative|isPlaying" evidence/${SITE}-room-log.txt | tail -10 || true
  grep "summaryPlay" evidence/${SITE}-room-log.txt | tail -2 || true
  grep -q "isPlaying=true" evidence/${SITE}-room-log.txt || echo "WARN $SITE isPlaying not seen"
  grep -q "firstFrame rendered" evidence/${SITE}-room-log.txt \
    && echo "FIRST_FRAME_OK $SITE index=0" || echo "WARN $SITE index=0 no firstFrame"
done
adb shell pidof com.muse.purelive || exit 1
ls -la evidence/

# --- Extra checks: huya long playback, back-to-list, category levels ---
echo "=== douyin api-first + bilibili quality ladder (direct room fetch) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true
sleep 22
adb logcat -d > evidence/douyin-direct-pre-log.txt
DY_RID=$(grep -oE "douyinFreshFetch room=[0-9]+" evidence/douyin-direct-pre-log.txt | head -1 | grep -oE "[0-9]+$")
grep -E "douyinFreshFetch|douyin fetch via" evidence/douyin-direct-pre-log.txt | tail -3 || true
echo "douyin direct web_rid=$DY_RID"
if [ -n "$DY_RID" ]; then
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --es auto_room_id "$DY_RID"
  sleep 25
  adb shell screencap -p /sdcard/douyin-api-first.png
  adb pull /sdcard/douyin-api-first.png evidence/douyin-api-first.png
  adb logcat -d > evidence/douyin-api-first-log.txt
  grep -E "douyin fetch via|lineState site=抖音|firstFrame" evidence/douyin-api-first-log.txt | tail -5 || true
  if grep -q "douyin fetch via api ok" evidence/douyin-api-first-log.txt; then
    echo "DOUYIN_API_FIRST_OK"
  elif grep -q "douyin fetch via html ok" evidence/douyin-api-first-log.txt; then
    echo "WARN douyin api failed, html fallback served (see log)"
  else
    echo "WARN douyin fetch path not logged"
  fi
else
  echo "WARN douyin web_rid not captured for direct fetch"
fi
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 25
adb shell screencap -p /sdcard/bilibili-quality.png
adb pull /sdcard/bilibili-quality.png evidence/bilibili-quality.png
adb logcat -d > evidence/bilibili-quality-log.txt
grep -E "bilibili qualities=|lineState site=哔哩哔哩" evidence/bilibili-quality-log.txt | tail -3 || true
# Any bilibili room log from this run may carry the multi-tier
# ladder (first room alone is a single downgraded sample).
if grep -Eqh "bilibili qualities=\[[^]]*,[^]]*\]" evidence/bilibili-quality-log.txt evidence/bilibili-room-log.txt evidence/bilibili-room*-log.txt 2>/dev/null; then
  echo "BILIBILI_QUALITY_LADDER_OK"
elif grep -Eq "bilibili qualities=\[[^]]*\] accept=\[[0-9, ]+\]" evidence/bilibili-quality-log.txt; then
  # Server offered a single accept_qn to this anonymous overseas
  # session (accept=[10000] in v0.9.95 evidence): the ladder code
  # unions accept_qn, so this is a server downgrade, not a lost
  # tier. Domestic/logged-in ladder stays a device check.
  echo "WARN bilibili quality single-tier accept (server downgrade, see log)"
else
  echo "WARN bilibili quality ladder not multi-tier in log"
fi

echo "=== huya long playback (120s) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "虎牙" --ez auto_first_room true
sleep 20
adb shell screencap -p /sdcard/huya-long-start.png
adb pull /sdcard/huya-long-start.png evidence/huya-long-start.png
sleep 120
adb shell screencap -p /sdcard/huya-long-end.png
adb pull /sdcard/huya-long-end.png evidence/huya-long-end.png
adb logcat -d > evidence/huya-long-log.txt
grep -E "isPlaying|playerError|retry line|failover" evidence/huya-long-log.txt | tail -15 || true
# last isPlaying state must be true and no give-up to mpv
tail -n +1 evidence/huya-long-log.txt | grep "isPlaying=" | tail -1 | grep -q "isPlaying=true" \
  && echo "HUYA_LONG_OK" || echo "WARN huya long playback not playing at end"
echo "=== douyin long playback (600s) + portrait aspect ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true
sleep 25
adb shell screencap -p /sdcard/douyin-long-start.png
adb pull /sdcard/douyin-long-start.png evidence/douyin-long-start.png
# 10-minute long-play: screenshot every 120s, count stalls.
for i in 1 2 3 4 5; do
  sleep 120
  adb shell screencap -p /sdcard/douyin-long-$i.png
  adb pull /sdcard/douyin-long-$i.png evidence/douyin-long-$i.png
  echo "douyin long checkpoint $i/5 at $((i*120))s"
done
adb shell screencap -p /sdcard/douyin-long-end.png
adb pull /sdcard/douyin-long-end.png evidence/douyin-long-end.png
adb logcat -d > evidence/douyin-long-log.txt
grep -E "playLine|lineState site=抖音|aspectFit|playIntent|focusSuppressed|isPlayingUi|playerError|retry line|failover|stall watchdog|stall progressing|rebufferStart|rebufferEnd|autoDowngrade|loadRetry|kernel_auto|douyinDefaultCap" evidence/douyin-long-log.txt | tail -40 || true
echo "DOUYIN_LONG_STATS rebufferStart=$(grep -c rebufferStart evidence/douyin-long-log.txt || true) rebufferEnd=$(grep -c rebufferEnd evidence/douyin-long-log.txt || true) stallFired=$(grep -c 'stall watchdog fired' evidence/douyin-long-log.txt || true) failover=$(grep -c 'failover to line' evidence/douyin-long-log.txt || true) autoDowngrade=$(grep -c autoDowngrade evidence/douyin-long-log.txt || true) firstFrame=$(grep -c 'firstFrame rendered' evidence/douyin-long-log.txt || true)"
tail -n +1 evidence/douyin-long-log.txt | grep "isPlaying=" | tail -1 | grep -q "isPlaying=true" \
  && echo "DOUYIN_LONG_OK" || echo "WARN douyin long playback not playing at end"
# No intent flip to false during steady playback (icon must not become play)
if grep -q "isPlayingUi=false" evidence/douyin-long-log.txt; then
  echo "WARN douyin intent flipped false during long playback"
  grep "isPlayingUi=false" evidence/douyin-long-log.txt | tail -3 || true
else
  echo "DOUYIN_INTENT_STABLE_OK"
fi
grep -q "aspectFitSurface" evidence/douyin-long-log.txt \
  && echo "DOUYIN_ASPECT_LOG_OK" || echo "WARN douyin aspectFit log not seen"
echo "=== back key returns to list ==="
adb shell input keyevent 4
sleep 3
adb shell screencap -p /sdcard/back-to-list.png
adb pull /sdcard/back-to-list.png evidence/back-to-list.png
adb logcat -d > evidence/back-log.txt
grep -q "back to list" evidence/back-log.txt && echo "BACK_OK" || echo "WARN back-to-list not seen"
adb shell pidof com.muse.purelive && echo "APP_ALIVE_AFTER_BACK" || echo "WARN app exited after back"
echo "=== categories first level ==="
for SITE in bilibili huya douyu kuaishou douyin; do
  case $SITE in
    bilibili) NAME="哔哩哔哩";; huya) NAME="虎牙";; douyu) NAME="斗鱼";; kuaishou) NAME="快手";; douyin) NAME="抖音";;
  esac
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "$NAME" --ei tab 2
  sleep 12
  adb shell screencap -p /sdcard/${SITE}-categories.png
  adb pull /sdcard/${SITE}-categories.png evidence/${SITE}-categories.png
  adb logcat -d > evidence/${SITE}-categories-log.txt
  grep "categories site=" evidence/${SITE}-categories-log.txt | tail -2 || true
  grep -q "categories site=$NAME" evidence/${SITE}-categories-log.txt \
    && echo "CATEGORIES_OK $SITE" || echo "WARN $SITE categories not logged"
done
echo "=== douyin category drill-down ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ei tab 2
sleep 14
adb shell screencap -p /sdcard/douyin-categories-l1.png
adb pull /sdcard/douyin-categories-l1.png evidence/douyin-categories-l1.png
adb shell input tap 270 780
sleep 4
adb shell screencap -p /sdcard/douyin-categories-l2.png
adb pull /sdcard/douyin-categories-l2.png evidence/douyin-categories-l2.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml evidence/douyin-categories-l2-ui.xml
grep -o "王者荣耀" evidence/douyin-categories-l2-ui.xml | head -1 || echo "WARN wangzhe sub not in l2 ui"
adb shell input tap 900 620
sleep 14
adb shell screencap -p /sdcard/douyin-category-rooms.png
adb pull /sdcard/douyin-category-rooms.png evidence/douyin-category-rooms.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml evidence/douyin-category-rooms-ui.xml
adb logcat -d > evidence/douyin-category-drill-log.txt
grep "categories site=" evidence/douyin-category-drill-log.txt | tail -2 || true
grep "douyinCategoryRooms" evidence/douyin-category-drill-log.txt | tail -2 || true
if grep -q "该分区暂无直播\|加载失败\|抖音分区需签名" evidence/douyin-category-rooms-ui.xml; then
  echo "WARN douyin category rooms empty/failed"
else
  echo "DOUYIN_CATEGORY_DRILL_OK"
fi
# Rooms must actually be the tapped partition, proven by SSR tag_name.
if grep -q "douyinCategoryRooms id=1_1010045 name=王者荣耀 .*rooms=15" evidence/douyin-category-drill-log.txt && grep -q "王者荣耀" evidence/douyin-category-rooms-ui.xml; then
  echo "DOUYIN_CATEGORY_ACCURATE_OK"
else
  echo "WARN douyin category rooms not proven wangzhe"
fi
echo "=== douyin category room play + back stays on room list ==="
adb shell input tap 270 720
sleep 20
adb shell screencap -p /sdcard/douyin-category-play.png
adb pull /sdcard/douyin-category-play.png evidence/douyin-category-play.png
adb shell input keyevent 4
sleep 4
adb shell screencap -p /sdcard/douyin-category-back.png
adb pull /sdcard/douyin-category-back.png evidence/douyin-category-back.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml evidence/douyin-category-back-ui.xml
adb logcat -d > evidence/douyin-category-back-log.txt
grep -E "categoryRoomsPage|categoryBack|back to list" evidence/douyin-category-back-log.txt | tail -5 || true
if grep -q "王者荣耀" evidence/douyin-category-back-ui.xml && ! grep -q "一级分类" evidence/douyin-category-back-ui.xml; then
  echo "CATEGORY_BACK_STAYS_OK"
else
  echo "WARN category back did not stay on room list"
fi
ls -la evidence/

# --- Pull-refresh list: scrolling near the end auto-loads the next page ---
echo "=== auto load-more on scroll ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩"
sleep 12
for i in 1 2 3 4 5 6; do adb shell input swipe 540 1900 540 500 250; sleep 2; done
sleep 8
adb shell screencap -p /sdcard/list-autoload.png
adb pull /sdcard/list-autoload.png evidence/list-autoload.png
adb logcat -d > evidence/list-autoload-log.txt
grep -E "autoLoadMore|siteList" evidence/list-autoload-log.txt | tail -6 || true
grep -q "autoLoadMore" evidence/list-autoload-log.txt \
  && echo "AUTOLOAD_OK" || echo "WARN autoLoadMore not seen"

# --- Multi-room check: rooms 2-5 per playable site must render frames ---
echo "=== multi-room playback ==="
for SITE in douyin huya bilibili kuaishou douyu; do
  case $SITE in
    bilibili) NAME="哔哩哔哩";; huya) NAME="虎牙";; douyin) NAME="抖音";; kuaishou) NAME="快手";; douyu) NAME="斗鱼";;
  esac
  for IDX in 1 2 3 4; do
   for ATTEMPT in 0 1; do
    RIDX=$((IDX + ATTEMPT * 5))
    adb shell am force-stop com.muse.purelive
    adb logcat -c
    adb shell am start -n com.muse.purelive/.MainActivity --es site "$NAME" --ez auto_first_room true --ei auto_room_index $RIDX
    sleep 22
    adb shell screencap -p /sdcard/${SITE}-room${IDX}.png
    adb pull /sdcard/${SITE}-room${IDX}.png evidence/${SITE}-room${IDX}.png
    sleep 8
    adb shell screencap -p /sdcard/${SITE}-room${IDX}-later.png
    adb pull /sdcard/${SITE}-room${IDX}-later.png evidence/${SITE}-room${IDX}-later.png
    adb logcat -d > evidence/${SITE}-room${IDX}-log.txt
    # A hot-list room that ended / has no lines never enters the
    # player (v0.9.98 douyu index=2: refreshNoLinesHidden, static
    # list page, no firstFrame). That is a room-source miss, not a
    # frozen picture: classify it and try a different room once
    # instead of reporting picture static.
    if ! grep -q "firstFrame rendered" evidence/${SITE}-room${IDX}-log.txt \
       && grep -Eq "openRoomNoLines|refreshNoLinesHidden" evidence/${SITE}-room${IDX}-log.txt; then
      echo "WARN $SITE index=$IDX room-unavailable (retry index=$((IDX + 5)))"
      grep -E "openRoomNoLines|refreshNoLinesHidden" evidence/${SITE}-room${IDX}-log.txt | tail -2 || true
      [ "$ATTEMPT" = 0 ] && continue
      echo "WARN $SITE index=$IDX no firstFrame"
      break
    fi
    if cmp -s evidence/${SITE}-room${IDX}.png evidence/${SITE}-room${IDX}-later.png; then
      # Byte-identical over 8s with a first frame (v0.9.98 bilibili
      # index=2/3) is undecidable from two shots: static-source
      # room vs frozen-after-first-frame, and the 12s freeze
      # watchdog has not fired yet at 8s. Third shot past the
      # watchdog + diagnostic log tail decides.
      sleep 6
      adb shell screencap -p /sdcard/${SITE}-room${IDX}-third.png
      adb pull /sdcard/${SITE}-room${IDX}-third.png evidence/${SITE}-room${IDX}-third.png
      adb logcat -d > evidence/${SITE}-room${IDX}-log.txt
      if cmp -s evidence/${SITE}-room${IDX}.png evidence/${SITE}-room${IDX}-third.png; then
        echo "WARN $SITE index=$IDX picture static over 14s"
        grep -E "isPlaying|frozen|lineChanged|summaryPlay|openRoomNoLines|playerError|playbackState" evidence/${SITE}-room${IDX}-log.txt | tail -8 || true
      else
        echo "PICTURE_UPDATING_OK $SITE index=$IDX (late, third shot)"
      fi
    else
      echo "PICTURE_UPDATING_OK $SITE index=$IDX"
    fi
    grep -E "geometryHint|geometry source=|aspectFitSurface" evidence/${SITE}-room${IDX}-log.txt | tail -4 || true
    if grep -q "firstFrame rendered" evidence/${SITE}-room${IDX}-log.txt; then
      echo "ROOM_OK $SITE index=$IDX firstFrame"
    else
      echo "WARN $SITE index=$IDX no firstFrame"
      grep -E "PureLiveNative" evidence/${SITE}-room${IDX}-log.txt | tail -6 || true
    fi
    break
   done
  done
done
ls -la evidence/

# Controls auto-hide 4s into playback, so the line chip is usually
# gone from the UI tree by the time smoke looks for it: tap the
# picture once to bring controls back, then tap the chip.
# The control bar auto-hides 4s after waking and one uiautomator
# dump+pull takes 1-3s on the emulator, so wake+tap must run as
# one tight sequence with no sleeps: v0.9.96 woke, slept 2s, then
# dumped -- the chip tap landed after the bar hid again, the
# menu never opened, and 线路2/清晰度/超清 all WARNed while the
# App controls themselves were fine (tap '线路' coordinates in
# the log, no lineMenuOpen). Waking is a toggle, so each attempt
# first tries the chip as-is, then toggles the picture and
# retries immediately; one attempt always aligns with the bar
# being up, and the menu item tap proves the menu really opened.
wake_controls() {
  # Tap the picture (portrait 16:9 box centre ~540,350) to toggle
  # controls; 540,700 lands in the danmaku list below.
  adb shell input tap 540 350
}
# $1=chip label $2=menu item $3=item exact flag ("" or exact)
open_menu_and_pick() {
  for _ in 1 2 3; do
    # Chip probe: controls auto-hide, so the first miss is the
    # expected wake-up path, not a WARN (v0.9.98 printed 4 such
    # WARNs, each followed by a successful tap).
    if TAP_QUIET=1 python3 .github/tap_text.py "$1" exact 1; then
      if [ -n "$3" ]; then
        # Current tier's menu item carries a ✓ prefix.
        python3 .github/tap_text.py "$2" exact 2 && return 0
        python3 .github/tap_text.py "✓ $2" exact 1 && return 0
      else
        python3 .github/tap_text.py "$2" "" 2 && return 0
      fi
    fi
    wake_controls
  done
  return 1
}

# Open a player menu by its chip label and wait for the App's
# menuOpen log (count-based, so a stale marker from a previous
# open cannot pass). $1=chip label $2=marker regex.
open_menu_only() {
  local before after
  before=$(adb logcat -d 2>/dev/null | grep -c "$2" || true)
  for _ in 1 2 3; do
    if TAP_QUIET=1 python3 .github/tap_text.py "$1" exact 1; then
      sleep 1
      after=$(adb logcat -d 2>/dev/null | grep -c "$2" || true)
      [ "$after" -gt "$before" ] && return 0
    fi
    wake_controls
  done
  return 1
}
# Pick a line that is NOT the current one and verify selectLine.
# v0.9.98 douyin: automatic failover had already moved to line 2
# (lineMenuOpen current=1) before the script tapped the checked
# current item three times; selectLine correctly no-ops on the
# current line, so selectLine index=1 never fired and the whole
# keep-line check was skipped. Read current= from the menu log,
# tap the other line, verify that index. Sets PICKED_LINE.
pick_other_line() {
  PICKED_LINE=-1
  for TRY in 1 2 3; do
    open_menu_only "线路" "lineMenuOpen" || return 1
    local last cur lines target
    last=$(adb logcat -d 2>/dev/null | grep "lineMenuOpen" | tail -1)
    cur=$(echo "$last" | grep -oE "current=[0-9]+" | grep -oE "[0-9]+$")
    lines=$(echo "$last" | grep -oE "lines=[0-9]+" | grep -oE "[0-9]+$")
    echo "line menu current=$cur lines=$lines"
    [ -n "$lines" ] && [ "$lines" -ge 2 ] || return 1
    if [ "$cur" = 0 ]; then target=1; else target=0; fi
    # Menu item is "线路N · FLV/HLS"; the chip shows the current
    # label, so the target label cannot match the chip.
    TAP_QUIET=1 python3 .github/tap_text.py "线路$((target + 1)) ·" "" 1 \
      || python3 .github/tap_text.py "线路$((target + 1))" "" 1 || continue
    for i in $(seq 1 8); do
      if adb logcat -d 2>/dev/null | grep -q "selectLine index=$target"; then
        PICKED_LINE=$target; return 0
      fi
      sleep 1
    done
    echo "line pick retry $TRY (selectLine index=$target unseen)"
  done
  return 1
}

# --- Line selector: menu, manual switch, quality keeps line ---
echo "=== line selector manual switch (bilibili) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 22
adb shell screencap -p /sdcard/line-before.png
adb pull /sdcard/line-before.png evidence/line-before.png
if pick_other_line; then
  adb shell screencap -p /sdcard/line-menu.png
  adb pull /sdcard/line-menu.png evidence/line-menu.png
  sleep 16
  adb shell screencap -p /sdcard/line-after.png
  adb pull /sdcard/line-after.png evidence/line-after.png
else
  echo "WARN line selector chip/menu not opened (single-line room?)"
fi
adb logcat -d > evidence/line-switch-log.txt
grep -E "lineState|selectLine|manualLineSwitch|lineChanged|lineMenuOpen|qualityMenuOpen|firstFrame|isPlaying" evidence/line-switch-log.txt | tail -15 || true
# manualLineSwitch logs only on the Media3 same-engine branch;
# the mpv/forced branch logs selectLine instead. Either proves
# the manual switch happened.
if [ "${PICKED_LINE:--1}" -ge 0 ] && grep -Eq "manualLineSwitch index=$PICKED_LINE|selectLine index=$PICKED_LINE" evidence/line-switch-log.txt; then
  echo "LINE_SWITCH_OK"
  # A fresh first frame must render after the manual switch.
  FRAMES=$(grep -c "firstFrame rendered" evidence/line-switch-log.txt || true)
  echo "firstFrame count=$FRAMES"
  [ "$FRAMES" -ge 2 ] && echo "LINE_SWITCH_FRAME_OK" || echo "WARN no frame after line switch"
else
  echo "WARN manual line switch not seen"
fi

echo "=== quality switch keeps line (douyin) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true
# Wait for the first frame (video size known, player box at its
# final height) before opening menus: v0.9.97 opened the line menu
# on the default 16:9 box, the portrait size landed mid-dump, the
# box grew ~1300px, and the menu-item tap at the stale coordinates
# only dismissed the menu -- selectLine never fired, keepLine=0
# was correct App behaviour, and the check WARNed on a tap that
# never switched anything.
for i in $(seq 1 40); do
  adb logcat -d 2>/dev/null | grep -q "firstFrame rendered" && break
  sleep 1
done
# Pick a non-current line first (dynamic, see pick_other_line):
# tapping the already-current line is a correct App no-op and
# proves nothing about keep-line.
LINE2_OK=0
if pick_other_line; then
  LINE2_OK=1
  KEEP_LINE=$PICKED_LINE
  adb shell screencap -p /sdcard/douyin-line-menu.png
  adb pull /sdcard/douyin-line-menu.png evidence/douyin-line-menu.png
  # Pick a quality tier that is NOT the current one either:
  # re-picking the current tier is likewise a no-op and would
  # never log qualitySwitch. selectedLabel comes from the App's
  # qualityMenuOpen marker.
  if open_menu_only "清晰度" "qualityMenuOpen"; then
    SEL_LABEL=$(adb logcat -d 2>/dev/null | grep "qualityMenuOpen" | tail -1 \
      | grep -oE "selectedLabel=[^ ]+" | cut -d= -f2)
    echo "quality menu selectedLabel=$SEL_LABEL keepLine=$KEEP_LINE"
    PICKED_Q=""
    for Q in 超清 高清 原画 标清 流畅; do
      if [ "$Q" != "$SEL_LABEL" ]; then PICKED_Q=$Q; break; fi
    done
    if [ -n "$PICKED_Q" ]; then
      python3 .github/tap_text.py "$PICKED_Q" exact 2 \
        || echo "WARN quality item $PICKED_Q not tapped"
    fi
  else
    echo "WARN quality menu not opened"
  fi
  adb shell screencap -p /sdcard/douyin-line2.png
  adb pull /sdcard/douyin-line2.png evidence/douyin-line2.png
  sleep 16
  adb shell screencap -p /sdcard/douyin-quality-keep-line.png
  adb pull /sdcard/douyin-quality-keep-line.png evidence/douyin-quality-keep-line.png
else
  echo "WARN douyin line switch not verified (selectLine unseen)"
fi
adb logcat -d > evidence/quality-keep-line-log.txt
grep -E "summaryPlay|selectLine|manualLineSwitch|qualitySwitch|lineChanged|lineMenuOpen|qualityMenuOpen|firstFrame" evidence/quality-keep-line-log.txt | tail -15 || true
if [ "$LINE2_OK" = 1 ] && grep -Eq "qualitySwitch .* keepLine=$KEEP_LINE( |$)" evidence/quality-keep-line-log.txt; then
  echo "QUALITY_KEEP_LINE_OK"
else
  echo "WARN quality keep-line not seen"
fi
ls -la evidence/

# --- Background return: screen off 35s, back on, picture must resync ---
echo "=== background return resync ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 20
adb shell input keyevent 26
sleep 35
adb shell input keyevent 26
sleep 2
adb shell input keyevent 82
sleep 15
adb shell screencap -p /sdcard/background-return.png
adb pull /sdcard/background-return.png evidence/background-return.png
adb logcat -d > evidence/background-return-log.txt
grep -E "background return|firstFrame|isPlaying" evidence/background-return-log.txt | tail -8 || true
grep -q "background return resync" evidence/background-return-log.txt \
  && echo "BACKGROUND_RESYNC_OK" || echo "WARN background resync not seen"
ls -la evidence/

# --- PiP: HOME while playing must enter picture-in-picture ---
echo "=== picture in picture ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 20
adb shell input keyevent 3
sleep 5
adb shell screencap -p /sdcard/pip.png
adb pull /sdcard/pip.png evidence/pip.png
adb logcat -d > evidence/pip-log.txt
grep -E "pip mode|isPlaying" evidence/pip-log.txt | tail -5 || true
grep -q "pip mode=true" evidence/pip-log.txt && echo "PIP_OK" || echo "WARN pip not entered"
adb shell am start -n com.muse.purelive/.MainActivity
sleep 3
ls -la evidence/

# --- Keyword search: search back a currently-live room by anchor/title ---
echo "=== keyword search self-test ==="
for SITE in bilibili huya douyin kuaishou douyu; do
  case $SITE in
    bilibili) NAME="哔哩哔哩";; huya) NAME="虎牙";; douyin) NAME="抖音";;
    kuaishou) NAME="快手";; douyu) NAME="斗鱼";;
  esac
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "$NAME" --ez auto_search_test true
  # Kuaishou search scans all 50 category boards (home/list is a
  # random sample and author search answers empty anonymously);
  # nickname + title searches need longer overseas.
  if [ "$SITE" = "kuaishou" ]; then sleep 150; else sleep 30; fi
  adb logcat -d > evidence/${SITE}-search-log.txt
  grep "searchTest" evidence/${SITE}-search-log.txt || echo "WARN $SITE searchTest not seen"
  grep "searchNative" evidence/${SITE}-search-log.txt || echo "WARN $SITE searchNative not seen"
  if grep -q "searchTest site=$NAME mode=nickname hits=[1-9]" evidence/${SITE}-search-log.txt; then
    echo "SEARCH_OK $SITE nickname"
  else
    echo "WARN $SITE nickname search no hit"
  fi
  if grep -q "searchTest site=$NAME mode=title hits=[1-9]" evidence/${SITE}-search-log.txt; then
    echo "SEARCH_OK $SITE title"
  else
    echo "WARN $SITE title search no hit"
  fi
done
echo "=== search dialog defaults to current site tab ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "快手" --ez open_search true
sleep 8
adb shell screencap -p /sdcard/search-dialog-kuaishou.png
adb pull /sdcard/search-dialog-kuaishou.png evidence/search-dialog-kuaishou.png
adb logcat -d > evidence/search-dialog-kuaishou-log.txt
grep "searchDialog" evidence/search-dialog-kuaishou-log.txt | tail -3 || true
grep -q "searchDialog site=快手" evidence/search-dialog-kuaishou-log.txt \
  && echo "SEARCH_DIALOG_SITE_OK" || echo "WARN search dialog site not kuaishou"
ls -la evidence/

echo "=== danmaku connection evidence ==="
grep -h "danmaku_connected\|danmaku reconnect" evidence/*-room-log.txt evidence/*-room*-log.txt 2>/dev/null | sort | uniq -c || echo "WARN no danmaku_connected seen"
grep -h "danmaku_received\|danmaku_displayed" evidence/huya-room-log.txt evidence/huya-long-log.txt 2>/dev/null | tail -5 || true
if grep -q "danmaku_received site=huya count=" evidence/huya-room-log.txt evidence/huya-long-log.txt 2>/dev/null; then
  echo "HUYA_DANMAKU_RECEIVED_OK"
else
  echo "WARN huya danmaku not received"
fi
# Per-site received/displayed evidence across every room log:
# reports used to claim douyu/kuaishou had no received log while
# danmaku_displayed site=斗鱼 / danmaku_received site=kuaishou sat
# in room logs nobody grepped. Print the proof or the gap.
for SITE in bilibili douyu huya douyin kuaishou; do
  case $SITE in
    bilibili) CN="哔哩哔哩";; douyu) CN="斗鱼";; huya) CN="虎牙";;
    douyin) CN="抖音";; kuaishou) CN="快手";;
  esac
  if grep -hq "danmaku_received site=$SITE count=" evidence/${SITE}-room-log.txt evidence/${SITE}-room*-log.txt 2>/dev/null \
     || grep -hq "danmaku_displayed site=$CN count=" evidence/${SITE}-room-log.txt evidence/${SITE}-room*-log.txt 2>/dev/null; then
    echo "DANMAKU_EVIDENCE_OK $SITE"
    grep -h "danmaku_received site=$SITE count=\|danmaku_displayed site=$CN count=" \
      evidence/${SITE}-room-log.txt evidence/${SITE}-room*-log.txt 2>/dev/null | head -2 || true
  else
    echo "WARN danmaku received/displayed not seen $SITE"
  fi
done
# Kuaishou v0.9.98: connected on all 5 rooms, poll feeds=0 on the
# one logged poll, no received anywhere. Per-room dwell (30s)
# barely covers the 10-empty-poll host rotation (~30s), so the
# second host was never really tried. Print the poll evidence,
# and if still unseen, dwell in the hottest room up to 75s
# watching for danmaku_received before judging.
grep -h "kuaishou danmaku poll" evidence/kuaishou-room-log.txt evidence/kuaishou-room*-log.txt 2>/dev/null | tail -5 || true
if ! grep -hq "danmaku_received site=kuaishou count=" evidence/kuaishou-room-log.txt evidence/kuaishou-room*-log.txt 2>/dev/null; then
  echo "=== kuaishou danmaku extended dwell ==="
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "快手" --ez auto_first_room true
  KS_OK=0
  for i in $(seq 1 75); do
    if adb logcat -d 2>/dev/null | grep -q "danmaku_received site=kuaishou count="; then
      KS_OK=1; break
    fi
    sleep 1
  done
  adb logcat -d > evidence/kuaishou-danmaku-dwell-log.txt
  grep -E "kuaishou danmaku poll|danmaku_received site=kuaishou|danmaku_connected site=kuaishou" evidence/kuaishou-danmaku-dwell-log.txt | tail -8 || true
  if [ "$KS_OK" = 1 ]; then
    echo "DANMAKU_EVIDENCE_OK kuaishou (extended dwell)"
  else
    echo "WARN kuaishou danmaku still not received after 75s dwell (see poll lines)"
  fi
fi
ls -la evidence/

echo "=== settings page + danmaku settings dialog ==="
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3
sleep 6
adb shell screencap -p /sdcard/settings.png
adb pull /sdcard/settings.png evidence/settings.png
echo "=== settings hierarchy: entry list -> resolution subpage -> back ==="
python3 .github/tap_text.py "清晰度设置" || echo "WARN resolution entry not tappable"
sleep 3
adb shell screencap -p /sdcard/settings-resolution.png
adb pull /sdcard/settings-resolution.png evidence/settings-resolution.png
adb shell input keyevent 4
sleep 2
adb shell screencap -p /sdcard/settings-back-list.png
adb pull /sdcard/settings-back-list.png evidence/settings-back-list.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml evidence/settings-back-ui.xml >/dev/null 2>&1 || true
if grep -q "清晰度设置" evidence/settings-back-ui.xml 2>/dev/null; then echo "SETTINGS_HIERARCHY_BACK_OK"; else echo "WARN settings back did not return to entry list"; fi
adb shell am force-stop com.muse.purelive
adb logcat -c
# Huya room for the danmaku-follow check: bilibili first room had
# no danmaku in the v0.9.85 smoke, so following was never proven.
adb shell am start -n com.muse.purelive/.MainActivity --es site "虎牙" --ez auto_first_room true
sleep 20
adb shell screencap -p /sdcard/playing-start.png
adb pull /sdcard/playing-start.png evidence/playing-start.png
sleep 6
adb shell screencap -p /sdcard/playing-interval.png
adb pull /sdcard/playing-interval.png evidence/playing-interval.png
echo "=== portrait danmaku list auto-follow (interval screenshots) ==="
sleep 8
adb shell screencap -p /sdcard/danmaku-follow-1.png
adb pull /sdcard/danmaku-follow-1.png evidence/danmaku-follow-1.png
sleep 8
adb shell screencap -p /sdcard/danmaku-follow-2.png
adb pull /sdcard/danmaku-follow-2.png evidence/danmaku-follow-2.png
echo "=== portrait danmaku manual scroll up is not yanked back ==="
adb shell input swipe 540 1500 540 2050 300
sleep 2
adb shell screencap -p /sdcard/danmaku-manual-1.png
adb pull /sdcard/danmaku-manual-1.png evidence/danmaku-manual-1.png
sleep 8
adb shell screencap -p /sdcard/danmaku-manual-2.png
adb pull /sdcard/danmaku-manual-2.png evidence/danmaku-manual-2.png
echo "=== floating danmaku uniform speed (1s interval x3) ==="
adb shell screencap -p /sdcard/floating-1.png; adb pull /sdcard/floating-1.png evidence/floating-1.png
sleep 1
adb shell screencap -p /sdcard/floating-2.png; adb pull /sdcard/floating-2.png evidence/floating-2.png
sleep 1
adb shell screencap -p /sdcard/floating-3.png; adb pull /sdcard/floating-3.png evidence/floating-3.png
adb logcat -d > evidence/settings-log.txt
grep -E "danmakuSettings|isPlaying|firstFrame" evidence/settings-log.txt | tail -8 || true
grep "danmaku_follow" evidence/settings-log.txt | tail -5 || true
if grep -q "danmaku_follow snap" evidence/settings-log.txt; then
  echo "DANMAKU_FOLLOW_LOG_OK"
else
  echo "WARN danmaku_follow log not seen (room may have no danmaku)"
fi
if cmp -s evidence/danmaku-follow-1.png evidence/danmaku-follow-2.png; then
  echo "WARN danmaku follow screenshots identical over 8s"
else
  echo "DANMAKU_FOLLOW_SCREEN_UPDATING_OK"
fi
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --ez show_danmaku_settings true
sleep 6
adb shell screencap -p /sdcard/danmaku-settings.png
adb pull /sdcard/danmaku-settings.png evidence/danmaku-settings.png
ls -la evidence/

echo "=== favorites only / history separate page (top-left menu) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 0
sleep 8
adb shell screencap -p /sdcard/favorites-only.png
adb pull /sdcard/favorites-only.png evidence/favorites-only.png
adb logcat -d > evidence/favorites-only-log.txt
grep "favoritesPage" evidence/favorites-only-log.txt | tail -2 || echo "WARN favoritesPage not seen"
if grep -q "historyPage" evidence/favorites-only-log.txt; then
  echo "FAIL history mixed into favorites tab"; exit 1
fi
echo "FAVORITES_ONLY_OK"
# Open the top-left menu and enter history from it, like a user.
python3 .github/tap_text.py "☰" exact || echo "WARN menu button not tappable"
sleep 2
adb shell screencap -p /sdcard/main-menu.png
adb pull /sdcard/main-menu.png evidence/main-menu.png
python3 .github/tap_text.py "历史记录" exact || echo "WARN history menu item not tappable"
sleep 4
adb shell screencap -p /sdcard/history-page.png
adb pull /sdcard/history-page.png evidence/history-page.png
adb logcat -d > evidence/history-page-log.txt
grep -E "openHistoryPage|historyPage" evidence/history-page-log.txt | tail -3 || echo "WARN historyPage not seen"
grep -q "historyPage history=[1-9]" evidence/history-page-log.txt \
  && echo "HISTORY_PAGE_OK" || echo "WARN history empty or page not opened"
ls -la evidence/

# --- Theme mode (System/Light/Dark) + search history ---
echo "=== theme dark + persistence ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es theme_mode DARK
sleep 6
adb shell screencap -p /sdcard/settings-dark.png
adb pull /sdcard/settings-dark.png evidence/settings-dark.png
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity
sleep 10
adb shell screencap -p /sdcard/list-dark-persisted.png
adb pull /sdcard/list-dark-persisted.png evidence/list-dark-persisted.png
adb logcat -d > evidence/theme-dark-log.txt
grep -E "themeMode|themeState" evidence/theme-dark-log.txt | tail -3 || true
grep -q "themeState mode=DARK" evidence/theme-dark-log.txt \
  && echo "THEME_DARK_PERSIST_OK" || echo "WARN theme dark not persisted"
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es theme_mode LIGHT
sleep 6
adb shell screencap -p /sdcard/settings-light.png
adb pull /sdcard/settings-light.png evidence/settings-light.png
adb logcat -d > evidence/statusbar-light-log.txt
grep -E "statusBarIcons" evidence/statusbar-light-log.txt | tail -3 || true
grep -q "statusBarIcons light=true darkTheme=false fullscreen=false" evidence/statusbar-light-log.txt \
  && echo "STATUSBAR_LIGHT_ICONS_OK" || echo "WARN status bar light-theme icons not dark"
grep -q "statusBarIcons light=false darkTheme=true fullscreen=false" evidence/theme-dark-log.txt \
  && echo "STATUSBAR_DARK_ICONS_OK" || echo "WARN status bar dark-theme icons not light"
echo "=== search history record / reopen / re-search / delete / clear ==="
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --es record_site "哔哩哔哩" --es record_keyword "历史词甲"
sleep 5
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es record_site "虎牙" --es record_keyword "历史词乙" --ez open_search true
sleep 6
adb shell screencap -p /sdcard/search-history.png
adb pull /sdcard/search-history.png evidence/search-history.png
adb logcat -d > evidence/search-history-log.txt
grep -E "searchHistory|searchDialog" evidence/search-history-log.txt | tail -4 || true
grep -q "searchDialog history=2" evidence/search-history-log.txt \
  && echo "SEARCH_HISTORY_OK" || echo "WARN search history size != 2"
python3 .github/tap_text.py "历史词乙" exact || echo "WARN history entry not tappable"
sleep 25
adb shell screencap -p /sdcard/search-history-research.png
adb pull /sdcard/search-history-research.png evidence/search-history-research.png
adb logcat -d > evidence/search-history-research-log.txt
grep -E "keywordSearch" evidence/search-history-research-log.txt | tail -2 || true
grep -q "keywordSearch site=虎牙" evidence/search-history-research-log.txt \
  && echo "SEARCH_HISTORY_RESEARCH_OK" || echo "WARN history re-search not seen"
python3 .github/tap_text.py "关闭" exact || true
sleep 2
python3 .github/tap_text.py "🔍 搜索" || python3 .github/tap_text.py "搜索" || true
sleep 3
python3 .github/tap_text.py "✕" exact || echo "WARN history delete not found"
sleep 2
adb shell screencap -p /sdcard/search-history-deleted.png
adb pull /sdcard/search-history-deleted.png evidence/search-history-deleted.png
python3 .github/tap_text.py "清空" exact || echo "WARN history clear not found"
sleep 2
adb shell screencap -p /sdcard/search-history-cleared.png
adb pull /sdcard/search-history-cleared.png evidence/search-history-cleared.png
ls -la evidence/

# --- Danmaku shield keywords (pure_live shieldList) ---
echo "=== danmaku shield add / persist / filter / delete / clear ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es shield_add "屏蔽词甲"
sleep 6
adb shell screencap -p /sdcard/settings-shield.png
adb pull /sdcard/settings-shield.png evidence/settings-shield.png
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es shield_add "屏蔽词乙"
sleep 5
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3
sleep 6
adb shell screencap -p /sdcard/settings-shield-persisted.png
adb pull /sdcard/settings-shield-persisted.png evidence/settings-shield-persisted.png
adb logcat -d > evidence/shield-persist-log.txt
grep -E "shieldState|shieldWords" evidence/shield-persist-log.txt | tail -3 || true
grep -q "shieldState size=2" evidence/shield-persist-log.txt \
  && echo "SHIELD_PERSIST_OK" || echo "WARN shield words not persisted (size != 2)"
# Probe messages go through submitDanmaku, the real danmaku entry point:
# the blocked one must log shieldFiltered, the clean one must pass.
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es shield_probe "这条含屏蔽词甲不要显示" --es shield_probe_pass "这条是正常弹幕"
sleep 6
adb logcat -d > evidence/shield-filter-log.txt
grep -E "shieldFiltered|shieldProbePass|shieldState" evidence/shield-filter-log.txt | tail -4 || true
grep -q "shieldFiltered count=1 keyword=屏蔽词甲" evidence/shield-filter-log.txt \
  && echo "SHIELD_FILTER_OK" || echo "WARN shield filter log not seen"
# Real-room attempt: shield a very common danmaku token and play a
# bilibili room; a hit depends on live chat content, so WARN only.
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --es shield_add "666"
sleep 4
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 30
adb shell screencap -p /sdcard/shield-room.png
adb pull /sdcard/shield-room.png evidence/shield-room.png
adb logcat -d > evidence/shield-room-log.txt
grep -E "shieldFiltered|shieldState" evidence/shield-room-log.txt | tail -3 || true
grep -q "shieldFiltered" evidence/shield-room-log.txt \
  && echo "SHIELD_REAL_ROOM_OK" || echo "WARN no shielded danmaku in real room this run"
# Delete single (first row) then clear all, via the settings UI.
# Settings are layered (entry list first): the shield rows and
# 清空屏蔽词 live inside the 弹幕屏蔽词 section, so enter it
# before tapping ✕ -- tapping from the entry list found nothing.
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3
sleep 6
python3 .github/tap_text.py "弹幕屏蔽词" exact || echo "WARN shield section entry not found"
sleep 3
python3 .github/tap_text.py "✕" exact || echo "WARN shield delete not found"
sleep 2
adb shell screencap -p /sdcard/settings-shield-deleted.png
adb pull /sdcard/settings-shield-deleted.png evidence/settings-shield-deleted.png
python3 .github/tap_text.py "清空屏蔽词" exact || echo "WARN shield clear not found"
sleep 2
adb shell screencap -p /sdcard/settings-shield-cleared.png
adb pull /sdcard/settings-shield-cleared.png evidence/settings-shield-cleared.png
adb logcat -d > evidence/shield-delete-clear-log.txt
grep -E "shieldWords" evidence/shield-delete-clear-log.txt | tail -3 || true
grep -q "shieldWords size=0" evidence/shield-delete-clear-log.txt \
  && echo "SHIELD_CLEAR_OK" || echo "WARN shield clear not seen"
ls -la evidence/

# --- Rotation: no auto fullscreen / no portrait-landscape switch;
# --- fullscreen only flips 180 degrees within the same family ---
echo "=== rotation flip-only (non-fullscreen stays portrait, no auto fullscreen) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 22
adb shell screencap -p /sdcard/rotation-nonfullscreen-before.png
adb pull /sdcard/rotation-nonfullscreen-before.png evidence/rotation-nonfullscreen-before.png
adb shell settings put system accelerometer_rotation 1
adb emu sensor set acceleration 9.81:0:0 || echo "WARN emu sensor set failed"
sleep 4
adb shell screencap -p /sdcard/rotation-nonfullscreen-tilted.png
adb pull /sdcard/rotation-nonfullscreen-tilted.png evidence/rotation-nonfullscreen-tilted.png
adb shell dumpsys window displays > evidence/rotation-nonfullscreen-display.txt
adb logcat -d > evidence/rotation-nonfullscreen-log.txt
grep -E "orientation fullscreen|configChanged|autoRotate" evidence/rotation-nonfullscreen-log.txt | tail -8 || true
grep -q "orientation fullscreen=false .*mode=PORTRAIT_LOCKED" evidence/rotation-nonfullscreen-log.txt \
  && echo "ROTATION_NO_AUTO_FULLSCREEN_OK" || echo "WARN non-fullscreen orientation lock not seen"
if grep -q "autoRotate" evidence/rotation-nonfullscreen-log.txt; then
  echo "WARN autoRotate listener still active"
else
  echo "ROTATION_LISTENER_REMOVED_OK"
fi
adb emu sensor set acceleration 0:9.81:0 || true
sleep 3

echo "=== rotation flip-only (landscape fullscreen 180 flip) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "虎牙" --ez auto_first_room true --ez auto_fullscreen true
sleep 30
# Direction regression (user real-device 2026-12-18: volume keys
# up showed the picture upside down; mapping was inverted).
# OrientationEventListener degrees: 270 = right side (volume keys)
# at the top, 90 = left side at the top. Accelerometer x=+9.81 is
# right-side-up, x=-9.81 is left-side-up. Assert BOTH directions
# by log + display rotation, not just that both rotations occur:
# volume up -> flip=LANDSCAPE requested=0 ROTATION_90;
# volume down -> flip=REVERSE_LANDSCAPE requested=8 ROTATION_270.
adb shell settings put system accelerometer_rotation 1
adb emu sensor set acceleration 9.81:0:0 || echo "WARN emu sensor set failed"
sleep 5
adb shell screencap -p /sdcard/rotation-landscape-volume-up.png
adb pull /sdcard/rotation-landscape-volume-up.png evidence/rotation-landscape-volume-up.png
adb shell dumpsys window displays > evidence/rotation-landscape-volume-up-display.txt
adb emu sensor set acceleration -9.81:0:0 || echo "WARN emu sensor set failed"
sleep 5
adb shell screencap -p /sdcard/rotation-landscape-volume-down.png
adb pull /sdcard/rotation-landscape-volume-down.png evidence/rotation-landscape-volume-down.png
adb shell dumpsys window displays > evidence/rotation-landscape-volume-down-display.txt
adb logcat -d > evidence/rotation-landscape-log.txt
grep -E "orientation fullscreen|configChanged|flip180|firstFrame|isPlaying" evidence/rotation-landscape-log.txt | tail -12 || true
grep -q "orientation fullscreen=true .*mode=SENSOR_LANDSCAPE" evidence/rotation-landscape-log.txt \
  && echo "ROTATION_SENSOR_LANDSCAPE_OK" || echo "WARN sensorLandscape mode not seen"
if grep -Eq "flip180 portraitVideo=false degrees=(2[2-9][0-9]|3[01][0-9]) flip=LANDSCAPE requested=0" evidence/rotation-landscape-log.txt \
   && grep -q "mCurrentRotation=ROTATION_90" evidence/rotation-landscape-volume-up-display.txt; then
  echo "ROTATION_VOLUME_UP_UPRIGHT_OK"
else
  echo "WARN volume-up direction not proven (want degrees~270 flip=LANDSCAPE ROTATION_90)"
fi
if grep -Eq "flip180 portraitVideo=false degrees=([4-9][0-9]|1[0-2][0-9]) flip=REVERSE_LANDSCAPE requested=8" evidence/rotation-landscape-log.txt \
   && grep -q "mCurrentRotation=ROTATION_270" evidence/rotation-landscape-volume-down-display.txt; then
  echo "ROTATION_VOLUME_DOWN_UPRIGHT_OK"
else
  echo "WARN volume-down direction not proven (want degrees~90 flip=REVERSE_LANDSCAPE ROTATION_270)"
fi
if grep -q "mCurrentRotation=ROTATION_90" evidence/rotation-landscape-volume-up-display.txt \
   && grep -q "mCurrentRotation=ROTATION_270" evidence/rotation-landscape-volume-down-display.txt; then
  echo "ROTATION_180_LANDSCAPE_OK"
else
  echo "WARN landscape 180 flip display rotations 90+270 not both seen"
fi
adb emu sensor set acceleration 0:9.81:0 || true
sleep 3

echo "=== portrait fit letterbox (douyin non-fullscreen, whole picture) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true
sleep 25
adb shell screencap -p /sdcard/portrait-fit.png
adb pull /sdcard/portrait-fit.png evidence/portrait-fit.png
adb logcat -d > evidence/portrait-fit-log.txt
grep -E "aspectFit|firstFrame|isPlaying" evidence/portrait-fit-log.txt | tail -8 || true
grep -q "aspectFit mode=FIT letterbox" evidence/portrait-fit-log.txt \
  && echo "PORTRAIT_FIT_OK" || echo "WARN aspectFit log not seen"

# Geometry acquisition (v0.10.0): the server-declared size must frame
# the box before the decoder size lands -- a portrait douyin room
# opening 16:9 then jumping tall was the field report. Evidence:
# geometryHint with a portrait size, geometry source=hint before
# source=decoder, and the fitted surface spanning the full box width.
grep -E "geometryHint|geometry source=|aspectFitSurface" evidence/portrait-fit-log.txt | head -12 || true
if grep -Eq "geometryHint .*hint=[0-9]+x[0-9]+" evidence/portrait-fit-log.txt; then
  echo "GEOMETRY_HINT_OK douyin"
else
  echo "WARN douyin geometryHint not seen"
fi
python3 - <<'PYEOF' || echo "WARN portrait geometry measure failed"
import re
lines=open("evidence/portrait-fit-log.txt",errors="ignore").read().splitlines()
hint_at=next((i for i,l in enumerate(lines) if "geometry source=hint" in l),None)
dec_at=next((i for i,l in enumerate(lines) if "geometry source=decoder" in l),None)
print("GEOMETRY_ORDER hint_at=%s decoder_at=%s"%(hint_at,dec_at))
if hint_at is not None and (dec_at is None or hint_at<dec_at):
    print("GEOMETRY_HINT_BEFORE_DECODER_OK")
# Last non-fullscreen fitted surface: portrait ratio must span box width.
fits=[l for l in lines if "aspectFitSurface" in l and "fullscreen=false" in l]
if fits:
    m=re.search(r"box=([0-9.]+)\.dpx([0-9.]+)\.dp fitted=([0-9.]+)\.dpx([0-9.]+)\.dp ratio=([0-9.]+)",fits[-1])
    if m:
        bw,bh,fw,fh,ratio=map(float,m.groups())
        print("GEOMETRY_MEASURE box=%.1fx%.1f fitted=%.1fx%.1f ratio=%.4f"%(bw,bh,fw,fh,ratio))
        if ratio<1 and abs(fw-bw)<1.0 and abs(fw/fh-ratio)<0.01:
            print("PORTRAIT_FULLWIDTH_OK")
        elif ratio>=1:
            print("WARN portrait-fit room was landscape this run ratio=%.4f"%ratio)
PYEOF

echo "=== mpv portrait surface size follows box (narrow pillar regression) ==="
# User 2026-12-28: portrait rooms on every site rendered as a
# ~31% wide pillar. Root cause: mpv VO kept the attach-time
# 16:9 surface size after the box grew portrait-tall, stretching
# the stale buffer vertically. The fix forwards surfaceChanged
# as android-surface-size; evidence is a surfaceSize log at the
# full portrait measured size, not only the 16:9 placeholder.
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true --es player_kernel mpv
sleep 30
adb shell screencap -p /sdcard/mpv-portrait-fit.png
adb pull /sdcard/mpv-portrait-fit.png evidence/mpv-portrait-fit.png
adb logcat -d > evidence/mpv-portrait-fit-log.txt
grep -E "geometry source=|aspectFitSurface|aspectFitMeasured|mpv surfaceSize|mpvVideoSize" evidence/mpv-portrait-fit-log.txt | tail -12 || true
python3 - <<'PYEOF' || echo "WARN mpv portrait measure failed"
import re
lines=open("evidence/mpv-portrait-fit-log.txt",errors="ignore").read().splitlines()
fits=[l for l in lines if "aspectFitSurface" in l and "fullscreen=false" in l]
sizes=[l for l in lines if "mpv surfaceSize" in l]
meas=[l for l in lines if "aspectFitMeasured" in l and "fullscreen=false" in l]
print("MPV_PORTRAIT fits=%d surfaceSizes=%d measured=%d"%(len(fits),len(sizes),len(meas)))
if fits and sizes and meas:
    fm=re.search(r"ratio=([0-9.]+)",fits[-1])
    sm=re.search(r"mpv surfaceSize ([0-9]+)x([0-9]+)",sizes[-1])
    mm=re.search(r"measured=([0-9]+)x([0-9]+)px",meas[-1])
    if fm and sm and mm:
        ratio=float(fm.group(1)); sw,sh=int(sm.group(1)),int(sm.group(2))
        mw,mh=int(mm.group(1)),int(mm.group(2))
        print("MPV_PORTRAIT_MEASURE ratio=%.4f surface=%dx%d measured=%dx%d"%(ratio,sw,sh,mw,mh))
        if ratio<1 and sw>=mw-2 and sh>=mh-2:
            print("MPV_PORTRAIT_SURFACE_OK")
        elif ratio>=1:
            print("WARN mpv portrait room was landscape this run ratio=%.4f"%ratio)
        else:
            print("WARN mpv surface size stale vs measured")
PYEOF
adb shell am force-stop com.muse.purelive
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es player_kernel auto
sleep 8

echo "=== bilibili portrait room geometry hint (official media_info) ==="
# Room 22490788 verified 2026-12-28: get_info is_portrait=true,
# getRoomPlayInfo codec media_info avc 720x1280 / hevc 1080x1920.
# The hint must frame the portrait box before the decoder size.
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --es auto_room_id 22490788
sleep 30
adb shell screencap -p /sdcard/bilibili-portrait-fit.png
adb pull /sdcard/bilibili-portrait-fit.png evidence/bilibili-portrait-fit.png
adb logcat -d > evidence/bilibili-portrait-fit-log.txt
grep -E "geometryHint|geometry source=|aspectFitSurface|aspectFitMeasured|mpv surfaceSize|videoSize" evidence/bilibili-portrait-fit-log.txt | tail -12 || true
if grep -Eq "geometryHint .*hint=[0-9]+x[0-9]+" evidence/bilibili-portrait-fit-log.txt; then
  echo "BILIBILI_GEOMETRY_HINT_OK"
else
  echo "WARN bilibili geometryHint not seen (room may be offline)"
fi

echo "=== kuaishou geometry hint (landscape flag frames first play) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "快手" --ez auto_first_room true
sleep 25
adb shell screencap -p /sdcard/kuaishou-geometry.png
adb pull /sdcard/kuaishou-geometry.png evidence/kuaishou-geometry.png
adb logcat -d > evidence/kuaishou-geometry-log.txt
grep -E "geometryHint|geometry source=|aspectFitSurface|firstFrame" evidence/kuaishou-geometry-log.txt | head -12 || true
if grep -Eq "geometryHint .*hint=(9x16|16x9|[0-9]{3,}x[0-9]{3,})" evidence/kuaishou-geometry-log.txt; then
  echo "GEOMETRY_HINT_OK kuaishou"
else
  echo "WARN kuaishou geometryHint not seen"
fi

echo "=== fullscreen fit compare (douyin portrait fullscreen, whole picture) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true --ez auto_fullscreen true
sleep 25
adb shell screencap -p /sdcard/fullscreen-fit-portrait.png
adb pull /sdcard/fullscreen-fit-portrait.png evidence/fullscreen-fit-portrait.png
adb logcat -d > evidence/fullscreen-fit-portrait-log.txt
grep -E "aspectFitSurface|videoSize|firstFrame" evidence/fullscreen-fit-portrait-log.txt | tail -8 || true
grep -q "aspectFitSurface .*fullscreen=true" evidence/fullscreen-fit-portrait-log.txt \
  && echo "FULLSCREEN_FIT_PORTRAIT_OK" || echo "WARN fullscreen fit surface not seen"
adb emu sensor set acceleration 0:9.81:0 || true
sleep 3

echo "=== fullscreen fit compare (huya landscape fullscreen, whole picture) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "虎牙" --ez auto_first_room true --ez auto_fullscreen true
sleep 30
adb shell screencap -p /sdcard/fullscreen-fit-landscape.png
adb pull /sdcard/fullscreen-fit-landscape.png evidence/fullscreen-fit-landscape.png
adb logcat -d > evidence/fullscreen-fit-landscape-log.txt
grep -E "aspectFitSurface|videoSize|firstFrame" evidence/fullscreen-fit-landscape-log.txt | tail -8 || true
grep -q "aspectFitSurface .*fullscreen=true" evidence/fullscreen-fit-landscape-log.txt \
  && echo "FULLSCREEN_FIT_LANDSCAPE_OK" || echo "WARN landscape fullscreen fit not seen"
adb emu sensor set acceleration 0:9.81:0 || true
sleep 3

echo "=== douyin landscape fullscreen fit (hunt landscape room) ==="
for IDX in 1 2 3 4; do
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true --ei auto_room_index $IDX --ez auto_fullscreen true
  sleep 22
  adb logcat -d > evidence/fullscreen-fit-douyin-land$IDX-log.txt
  if grep -q "orientation fullscreen=true portraitVideo=false mode=SENSOR_LANDSCAPE" evidence/fullscreen-fit-douyin-land$IDX-log.txt; then
    adb shell screencap -p /sdcard/fullscreen-fit-douyin-landscape.png
    adb pull /sdcard/fullscreen-fit-douyin-landscape.png evidence/fullscreen-fit-douyin-landscape.png
    grep -E "aspectFitSurface|videoSize" evidence/fullscreen-fit-douyin-land$IDX-log.txt | tail -4 || true
    echo "DOUYIN_LANDSCAPE_FULLSCREEN_FIT_OK idx=$IDX"
    break
  else
    echo "WARN douyin idx=$IDX not landscape this run"
  fi
done
adb emu sensor set acceleration 0:9.81:0 || true
sleep 3

echo "=== rotation flip-only (portrait fullscreen 180 flip, douyin) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true --ez auto_fullscreen true
sleep 25
adb shell screencap -p /sdcard/rotation-portrait-a.png
adb pull /sdcard/rotation-portrait-a.png evidence/rotation-portrait-a.png
adb shell dumpsys window displays > evidence/rotation-portrait-a-display.txt
adb shell settings put system accelerometer_rotation 1
adb emu sensor set acceleration 0:-9.81:0 || echo "WARN emu sensor set failed"
sleep 5
adb shell screencap -p /sdcard/rotation-portrait-b.png
adb pull /sdcard/rotation-portrait-b.png evidence/rotation-portrait-b.png
adb shell dumpsys window displays > evidence/rotation-portrait-b-display.txt
adb logcat -d > evidence/rotation-portrait-log.txt
grep -E "orientation fullscreen|configChanged|flip180|firstFrame|isPlaying" evidence/rotation-portrait-log.txt | tail -12 || true
if grep -q "orientation fullscreen=true portraitVideo=true mode=SENSOR_PORTRAIT" evidence/rotation-portrait-log.txt; then
  echo "ROTATION_SENSOR_PORTRAIT_OK"
  if grep -q "mCurrentRotation=ROTATION_0" evidence/rotation-portrait-a-display.txt \
     && grep -q "mCurrentRotation=ROTATION_180" evidence/rotation-portrait-b-display.txt; then
    echo "ROTATION_180_PORTRAIT_OK"
  else
    echo "WARN portrait 180 flip display rotations 0+180 not both seen"
  fi
else
  echo "WARN douyin first room was not portraitVideo this run; portrait flip not proven"
fi
# Restore emulator gravity to upright portrait for later steps.
adb emu sensor set acceleration 0:9.81:0 || true
sleep 3
ls -la evidence/

# --- Player kernel setting: auto / media3 / mpv each open a real
# live room; log must prove kernel= and the actual engine, and two
# screenshots seconds apart must show the picture. Runs last and
# restores auto, because player_kernel persists like the settings UI.
echo "=== player kernel settings page ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es player_kernel mpv
sleep 8
adb shell screencap -p /sdcard/kernel-settings.png
adb pull /sdcard/kernel-settings.png evidence/kernel-settings.png
adb logcat -d > evidence/kernel-settings-log.txt
grep -E "kernelState|kernel=" evidence/kernel-settings-log.txt | tail -4 || true
grep -q "kernelState kernel=mpv" evidence/kernel-settings-log.txt \
  && echo "KERNEL_SETTINGS_OK" || echo "WARN kernel settings state not mpv"
for K in mpv media3 auto; do
  echo "=== player kernel $K playback (bilibili first room) ==="
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true --es player_kernel $K
  sleep 25
  adb shell screencap -p /sdcard/kernel-$K-a.png
  adb pull /sdcard/kernel-$K-a.png evidence/kernel-$K-a.png
  sleep 6
  adb shell screencap -p /sdcard/kernel-$K-b.png
  adb pull /sdcard/kernel-$K-b.png evidence/kernel-$K-b.png
  adb logcat -d > evidence/kernel-$K-log.txt
  grep -E "kernel=|kernelState|firstFrame|mpv loadfile|mpvVideoSize|isPlaying" evidence/kernel-$K-log.txt | tail -12 || true
  if [ "$K" = "mpv" ]; then
    if grep -q "kernel=mpv actualEngine=mpv" evidence/kernel-$K-log.txt \
       && grep -q "mpv loadfile" evidence/kernel-$K-log.txt; then
      echo "KERNEL_MPV_OK"
    else
      echo "WARN kernel mpv actualEngine/loadfile not seen"
    fi
    grep -q "mpvVideoSize" evidence/kernel-$K-log.txt \
      && echo "KERNEL_MPV_VIDEO_SIZE_OK" || echo "WARN mpv video size not seen"
    # libmpv https lines died on TLS verification when the CA
    # bundle was not built (black screen, 2026-12-17): the bundle
    # log must appear and no certificate error may remain.
    grep -E "mpv caBundle|mpvTlsVerifyOff" evidence/kernel-$K-log.txt | tail -2 || true
    if grep -q "certificate is not correctly signed" evidence/kernel-$K-log.txt; then
      echo "WARN mpv TLS certificate verification still failing"
    else
      echo "KERNEL_MPV_TLS_OK"
    fi
    if cmp -s evidence/kernel-$K-a.png evidence/kernel-$K-b.png; then
      echo "WARN kernel mpv screenshots identical (picture not updating)"
    else
      echo "KERNEL_MPV_PICTURE_UPDATING_OK"
    fi
    # Media3 must never have started a line in mpv mode.
    if grep -q "firstFrame rendered" evidence/kernel-$K-log.txt; then
      echo "WARN kernel mpv but Media3 firstFrame seen"
    else
      echo "KERNEL_MPV_NO_MEDIA3_OK"
    fi
  else
    if grep -q "kernel=$K actualEngine=media3" evidence/kernel-$K-log.txt \
       && grep -q "firstFrame rendered" evidence/kernel-$K-log.txt; then
      echo "KERNEL_${K}_OK" | tr 'a-z' 'A-Z'
    else
      echo "WARN kernel $K actualEngine=media3/firstFrame not seen"
    fi
    if [ "$K" = "media3" ] && grep -q "actualEngine=mpv" evidence/kernel-$K-log.txt; then
      echo "WARN kernel media3 but mpv engine seen"
    fi
  fi
done
# Restore the default so later runs / installs start from auto.
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es player_kernel auto
sleep 6
adb logcat -d > evidence/kernel-restore-auto-log.txt
grep -E "kernelState|kernel=" evidence/kernel-restore-auto-log.txt | tail -4 || true
grep -q "kernelState kernel=auto" evidence/kernel-restore-auto-log.txt \
  && echo "KERNEL_RESTORE_AUTO_OK" || echo "WARN kernel restore auto not seen"
ls -la evidence/

# --- Double-tap fullscreen toggle (user 2026-12-17): double-tap the
# picture enters fullscreen, double-tap again exits back to portrait;
# it must never pause/play (pause stays on the icon-bar button).
echo "=== double-tap fullscreen toggle (bilibili first room) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "哔哩哔哩" --ez auto_first_room true
sleep 25
adb shell screencap -p /sdcard/doubletap-before.png
adb pull /sdcard/doubletap-before.png evidence/doubletap-before.png
# Centre of the player box depends on the stream shape: a
# portrait stream's box is ~1920px tall, a landscape one ~607px.
# Read portraitVideo from the orientation log instead of assuming
# 16:9 (v0.9.97's first bilibili room was 540x960 portrait).
if adb logcat -d 2>/dev/null | grep -q "portraitVideo=true"; then
  DT_ENTER_X=540; DT_ENTER_Y=1000; DT_EXIT_X=540; DT_EXIT_Y=1200
else
  DT_ENTER_X=540; DT_ENTER_Y=450; DT_EXIT_X=1200; DT_EXIT_Y=540
fi
# Two sequential `input tap` processes start ~300ms+ apart on a
# slow emulator, past the double-tap timeout: the gesture landed
# as two single taps (controls toggle) and never entered
# fullscreen (v0.9.97: no doubleTapFullscreen at all, GOT IT never
# appeared -- it was a consequence, not the cause). Launch the
# second tap 120ms after the first so both downs fall inside the
# double-tap window regardless of process startup cost.
double_tap() {
  adb shell "input tap $1 $2 & sleep 0.12; input tap $1 $2; wait"
}
DT_ENTERED=0
for TRY in 1 2 3; do
  double_tap $DT_ENTER_X $DT_ENTER_Y
  sleep 4
  if adb logcat -d 2>/dev/null | grep -q "doubleTapFullscreen from=false to=true"; then
    DT_ENTERED=1; break
  fi
  echo "double-tap enter retry $TRY"
done
sleep 2
adb shell screencap -p /sdcard/doubletap-fullscreen.png
adb pull /sdcard/doubletap-fullscreen.png evidence/doubletap-fullscreen.png
adb shell dumpsys window displays > evidence/doubletap-fullscreen-display.txt
if [ "$DT_ENTERED" = 1 ]; then
  # Immersive hint is pre-confirmed at smoke start; dismiss once
  # just in case an image ignores the setting. One try only: the
  # old default 3 tries burned seconds of dump+sleep per run.
  python3 .github/tap_text.py "GOT IT" exact 1 || true
  sleep 2
  adb shell screencap -p /sdcard/doubletap-fullscreen-dismissed.png
  adb pull /sdcard/doubletap-fullscreen-dismissed.png evidence/doubletap-fullscreen-dismissed.png
  for TRY in 1 2 3; do
    double_tap $DT_EXIT_X $DT_EXIT_Y
    sleep 4
    if adb logcat -d 2>/dev/null | grep -q "doubleTapFullscreen from=true to=false"; then
      break
    fi
    echo "double-tap exit retry $TRY"
  done
else
  echo "WARN double-tap enter never fired; skipping GOT IT/exit taps"
fi
sleep 2
adb shell screencap -p /sdcard/doubletap-exited.png
adb pull /sdcard/doubletap-exited.png evidence/doubletap-exited.png
adb shell dumpsys window displays > evidence/doubletap-exited-display.txt
adb logcat -d > evidence/doubletap-log.txt
grep -E "doubleTapFullscreen|singleTap|orientation fullscreen|isPlaying|firstFrame" evidence/doubletap-log.txt | tail -15 || true
if grep -q "doubleTapFullscreen from=false to=true" evidence/doubletap-log.txt \
   && grep -q "doubleTapFullscreen from=true to=false" evidence/doubletap-log.txt; then
  echo "DOUBLE_TAP_FULLSCREEN_OK"
else
  echo "WARN double-tap fullscreen toggle not both seen"
fi
grep -q "orientation fullscreen=true" evidence/doubletap-log.txt \
  && echo "DOUBLE_TAP_ENTERED_FULLSCREEN_OK" || echo "WARN fullscreen orientation not seen"
# Playback must not have been paused by the double taps -- only
# judged when the toggle actually happened; v0.9.97 reported
# NO_PAUSE_OK with no double-tap at all (empty pass).
if grep -q "doubleTapFullscreen from=false to=true" evidence/doubletap-log.txt; then
  tail -n +1 evidence/doubletap-log.txt | grep "isPlaying=" | tail -1 | grep -q "isPlaying=true" \
    && echo "DOUBLE_TAP_NO_PAUSE_OK" || echo "WARN playback paused after double-tap"
fi
ls -la evidence/

# --- Preferred resolution (original preferResolution): wifi pref
# 流畅 must land on the lowest douyin rung, 超清 must exact-match,
# and both prefs restore to 原画 afterwards (they persist).
echo "=== prefer resolution settings page ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es prefer_resolution "流畅" --es prefer_resolution_cellular "超清"
sleep 8
adb shell screencap -p /sdcard/prefer-settings.png
adb pull /sdcard/prefer-settings.png evidence/prefer-settings.png
adb logcat -d > evidence/prefer-settings-log.txt
grep -E "preferState|preferResolution" evidence/prefer-settings-log.txt | tail -4 || true
grep -q "preferState wifi=流畅 cellular=超清" evidence/prefer-settings-log.txt \
  && echo "PREFER_SETTINGS_OK" || echo "WARN prefer settings state not seen"
echo "=== prefer resolution 流畅 opens douyin lowest rung ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true
sleep 25
adb shell screencap -p /sdcard/prefer-smooth-room.png
adb pull /sdcard/prefer-smooth-room.png evidence/prefer-smooth-room.png
adb logcat -d > evidence/prefer-smooth-log.txt
grep -E "preferQuality|summaryPlay|firstFrame|isPlaying" evidence/prefer-smooth-log.txt | tail -8 || true
if grep -E "preferQuality network=wifi prefer=流畅 picked=" evidence/prefer-smooth-log.txt | grep -qv "picked=原画"; then
  echo "PREFER_SMOOTH_OK"
else
  echo "WARN prefer 流畅 did not pick a lower rung (ladder may be single-rung)"
fi
echo "=== prefer resolution 超清 exact match ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true --es prefer_resolution "超清"
sleep 25
adb shell screencap -p /sdcard/prefer-superhd-room.png
adb pull /sdcard/prefer-superhd-room.png evidence/prefer-superhd-room.png
adb logcat -d > evidence/prefer-superhd-log.txt
grep -E "preferQuality|summaryPlay|firstFrame|isPlaying" evidence/prefer-superhd-log.txt | tail -8 || true
grep -q "preferQuality network=wifi prefer=超清 picked=超清" evidence/prefer-superhd-log.txt \
  && echo "PREFER_SUPERHD_OK" || echo "WARN prefer 超清 exact pick not seen"
# Restore defaults so later runs / installs start from 原画.
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es prefer_resolution "原画" --es prefer_resolution_cellular "原画"
sleep 6
adb logcat -d > evidence/prefer-restore-log.txt
grep -E "preferState" evidence/prefer-restore-log.txt | tail -2 || true
grep -q "preferState wifi=原画 cellular=原画" evidence/prefer-restore-log.txt \
  && echo "PREFER_RESTORE_OK" || echo "WARN prefer restore 原画 not seen"
ls -la evidence/

# --- Picture ratio modes (original videoFit): each mode in a
# landscape fullscreen room, screenshot + aspectFitSurface fitted
# measurement; portrait inline cover; settings page; restore
# 默认比例 afterwards (the mode persists).
echo "=== video fit modes landscape fullscreen ==="
for MODE in CONTAIN COVER FILL FIT_HEIGHT FIT_WIDTH SCALE_DOWN; do
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  adb shell am start -n com.muse.purelive/.MainActivity --es site "虎牙" --ez auto_first_room true --ez auto_fullscreen true --es video_fit "$MODE"
  sleep 22
  adb shell screencap -p /sdcard/videofit-${MODE}.png
  adb pull /sdcard/videofit-${MODE}.png evidence/videofit-${MODE}.png
  adb logcat -d > evidence/videofit-${MODE}-log.txt
  grep -E "videoFit mode=|aspectFitSurface mode=${MODE}|aspectFitMeasured mode=${MODE}" evidence/videofit-${MODE}-log.txt | tail -4 || true
  if grep -q "aspectFitSurface mode=${MODE} .*fullscreen=true" evidence/videofit-${MODE}-log.txt \
     && grep -q "aspectFitMeasured mode=${MODE} .*fullscreen=true" evidence/videofit-${MODE}-log.txt; then
    echo "VIDEO_FIT_OK $MODE"
  else
    echo "WARN video fit $MODE fullscreen surface not seen"
  fi
done
echo "=== video fit portrait inline cover + default restore ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "抖音" --ez auto_first_room true --es video_fit COVER
sleep 25
adb shell screencap -p /sdcard/videofit-portrait-cover.png
adb pull /sdcard/videofit-portrait-cover.png evidence/videofit-portrait-cover.png
adb logcat -d > evidence/videofit-portrait-cover-log.txt
grep -E "geometry source=|aspectFitSurface mode=COVER" evidence/videofit-portrait-cover-log.txt | tail -4 || true
grep -q "aspectFitSurface mode=COVER .*fullscreen=false" evidence/videofit-portrait-cover-log.txt \
  && echo "VIDEO_FIT_PORTRAIT_COVER_OK" || echo "WARN portrait cover surface not seen"
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --ei tab 3 --es video_fit CONTAIN
sleep 8
adb shell screencap -p /sdcard/videofit-settings.png
adb pull /sdcard/videofit-settings.png evidence/videofit-settings.png
adb logcat -d > evidence/videofit-settings-log.txt
grep -E "videoFitState" evidence/videofit-settings-log.txt | tail -2 || true
grep -q "videoFitState mode=CONTAIN" evidence/videofit-settings-log.txt \
  && echo "VIDEO_FIT_RESTORE_OK" || echo "WARN video fit restore CONTAIN not seen"
ls -la evidence/

# --- Douyu startup timing (5 rooms) + 10-minute long play ---
# v0.10.6: betard and signed resolve run in parallel, tier/CDN
# probes run in parallel under a 6s budget, entry tier caps at
# the ~4M rung when a mid tier exists. douyuFetch log carries
# the fetch ms; firstFrame proves picture.
echo "=== douyu startup timing 5 rooms ==="
for RID in 6979222 100 5720533 138243 475252; do
  adb shell am force-stop com.muse.purelive
  adb logcat -c
  START=$(date +%s)
  adb shell am start -n com.muse.purelive/.MainActivity --es site "斗鱼" --es auto_room_id "$RID"
  for i in $(seq 1 30); do
    if adb logcat -d 2>/dev/null | grep -q "firstFrame rendered"; then break; fi
    sleep 1
  done
  END=$(date +%s)
  adb shell screencap -p /sdcard/douyu-$RID.png
  adb pull /sdcard/douyu-$RID.png evidence/douyu-$RID.png
  adb logcat -d > evidence/douyu-$RID-log.txt
  echo "DOUYU_STARTUP room=$RID wall_s=$((END-START))"
  grep -E "douyuFetch|douyuDefaultCap|preferQuality|firstFrame rendered|isPlaying=" evidence/douyu-$RID-log.txt | tail -5 || true
done
echo "=== douyu long playback (600s) ==="
adb shell am force-stop com.muse.purelive
adb logcat -c
adb shell am start -n com.muse.purelive/.MainActivity --es site "斗鱼" --es auto_room_id "100"
sleep 25
adb shell screencap -p /sdcard/douyu-long-start.png
adb pull /sdcard/douyu-long-start.png evidence/douyu-long-start.png
for i in 1 2 3 4 5; do
  sleep 120
  adb shell screencap -p /sdcard/douyu-long-$i.png
  adb pull /sdcard/douyu-long-$i.png evidence/douyu-long-$i.png
  echo "douyu long checkpoint $i/5 at $((i*120))s"
done
adb shell screencap -p /sdcard/douyu-long-end.png
adb pull /sdcard/douyu-long-end.png evidence/douyu-long-end.png
adb logcat -d > evidence/douyu-long-log.txt
grep -E "douyuFetch|douyuDefaultCap|firstFrame|isPlaying=|playerError|failover|stall watchdog|rebufferStart|autoDowngrade" evidence/douyu-long-log.txt | tail -30 || true
echo "DOUYU_LONG_STATS rebufferStart=$(grep -c rebufferStart evidence/douyu-long-log.txt || true) stallFired=$(grep -c 'stall watchdog fired' evidence/douyu-long-log.txt || true) failover=$(grep -c 'failover to line' evidence/douyu-long-log.txt || true) autoDowngrade=$(grep -c autoDowngrade evidence/douyu-long-log.txt || true) firstFrame=$(grep -c 'firstFrame rendered' evidence/douyu-long-log.txt || true)"
if cmp -s evidence/douyu-long-start.png evidence/douyu-long-end.png; then
  echo "WARN douyu long picture static start vs end"
else
  echo "DOUYU_LONG_PICTURE_UPDATING_OK"
fi
tail -n +1 evidence/douyu-long-log.txt | grep "isPlaying=" | tail -1 | grep -q "isPlaying=true" \
  && echo "DOUYU_LONG_OK" || echo "WARN douyu long playback not playing at end"
ls -la evidence/
