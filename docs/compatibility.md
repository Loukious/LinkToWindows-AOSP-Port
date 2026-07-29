# Compatibility and updates

## Scope

There are no POCO F7 model checks in the runtime code. Another arm64 Android
15/16 device can work when its ROM exposes compatible MediaProjection,
companion-device, virtual-display, task, and `uinput` behavior.

Compatibility is not guaranteed across:

- Android framework revisions
- Link to Windows or Device Integration Service updates
- Google Cross-Device Services updates
- different Xposed implementations
- ROM SELinux policy and privileged-permission enforcement
- vendor display/input framework changes

The inherited KernelSU module ID remains
`poco_f7_link_to_windows_port` so existing test installations update in place.
The implementation itself is no longer restricted to that model.

## Verified versions

The `v0.2.0` baseline was tested on:

- POCO F7, model `25053PC47G`
- crDroid 16.0, Android 16/API 36, 2026-07-01 security patch
- NikGapps
- Link to Windows `1.26071.95.0-beta`
- Device Integration Service `2.24064.7.45.0`
- Cross Device Service Broker `15`
- Google Cross-Device Services `1.0.1131.0`
- Vector-SR `v1.0 (3098)`, libxposed API 101
- Windows Phone Link `1.26061.128.0`

NikGapps alone is not assumed to provide
`com.google.ambient.streaming`; the verified module mounts the donor copy.

The tested POCO F7 AVC encoder advertises up to 160 Mbps and a 1080p240
performance point. These are codec capabilities, not a guarantee that the
transport and Windows decoder can sustain every combination. Other devices
receive their own advertised bitrate ceiling at runtime.

## Package updates

The hooks use class and method names from the verified package set. Many
lookups are defensive, so unrelated changes may continue to work, but this is
not a stable public API.

For an update:

1. Keep all base and split APKs from each package release together.
2. Rebuild the module with `scripts/prepare-module.ps1`.
3. Verify that package names pass the builder checks.
4. Flash and reboot.
5. Test whole-screen mirroring, direct app launch, pointer buttons, keyboard
   input, keyboard-layout switching, and closing the final streamed task.
6. Inspect logs before publishing a compatibility claim.

Do not silently update only one split APK or copy an APK over a mounted package
with `pm install -r`. Privileged placement and package scan state are part of
the working configuration.

## Porting reports

A useful compatibility report includes the device model, ROM and Android
version, Xposed implementation, the four package versions, Phone Link version,
which workflow failed, and a short log captured during one attempt. Remove
device identifiers, account data, pairing tokens, and unrelated logs before
sharing it.
