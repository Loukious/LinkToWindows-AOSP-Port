package dev.loukios.link2windowsremote;

import android.util.Log;

import java.lang.reflect.Executable;
import java.lang.reflect.Member;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

final class XposedBridge {
    private static final String TAG = "L2WRemoteControl";
    private static volatile XposedModule module;

    private XposedBridge() {
    }

    static void initialize(XposedModule activeModule) {
        module = activeModule;
    }

    static XC_MethodHook.Unhook hookMethod(
            Member member,
            final XC_MethodHook callback) {
        if (!(member instanceof Executable)) {
            throw new IllegalArgumentException(
                    "Only methods and constructors can be hooked: " + member);
        }
        final Executable executable = (Executable) member;
        executable.setAccessible(true);

        XposedModule activeModule = module;
        if (activeModule == null) {
            throw new IllegalStateException("libxposed module is not initialized");
        }

        XposedInterface.HookHandle handle = activeModule
                .hook(executable)
                .intercept(new XposedInterface.Hooker() {
                    @Override
                    public Object intercept(XposedInterface.Chain chain)
                            throws Throwable {
                        XC_MethodHook.MethodHookParam param =
                                new XC_MethodHook.MethodHookParam();
                        param.method = executable;
                        param.thisObject = chain.getThisObject();
                        param.args = chain.getArgs().toArray(new Object[0]);

                        try {
                            callback.beforeHookedMethod(param);
                        } catch (Throwable throwable) {
                            log("before callback failed for "
                                    + executable + ": " + throwable);
                            param.clearEarlyReturn();
                        }

                        if (!param.shouldReturnEarly()) {
                            try {
                                param.setOriginalResult(
                                        chain.proceed(param.args));
                            } catch (Throwable throwable) {
                                param.setOriginalThrowable(throwable);
                            }
                        }

                        Object resultBeforeAfter = param.getResult();
                        Throwable throwableBeforeAfter = param.getThrowable();
                        try {
                            callback.afterHookedMethod(param);
                        } catch (Throwable throwable) {
                            log("after callback failed for "
                                    + executable + ": " + throwable);
                            param.restore(
                                    resultBeforeAfter,
                                    throwableBeforeAfter);
                        }

                        if (param.hasThrowable()) {
                            throw param.getThrowable();
                        }
                        return param.getResult();
                    }
                });
        return new XC_MethodHook.Unhook(member, handle);
    }

    static void log(String message) {
        XposedModule activeModule = module;
        if (activeModule != null) {
            activeModule.log(Log.INFO, TAG, message);
        } else {
            Log.i(TAG, message);
        }
    }
}
