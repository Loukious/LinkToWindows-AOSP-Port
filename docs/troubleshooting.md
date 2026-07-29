# Troubleshooting

## Confirm package discovery

After the first reboot, each command must return at least one path:

```powershell
adb shell pm path com.microsoft.appmanager
adb shell pm path com.microsoft.deviceintegrationservice
adb shell pm path com.microsoftsdk.crossdeviceservicebroker
adb shell pm path com.google.ambient.streaming
```

If a package has no path, stop there. Check the KernelSU mount, package-manager
boot logs, and whether every required base/split APK came from one release.

## Confirm the Xposed scopes

The module must load into these scopes:

```text
system
android
com.microsoft.appmanager
com.microsoft.deviceintegrationservice
com.microsoftsdk.crossdeviceservicebroker
```

The `system`/`android` scope requires a reboot after first installation or
after changing framework hooks. Force-stopping Link to Windows is insufficient
for code already loaded by `system_server`.

## Logs

Runtime hooks:

```powershell
adb logcat -s L2WRemoteControl AndroidRuntime
```

KernelSU service:

```powershell
adb shell su -c "cat /data/local/tmp/link-to-windows-aosp-port.log"
```

Capture a fresh log around one failed attempt. Large unfiltered boot logs tend
to hide the relevant permission, virtual-display, or task-lifecycle failure.

## Common symptoms

### No launcher icon

Confirm `dev.loukios.linktowindows.launcher` is installed. Re-run the module
action after boot or install `out/LinkToWindowsLauncherProxy.apk`.

### No Android sharing prompt

Check that the broker and Device Integration Service packages are present and
that the Xposed module loaded in all scopes. A missing broker
`MANAGE_MEDIA_PROJECTION` grant prevents the request from reaching Android.

### Prompt succeeds but Phone Link loads forever

This usually indicates a failed virtual display, message channel, or streamed
task transition. Check `L2WRemoteControl` and `AndroidRuntime` logs from that
single attempt.

### Video works but input does not

Check for the keyboard helper in the KernelSU service log and confirm the ROM
exposes `/dev/uinput`. Pointer input also depends on the scoped
`system_server` permission hooks.

### Direct app closes to a black frame

The app-stream path tracks the final task on its isolated virtual display.
Confirm the current Xposed APK is loaded in both Link to Windows and
`system_server`; older module code did not complete that lifecycle transition.

## Boot failure

Use KernelSU safe mode or recovery to disable
`poco_f7_link_to_windows_port`, then reboot and inspect package-manager or
SELinux logs before retrying. Do not repeatedly flash a module assembled from
unverified payloads.
