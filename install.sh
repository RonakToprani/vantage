#!/usr/bin/env sh
# Installs Vantage on a Fire TV / Android TV over adb and makes it the screensaver.
# Usage: ./install.sh <tv-ip> [path/to/CinemaHome.apk]
# Undo everything with ./uninstall.sh <tv-ip>
set -eu
TV="${1:?usage: ./install.sh <tv-ip> [apk]}"; APK="${2:-android/out/Vantage.apk}"
adb connect "$TV:5555" >/dev/null
A="adb -s $TV:5555"
# remember the current screensaver so uninstall can restore it
PREV=$($A shell settings get secure screensaver_components | tr -d '\r')
[ -n "$PREV" ] && echo "$PREV" > .previous-screensaver && echo "saved previous screensaver: $PREV"
$A install -r "$APK"
# Home-button watcher (accessibility service); the "Fire TV Home" tile still reaches Amazon's screen
# (re)register and bind the service: Android drops it from the list when the package is replaced,
# and only a 0 -> 1 flip of the master switch makes it bind again
$A shell settings put secure accessibility_enabled 0
sleep 2
$A shell settings put secure enabled_accessibility_services com.cinemahome.tv/com.cinemahome.tv.HomeWatch
$A shell settings put secure accessibility_enabled 1
echo "home watcher: $($A shell settings get secure enabled_accessibility_services)"
echo "photos folder on the TV: /sdcard/Android/data/com.cinemahome.tv/files/Pictures  (adb push photo.jpg there)"
echo "config override:          /sdcard/Android/data/com.cinemahome.tv/files/config.json"
$A shell am start -n com.cinemahome.tv/.MainActivity >/dev/null
echo "done. Press Home on the remote."
