package dev.loukios.link2windowsremote;

import android.util.Log;

import io.github.libxposed.api.XposedModule;

public final class MainHook extends XposedModule {
    private static final String TAG = "L2WRemoteControl";
    private static final String BUILD_MARKER =
            "2026-07-29-v0.2.0-api101-quality-ui";

    private String processName;
    private boolean systemServer;
    private boolean systemServerHandled;

    public MainHook() {
    }

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
        systemServer = param.isSystemServer();
        XposedBridge.initialize(this);
        log(Log.INFO, TAG, "Build marker " + BUILD_MARKER
                + "; Xposed API " + getApiVersion()
                + "; process " + processName);
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        if (systemServerHandled) {
            return;
        }
        systemServerHandled = true;
        XposedBridge.initialize(this);
        RemoteControlEnabler.handleLoadPackage(
                "android",
                "system_server",
                param.getClassLoader());
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (systemServer || !param.isFirstPackage()) {
            return;
        }

        XposedBridge.initialize(this);
        RemoteControlEnabler.handleLoadPackage(
                param.getPackageName(),
                processName,
                param.getClassLoader());
    }
}
