# Link to Windows AOSP Port

An experimental compatibility stack for Microsoft Link to Windows screen
mirroring, per-app streaming, remote input, and keyboard support on Android
15/16 AOSP-derived ROMs.

The initial release is verified on a POCO F7 running crDroid 16.0 with
NikGapps. It does not require Samsung MDX or Samsung framework packages.

## What is included

| Component | Purpose |
| --- | --- |
| Xposed module | Adapts Link to Windows, Device Integration Service, the cross-device broker, and selected `system_server` checks |
| KernelSU module | Mounts the stock package set and Android permission/sysconfig policy |
| Virtual keyboard bridge | Converts Link to Windows key packets into an Android `uinput` keyboard |
| Launcher proxy | Restores a launcher entry when the stock activity is hidden |
| Permission owner | Defines the missing privileged cross-device permission on AOSP |

The ready-to-flash release ZIP contains the exact Microsoft and Google package
set from the verified configuration. Those binaries are not committed to Git
and are not covered by this project's MIT license. See
[Third-party notices](THIRD_PARTY_NOTICES.md).

## Known-working stack

| Component | Version |
| --- | --- |
| Device | POCO F7 (`25053PC47G`) |
| ROM | crDroid 16.0, Android 16/API 36 |
| Security patch | 2026-07-01 |
| GApps | NikGapps |
| Link to Windows | `1.26071.95.0-beta` (`com.microsoft.appmanager`) |
| Device Integration Service | `2.24064.7.45.0` |
| Cross Device Service Broker | `15` |
| Google Cross-Device Services | `1.0.1131.0` (`com.google.ambient.streaming`) |
| Xposed runtime | Vector-SR `v1.0 (3098)`, libxposed API 101 |
| Windows Phone Link | `1.26061.128.0` |

See [Compatibility](docs/compatibility.md) before using different package or
ROM versions.

## Requirements

- An arm64 device running Android 15 or 16
- KernelSU/KernelSU Next with system-module mounting; meta-overlayfs is tested
- A libxposed API 101-compatible runtime capable of hooking `system_server`;
  Vector-SR is tested
- Working Google Play services
- Windows 11 with Microsoft Phone Link
- A recovery path or KernelSU safe mode in case the ROM rejects a mounted
  privileged package

## Build

The build scripts require Windows PowerShell, JDK 17 or newer, Android API 36,
Android build tools, and NDK r27 or newer.

```powershell
.\build.ps1
```

Set `ANDROID_SDK_ROOT`, or pass a nonstandard SDK location:

```powershell
.\build.ps1 -SdkRoot D:\Android\Sdk
```

The command builds the Xposed APK, both helper APKs, and the arm64 keyboard
bridge under `out/`. A local debug keystore is generated under that ignored
directory unless `-KeystorePath` is supplied.

## Install the release

Download these two assets from the latest GitHub release:

- `LinkToWindows-AOSP-Port-v0.2.0.zip`
- `LinkToWindowsRemoteControlEnabler.apk`

Then:

1. Flash `LinkToWindows-AOSP-Port-v0.2.0.zip` through KernelSU.
2. Install `LinkToWindowsRemoteControlEnabler.apk` as a normal app.
3. Enable the Xposed module for `system`, `android`,
   `com.microsoft.appmanager`, `com.microsoft.deviceintegrationservice`, and
   `com.microsoftsdk.crossdeviceservicebroker`.
4. Reboot. The mounted privileged packages and `system_server` hooks are only
   established during boot.
5. Open Link to Windows from its launcher icon or the KernelSU module action,
   pair it with Phone Link, and grant the Android screen-sharing prompt.

The bundled ZIP is validated only against the versions in the known-working
stack above. Keep an ADB/recovery path when trying another ROM or device.

## Mirror quality

Open the installed Xposed app to configure new mirror sessions:

- frame rate from 5 to 240 FPS
- negotiated resolution scale from 50% to 100%
- adaptive bitrate, an adaptive upper limit, or a fixed bitrate
- bitrate values up to the hardware AVC encoder's advertised maximum

Adaptive mode leaves Microsoft's quality control unchanged. Adaptive limit
only caps that controller; it does not raise a low bitrate. Fixed mode replaces
the initial and runtime AVC bitrate value. Stop and start the stream after
changing a setting. Excessive fixed values can still stutter or fail when the
encoder, network, or Phone Link decoder cannot sustain them.

AVC/H.264 remains the negotiated video format. The current protocol path does
not expose a safe encoder or codec switch.

## Build a module with other payloads

Arrange your legally obtained stock payloads as described in
[PAYLOADS.md](ksu/PAYLOADS.md), then run:

```powershell
.\scripts\prepare-module.ps1 -PayloadRoot .\payloads
```

The builder validates all four Android package names before creating
`out/LinkToWindows-AOSP-Port-v0.2.0.zip`.

Keep the same APK signing key for future Xposed and launcher-proxy updates.
Changing the key requires uninstalling the previously installed copy first.

## Important

This project grants privileged permissions, mounts system apps, creates a
virtual input device, and hooks Android framework services. A mismatched
package set can crash Package Manager or prevent boot. Keep an ADB/recovery
path and do not flash a ZIP assembled from mixed package versions.

This project is not affiliated with or endorsed by Microsoft, Google, Xiaomi,
POCO, crDroid, NikGapps, KernelSU, or the Xposed project.

## Documentation

- [Architecture](docs/architecture.md)
- [Compatibility and updates](docs/compatibility.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Stock payload layout](ksu/PAYLOADS.md)

## License

Project-authored source is available under the [MIT License](LICENSE).
Bundled third-party applications and trademarks remain the property of their
respective owners and are not licensed under MIT.
