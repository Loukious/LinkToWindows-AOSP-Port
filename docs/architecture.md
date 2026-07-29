# Architecture

Stock ROM support for Link to Windows is more than a launcher APK. The working
stack depends on privileged package placement, permission allowlists,
cross-device framework services, Android virtual-display behavior, and
OEM-specific integration code. This project supplies those missing layers
without modifying the proprietary applications.

## Runtime layers

### System module

The KernelSU module mounts four stock packages into their expected product and
system-ext locations:

- `com.microsoft.appmanager`
- `com.microsoft.deviceintegrationservice`
- `com.microsoftsdk.crossdeviceservicebroker`
- `com.google.ambient.streaming`

It also mounts privileged-permission and sysconfig XML files, installs the
launcher proxy after boot, configures required app-ops, and starts the native
keyboard bridge.

### Xposed module

`RemoteControlEnabler` hooks only the Link to Windows processes and the
specific Android framework paths they call. Its active compatibility work
includes:

- selecting Microsoft's generic OEM feature module
- filling missing cross-device framework behavior
- permitting broker MediaProjection and background launches
- permitting the Device Integration Service input path
- exposing task visibility needed for streamed-app lifecycle tracking
- creating and managing isolated virtual displays for direct app streaming
- routing pointer and key events to the correct virtual display
- keeping display and task lifecycle events synchronized with Phone Link
- applying optional FPS, resolution-scale, and AVC bitrate overrides

Reflection-based hooks fail independently and log their status. This reduces
the blast radius when a class is absent, but renamed or behaviorally changed
classes can still break a feature after an app update.

Verbose workflow tracing remains in the source for diagnosis and is disabled
by default through `ENABLE_VERBOSE_TRACING`.

The module uses the modern libxposed API 101 entry point. Its settings app
publishes a read-only settings snapshot to the hooked processes; changes are
consumed when a new mirror codec session starts.

### Virtual keyboard bridge

Android treats injected key events differently from a physical keyboard.
The native helper creates an arm64 `uinput` keyboard and reads fixed-size key
packets written by the Xposed module to the Device Integration Service data
directory. This makes Android's physical-keyboard layout selector available
to Phone Link.

### Helper packages

The launcher proxy forwards its launcher activity to Link to Windows because
some ROM/package combinations hide the Microsoft startup component.

The permission owner declares
`deviceintegration.permission.MANAGE_CROSS_DEVICE`, which exists in the stock
integration environment but is absent from a generic AOSP build.

## Why Xposed is still required

Mounting the APKs and permission XML recreates package-level integration, but
it does not recreate framework behavior compiled into the donor ROM. The
Xposed module supplies the smallest working compatibility layer discovered
during runtime and desktop-client tracing. This is why the solution is
software-stack-specific rather than strictly device-specific.
