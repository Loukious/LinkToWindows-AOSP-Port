package io.github.libxposed.api;

import java.lang.reflect.Executable;
import java.util.List;

public interface XposedInterface {
    interface Chain {
        Executable getExecutable();
        Object getThisObject();
        List<Object> getArgs();
        Object getArg(int index);
        Object proceed() throws Throwable;
        Object proceed(Object[] args) throws Throwable;
        Object proceedWith(Object thisObject) throws Throwable;
        Object proceedWith(Object thisObject, Object[] args) throws Throwable;
    }

    interface Hooker {
        Object intercept(Chain chain) throws Throwable;
    }

    interface HookBuilder {
        HookBuilder setPriority(int priority);
        HookBuilder setId(String id);
        HookHandle intercept(Hooker hooker);
    }

    interface HookHandle {
        Executable getExecutable();
        void unhook();
        String getId();
        HookHandle replaceHook(Hooker hooker);
    }
}
