package io.github.libxposed.api;

import android.app.AppComponentFactory;
import android.content.pm.ApplicationInfo;

public interface XposedModuleInterface {
    default void onModuleLoaded(ModuleLoadedParam param) {
    }

    default void onPackageReady(PackageReadyParam param) {
    }

    default void onSystemServerStarting(SystemServerStartingParam param) {
    }

    interface ModuleLoadedParam {
        boolean isSystemServer();
        String getProcessName();
    }

    interface PackageLoadedParam {
        String getPackageName();
        ApplicationInfo getApplicationInfo();
        boolean isFirstPackage();
        ClassLoader getDefaultClassLoader();
    }

    interface PackageReadyParam extends PackageLoadedParam {
        ClassLoader getClassLoader();
        AppComponentFactory getAppComponentFactory();
    }

    interface SystemServerStartingParam {
        ClassLoader getClassLoader();
    }
}
