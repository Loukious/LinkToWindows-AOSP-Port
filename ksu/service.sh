#!/system/bin/sh

LOG=/data/local/tmp/link-to-windows-aosp-port.log
MODDIR="${0%/*}"

exec >>"$LOG" 2>&1
echo "==== $(date) ===="

until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 5
done

DIS_DATA=/data/user/0/com.microsoft.deviceintegrationservice
KEYBOARD_EVENTS="$DIS_DATA/files/l2w-virtual-keyboard.events"
KEYBOARD_READY="$KEYBOARD_EVENTS.ready"
KEYBOARD_BIN="$MODDIR/bin/l2w-virtual-keyboard"

# Package Manager can create the app data directory after boot-completed on a
# clean module install. Give it time before deciding the keyboard is unavailable.
WAIT_COUNT=0
while [ ! -d "$DIS_DATA" ] && [ "$WAIT_COUNT" -lt 60 ]; do
  sleep 2
  WAIT_COUNT=$((WAIT_COUNT + 1))
done

if [ -x "$KEYBOARD_BIN" ] && [ -d "$DIS_DATA" ]; then
  mkdir -p "$DIS_DATA/files"
  APP_UID="$(stat -c %u "$DIS_DATA")"
  APP_GID="$(stat -c %g "$DIS_DATA")"
  chown "$APP_UID:$APP_GID" "$DIS_DATA/files"

  if [ -e "$KEYBOARD_EVENTS" ] && [ ! -f "$KEYBOARD_EVENTS" ]; then
    rm -f "$KEYBOARD_EVENTS"
  fi
  if [ -e "$KEYBOARD_READY" ] && [ ! -f "$KEYBOARD_READY" ]; then
    rm -f "$KEYBOARD_READY"
  fi
  : >"$KEYBOARD_EVENTS"
  : >"$KEYBOARD_READY"
  chown "$APP_UID:$APP_GID" "$KEYBOARD_EVENTS" "$KEYBOARD_READY"
  chmod 0600 "$KEYBOARD_EVENTS" "$KEYBOARD_READY"
  restorecon "$KEYBOARD_EVENTS" "$KEYBOARD_READY" || true

  "$KEYBOARD_BIN" "$KEYBOARD_EVENTS" &
  echo "Started Link to Windows virtual keyboard pid=$!"
else
  echo "Virtual keyboard not started: binary or DIS data directory missing"
fi

if [ -f "$MODDIR/payload/LinkToWindowsLauncherProxy.apk" ]; then
  pm install -r "$MODDIR/payload/LinkToWindowsLauncherProxy.apk" || true
fi

VECTOR_CLI=/data/adb/modules/zygisk_vector/cli
if [ -x "$VECTOR_CLI" ]; then
  "$VECTOR_CLI" modules enable dev.loukios.link2windowsremote || true
  "$VECTOR_CLI" scope set dev.loukios.link2windowsremote \
    system/0 \
    android/0 \
    com.microsoft.appmanager/0 \
    com.microsoft.deviceintegrationservice/0 \
    com.microsoftsdk.crossdeviceservicebroker/0 || true
fi

device_config put activity_manager default_background_activity_starts_enabled true || true

# Shell/root component enables can be rejected for this protected package on
# recent Android builds. UID 1000 is allowed to restore the launcher component.
su 1000 -c 'pm enable --user 0 com.microsoft.appmanager/.StartUpCoreActivity' || \
  pm enable --user 0 com.microsoft.appmanager/.StartUpCoreActivity || true

for package in \
  com.microsoft.appmanager \
  com.microsoft.deviceintegrationservice \
  com.microsoftsdk.crossdeviceservicebroker \
  com.google.ambient.streaming
do
  cmd package compile -m speed-profile -f "$package" || true
done

appops set com.microsoft.appmanager SYSTEM_ALERT_WINDOW allow || true
appops set com.google.ambient.streaming SYSTEM_ALERT_WINDOW allow || true

# Runtime grants only. Privileged and signature grants are handled during
# Package Manager scanning from the module's permission XML files.
pm grant com.microsoft.appmanager android.permission.POST_NOTIFICATIONS || true
pm grant com.microsoft.appmanager android.permission.BLUETOOTH_CONNECT || true
pm grant com.microsoft.appmanager android.permission.BLUETOOTH_SCAN || true
pm grant com.microsoft.appmanager android.permission.RECORD_AUDIO || true
pm grant com.google.ambient.streaming android.permission.POST_NOTIFICATIONS || true

echo "Package paths:"
pm path com.microsoft.appmanager
pm path com.microsoft.deviceintegrationservice
pm path com.microsoftsdk.crossdeviceservicebroker
pm path com.google.ambient.streaming

echo "Broker media projection grant:"
dumpsys package com.microsoftsdk.crossdeviceservicebroker |
  grep -F "android.permission.MANAGE_MEDIA_PROJECTION" || true
