#!/system/bin/sh

ui_print "- Installing Link to Windows AOSP compatibility stack"
ui_print "- Android 15/16 arm64 only"

API="$(getprop ro.build.version.sdk)"
ABI="$(getprop ro.product.cpu.abi)"

if [ "$API" -lt 35 ]; then
  abort "! Android 15 or newer is required"
fi

case "$ABI" in
  arm64-v8a) ;;
  *) abort "! Unsupported ABI: $ABI" ;;
esac

for file in \
  system/product/priv-app/LinkToWindows/LinkToWindows.apk \
  system/product/priv-app/DeviceIntegrationService/DeviceIntegrationService.apk \
  system/product/priv-app/CrossDeviceServices/base.apk \
  system/product/priv-app/CrossDevicePermissionOwner/CrossDevicePermissionOwner.apk \
  system/system_ext/priv-app/CrossDeviceServiceBroker/CrossDeviceServiceBroker.apk \
  payload/LinkToWindowsLauncherProxy.apk \
  bin/l2w-virtual-keyboard
do
  [ -f "$MODPATH/$file" ] || abort "! Incomplete module: missing $file"
done

chmod 0755 "$MODPATH/service.sh"
chmod 0755 "$MODPATH/action.sh"
chmod 0755 "$MODPATH/uninstall.sh"
chmod 0755 "$MODPATH/bin/l2w-virtual-keyboard"
