package de.robv.android.xposed;

public abstract class XC_MethodReplacement extends XC_MethodHook {
    public static XC_MethodReplacement returnConstant(final Object result) {
        return new XC_MethodReplacement() {};
    }
}
