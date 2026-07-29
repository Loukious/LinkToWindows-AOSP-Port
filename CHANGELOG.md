# Changelog

## 0.2.0 - 2026-07-29

- Migrated the hook entry point and metadata to libxposed API 101.
- Added an app UI for frame-rate, resolution-scale, and bitrate overrides.
- Added selectable frame rates up to 240 FPS.
- Added adaptive-limit and fixed AVC bitrate modes, bounded by the device's
  advertised hardware encoder capability.
- Applied fixed bitrate changes to initial and runtime codec configuration.
- Delayed virtual-keyboard startup until Device Integration Service storage is
  available.

## 0.1.0 - 2026-07-29

- Added whole-screen mirroring on the verified AOSP stack.
- Added isolated-display streaming for direct app launches.
- Added mouse, navigation, and keyboard input routing.
- Added physical-keyboard layout integration through an arm64 `uinput` bridge.
- Added streamed-task lifecycle handling, including final-task closure.
- Added generic OEM selection and missing cross-device framework compatibility.
- Added launcher and cross-device permission helper packages.
- Added a source-only KernelSU module builder with stock-payload validation.
- Published a populated KernelSU release ZIP using the verified stock package
  set.
- Removed the Samsung MDX runtime requirement.
