package dev.loukios.link2windowsremote;

import java.lang.reflect.Member;

import io.github.libxposed.api.XposedInterface;

class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
    }

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
    }

    static final class MethodHookParam {
        public Member method;
        public Object thisObject;
        public Object[] args;

        private Object result;
        private Throwable throwable;
        private boolean returnEarly;

        public Object getResult() {
            return result;
        }

        public void setResult(Object result) {
            this.result = result;
            throwable = null;
            returnEarly = true;
        }

        public Throwable getThrowable() {
            return throwable;
        }

        public boolean hasThrowable() {
            return throwable != null;
        }

        public void setThrowable(Throwable throwable) {
            this.throwable = throwable;
            result = null;
            returnEarly = true;
        }

        boolean shouldReturnEarly() {
            return returnEarly;
        }

        void setOriginalResult(Object result) {
            this.result = result;
            throwable = null;
            returnEarly = false;
        }

        void setOriginalThrowable(Throwable throwable) {
            this.throwable = throwable;
            result = null;
            returnEarly = false;
        }

        void clearEarlyReturn() {
            result = null;
            throwable = null;
            returnEarly = false;
        }

        void restore(Object result, Throwable throwable) {
            this.result = result;
            this.throwable = throwable;
        }
    }

    static final class Unhook {
        private final Member hookedMethod;
        private final XposedInterface.HookHandle handle;

        Unhook(Member hookedMethod, XposedInterface.HookHandle handle) {
            this.hookedMethod = hookedMethod;
            this.handle = handle;
        }

        public Member getHookedMethod() {
            return hookedMethod;
        }

        public void unhook() {
            handle.unhook();
        }
    }
}
