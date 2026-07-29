package dev.loukios.link2windowsremote;

abstract class XC_MethodReplacement extends XC_MethodHook {
    @Override
    protected final void beforeHookedMethod(MethodHookParam param) {
        try {
            param.setResult(replaceHookedMethod(param));
        } catch (Throwable throwable) {
            param.setThrowable(throwable);
        }
    }

    protected abstract Object replaceHookedMethod(MethodHookParam param)
            throws Throwable;

    static XC_MethodReplacement returnConstant(final Object value) {
        return new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                return value;
            }
        };
    }
}
