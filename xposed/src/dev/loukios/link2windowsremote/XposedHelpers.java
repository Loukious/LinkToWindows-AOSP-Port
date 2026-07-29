package dev.loukios.link2windowsremote;

import java.lang.reflect.Method;

final class XposedHelpers {
    private XposedHelpers() {
    }

    static XC_MethodHook.Unhook findAndHookMethod(
            Class<?> clazz,
            String methodName,
            Object... parameterTypesAndCallback) {
        if (parameterTypesAndCallback.length == 0
                || !(parameterTypesAndCallback[
                        parameterTypesAndCallback.length - 1]
                        instanceof XC_MethodHook)) {
            throw new IllegalArgumentException(
                    "Last argument must be an XC_MethodHook");
        }

        int parameterCount = parameterTypesAndCallback.length - 1;
        Class<?>[] parameterTypes = new Class<?>[parameterCount];
        for (int i = 0; i < parameterCount; i++) {
            Object parameterType = parameterTypesAndCallback[i];
            if (!(parameterType instanceof Class<?>)) {
                throw new IllegalArgumentException(
                        "Parameter " + i + " is not a Class: "
                                + parameterType);
            }
            parameterTypes[i] = (Class<?>) parameterType;
        }

        Method method = findMethod(clazz, methodName, parameterTypes);
        XC_MethodHook callback = (XC_MethodHook)
                parameterTypesAndCallback[parameterCount];
        return XposedBridge.hookMethod(method, callback);
    }

    private static Method findMethod(
            Class<?> clazz,
            String methodName,
            Class<?>[] parameterTypes) {
        Class<?> current = clazz;
        while (current != null) {
            try {
                Method method = current.getDeclaredMethod(
                        methodName,
                        parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodError(clazz.getName() + "." + methodName);
    }
}
