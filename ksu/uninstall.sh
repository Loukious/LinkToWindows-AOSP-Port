#!/system/bin/sh

pkill -f l2w-virtual-keyboard >/dev/null 2>&1 || true
pm uninstall dev.loukios.linktowindows.launcher >/dev/null 2>&1 || true
rm -f /data/local/tmp/link-to-windows-aosp-port.log
rm -f /data/local/tmp/l2w-virtual-keyboard.lock
rm -f /data/user/0/com.microsoft.deviceintegrationservice/files/l2w-virtual-keyboard.events
rm -f /data/user/0/com.microsoft.deviceintegrationservice/files/l2w-virtual-keyboard.events.ready
