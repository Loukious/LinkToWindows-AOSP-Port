package io.github.libxposed.api;

import java.lang.reflect.Executable;

public abstract class XposedModule implements XposedModuleInterface {
    public XposedModule() {
    }

    public int getApiVersion() {
        return 0;
    }

    public XposedInterface.HookBuilder hook(Executable executable) {
        return null;
    }

    public void log(int priority, String tag, String message) {
    }

    public void log(
            int priority,
            String tag,
            String message,
            Throwable throwable) {
    }
}
