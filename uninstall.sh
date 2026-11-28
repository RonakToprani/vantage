#!/usr/bin/env sh
# Removes Cinema Home and restores the previous screensaver. Nothing else on the TV is touched.
set -eu
TV="${1:?usage: ./uninstall.sh <tv-ip>}"
adb connect "$TV:5555" >/dev/null
A="adb -s $TV:5555"
PREV=$(cat .previous-screensaver 2>/dev/null || echo "com.amazon.ftv.screensaver/.app.services.ScreensaverService")
$A shell settings put secure enabled_accessibility_services ""
$A shell settings put secure accessibility_enabled 0
$A shell settings put secure screensaver_components "$PREV"
echo "home watcher off; screensaver: $($A shell settings get secure screensaver_components)"
$A uninstall com.cinemahome.tv && echo "app removed"
