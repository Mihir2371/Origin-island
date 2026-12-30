#!/usr/bin/env sh
# One-time non-root ADB privilege setup, lmkd immunity hardening, verification, and auto-close.
# Usage: sh scripts/grant_adb.sh
set -eu

PKG="com.mn.island"
A11Y_SVC="${PKG}/.IslandAccessibilityService"
NOTIF_SVC="${PKG}/.IslandNotifListener"

close_adb() {
  echo ""
  echo "==> Closing Wireless Debugging / ADB and killing local daemon..."
  adb shell settings put global adb_wifi_enabled 0 >/dev/null 2>&1 || true
  adb shell settings put global adb_enabled 0 >/dev/null 2>&1 || true
  adb disconnect >/dev/null 2>&1 || true
  adb kill-server >/dev/null 2>&1 || true
  echo "==> ADB closed and daemon stopped."
}

trap close_adb EXIT

echo "==> Checking connected ADB device..."
adb get-state >/dev/null

echo "==> 1/6 Granting one-time runtime/system permissions (persist across reboots)..."
adb shell pm grant "${PKG}" android.permission.WRITE_SECURE_SETTINGS || echo "    [WARN] WRITE_SECURE_SETTINGS blocked by OEM"
adb shell pm grant "${PKG}" android.permission.DUMP || echo "    [WARN] DUMP blocked by OEM"

echo "==> 2/6 Allowing NotificationListenerService..."
adb shell cmd notification allow_listener "${NOTIF_SVC}" || true

echo "==> 3/6 Safely merging AccessibilityService without clobbering existing services..."
CURRENT_A11Y="$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')"
case "${CURRENT_A11Y}" in
  ""|"null")
    NEW_A11Y="${A11Y_SVC}"
    ;;
  *"${A11Y_SVC}"*|*"${PKG}/com.mn.island.IslandAccessibilityService"*)
    NEW_A11Y="${CURRENT_A11Y}"
    ;;
  *)
    NEW_A11Y="${CURRENT_A11Y}:${A11Y_SVC}"
    ;;
esac
adb shell settings put secure enabled_accessibility_services "${NEW_A11Y}"
adb shell settings put secure accessibility_enabled 1

echo "==> 4/6 Applying maximum non-root lmkd immunity & Doze whitelist..."
adb shell dumpsys deviceidle whitelist +"${PKG}" || true
adb shell cmd appops set "${PKG}" RUN_IN_BACKGROUND allow || true
adb shell cmd appops set "${PKG}" RUN_ANY_IN_BACKGROUND allow || true
adb shell am set-standby-bucket "${PKG}" active || true

echo "==> 5/6 Starting Island to anchor foreground + bound services..."
adb shell am start -n "${PKG}/.MainActivity" >/dev/null 2>&1 || true
sleep 2

echo "==> 6/6 Verification checklist (before closing ADB)..."
echo "--- Total PSS Memory Check (budget: < 40 MB) ---"
adb shell dumpsys meminfo "${PKG}" | grep -E "TOTAL PSS:|TOTAL:" | head -n 4 || true

echo "--- ActivityManager OOM Tier (non-root target: FOREGROUND/PERCEPTIBLE) ---"
adb shell dumpsys activity oom | grep -E "${PKG}|oom" | head -n 10 || true

echo "--- Active Services ---"
adb shell dumpsys activity services "${PKG}" | grep -E "ServiceRecord|isForeground|foregroundServiceType" | head -n 10 || true

echo "--- Recent lmkd Events ---"
adb logcat -b events -d -s lmkd | tail -n 10 || true

echo ""
echo "Note: True /proc/<pid>/oom_score_adj (-1000/-800) and ro.lmk.* overrides require root."
echo "Non-root protection relies on the combined FGS + Accessibility + NotifListener + appops stack."
