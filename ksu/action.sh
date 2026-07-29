#!/system/bin/sh

su 1000 -c 'pm enable --user 0 com.microsoft.appmanager/.StartUpCoreActivity' \
  >/dev/null 2>&1 || \
  pm enable --user 0 com.microsoft.appmanager/.StartUpCoreActivity \
  >/dev/null 2>&1 || true
am force-stop com.microsoft.appmanager
am start -n dev.loukios.linktowindows.launcher/.LauncherActivity \
  >/dev/null 2>&1 || \
  am start -n com.microsoft.appmanager/.StartUpActivity
