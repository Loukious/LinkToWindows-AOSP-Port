package dev.loukios.link2windowsremote;

import android.os.Build;
import android.os.Binder;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.app.PendingIntent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.net.Uri;
import android.database.MatrixCursor;
import android.view.InputEvent;
import android.view.Surface;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
public final class RemoteControlEnabler {
    private static final String TARGET_PACKAGE = "com.microsoft.appmanager";
    private static final String DEVICE_INTEGRATION_PACKAGE = "com.microsoft.deviceintegrationservice";
    private static final String BROKER_PACKAGE = "com.microsoftsdk.crossdeviceservicebroker";
    private static final String ANDROID_PACKAGE = "android";
    private static final String SYSTEM_SERVER_PROCESS = "system_server";
    private static final String DEVICE_INTEGRATION_PERMISSION =
            "deviceintegration.permission.ACCESS_DEVICE_INTEGRATION";
    private static final String INJECT_EVENTS_PERMISSION =
            "android.permission.INJECT_EVENTS";
    private static final String ADD_TRUSTED_DISPLAY_PERMISSION =
            "android.permission.ADD_TRUSTED_DISPLAY";
    private static final String MEDIA_PROJECTION_PERMISSION_ACTIVITY =
            "com.microsoft.deviceExperiences.permission.MediaProjectionPermissionActivity";
    private static final String PHONE_SCREEN_PACKAGE = "yourphone.phonescreen";
    private static final String PHONE_SCREEN_CONTAINER_ID = "phonescreen";
    private static final String HARD_KEYBOARD_SETTINGS_ACTION =
            "android.settings.HARD_KEYBOARD_SETTINGS";
    private static final String TAG = "L2WRemoteControl";
    private static final boolean ENABLE_VERBOSE_TRACING = false;
    private static final int CLIENT_MODEL_GE = 3;
    private static final int CLIENT_MODEL_REVISION = 3;
    private static final int DEVICE_CAPABILITY_NEGOTIATION = 1;
    private static final int VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH_COMPAT = 1 << 6;
    private static final int VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT_COMPAT = 1 << 7;
    private static final int VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_COMPAT = 1 << 8;
    private static final int VIRTUAL_DISPLAY_FLAG_TRUSTED_COMPAT = 1 << 10;
    private static final int VIRTUAL_DISPLAY_FLAG_OWN_FOCUS_COMPAT = 1 << 14;
    private static final int KEYBOARD_PACKET_MAGIC = 0x4c32574b;
    private static final String KEYBOARD_EVENT_FILE_NAME =
            "l2w-virtual-keyboard.events";
    private static final String KEYBOARD_READY_FILE_NAME =
            KEYBOARD_EVENT_FILE_NAME + ".ready";
    private static volatile boolean inputBackendLogged;
    private static volatile boolean inputBackendFailureLogged;
    private static volatile boolean virtualKeyboardLogged;
    private static volatile boolean virtualKeyboardFailureLogged;
    private static volatile Object standardInputManager;
    private static final Object virtualKeyboardPipeLock = new Object();
    private static DataOutputStream virtualKeyboardPipe;
    private static String virtualKeyboardPipePath;
    private static volatile boolean inputPermissionLogged;
    private static volatile boolean trustedDisplayPermissionLogged;
    private static volatile boolean taskVisibilityPermissionLogged;
    private static volatile Context applicationContext;
    private static volatile String mirrorQualitySettingsLogged;
    private static volatile String mirrorBitrateOverrideLogged;
    private static final Map<Object, IsolatedDisplayState> isolatedDisplays =
            new ConcurrentHashMap<>();
    private static final ThreadLocal<MainDisplayFallbackLaunch> mainDisplayFallbackLaunch =
            new ThreadLocal<>();

    static void handleLoadPackage(
            String packageName,
            String processName,
            ClassLoader classLoader) {
        boolean isSystemServer = ANDROID_PACKAGE.equals(packageName)
                || SYSTEM_SERVER_PROCESS.equals(processName);
        if (!TARGET_PACKAGE.equals(packageName)
                && !DEVICE_INTEGRATION_PACKAGE.equals(packageName)
                && !BROKER_PACKAGE.equals(packageName)
                && !isSystemServer) {
            return;
        }

        log("loaded in package=" + packageName
                + " process=" + processName
                + " systemServer=" + isSystemServer);

        if (isSystemServer) {
            hookMicrosoftBrokerActivityPermission(classLoader);
            hookMicrosoftMediaProjectionService(classLoader);
            hookMicrosoftMediaProjectionBal(classLoader);
            hookMicrosoftTrustedDisplayPermission(classLoader);
            hookDeviceIntegrationInputPermission(classLoader);
            hookMicrosoftTaskVisibility(classLoader);
            return;
        }

        if (DEVICE_INTEGRATION_PACKAGE.equals(packageName)) {
            hookMissingCrossDeviceFramework(classLoader);
            return;
        }

        if (BROKER_PACKAGE.equals(packageName)) {
            hookBrokerMediaProjectionIntent(classLoader);
            return;
        }

        hookExtGenericModuleSelection(classLoader);
        hookBooleanNoArgMethods(classLoader,
                "com.microsoft.appmanager.extgeneric.compatibility.ExtGenericOemFeature",
                "isPlatformNanoForPhoneMirroringSupported",
                "isAppsAudioSupported");
        hookPhoneScreenAssociationCollision(classLoader);
        hookIsolatedAppVirtualDisplays(classLoader);
        hookMirrorQualityOverrides(classLoader);
        if (ENABLE_VERBOSE_TRACING) {
            hookScreenMirrorWorkflowTracing(classLoader);
            hookAppManagerMediaProjectionTracing(classLoader);
            hookScreenMirrorControlFlowTracing(classLoader);
            hookAppRemoteChannelTracing(classLoader);
        }
    }

    private static void hookExtGenericModuleSelection(ClassLoader loader) {
        try {
            Class<?> manager = Class.forName(
                    "com.microsoft.appmanager.featuremodule.FeatureModuleManagerImpl",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    manager,
                    "isExt",
                    XC_MethodReplacement.returnConstant(Boolean.FALSE));
            XposedHelpers.findAndHookMethod(
                    manager,
                    "isExtGeneric",
                    XC_MethodReplacement.returnConstant(Boolean.TRUE));
            XposedHelpers.findAndHookMethod(
                    manager,
                    "isFeatureModuleInstalled",
                    String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            String module = String.valueOf(param.args[0]);
                            if ("extgeneric".equals(module)) {
                                param.setResult(Boolean.TRUE);
                            } else if ("ext".equals(module)
                                    || "extcn".equals(module)
                                    || "exthns".equals(module)
                                    || "extop".equals(module)) {
                                param.setResult(Boolean.FALSE);
                            }
                        }
                    });
            log("selected ExtGeneric feature module");
        } catch (Throwable t) {
            log("ExtGeneric module selection hook failed: " + t);
        }
    }

    private static void hookMicrosoftBrokerActivityPermission(ClassLoader loader) {
        try {
            Class<?> supervisor = Class.forName("com.android.server.wm.ActivityTaskSupervisor", false, loader);
            for (Method method : supervisor.getDeclaredMethods()) {
                if (!"checkStartAnyActivityPermission".equals(method.getName())
                        || method.getParameterTypes().length != 13
                        || method.getReturnType() != boolean.class) {
                    continue;
                }

                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Intent intent = (Intent) param.args[0];
                        ActivityInfo info = (ActivityInfo) param.args[1];
                        String callingPackage = (String) param.args[6];
                        if (!isMicrosoftMediaProjectionPermissionStart(intent, info, callingPackage)) {
                            return;
                        }

                        param.setResult(Boolean.TRUE);
                        log("allowed broker to start DIS MediaProjection permission activity");
                    }
                });
                log("hooked " + method + " for Microsoft broker MediaProjection permission");
                return;
            }
            log("ActivityTaskSupervisor.checkStartAnyActivityPermission not found");
        } catch (Throwable t) {
            log("system activity permission hook failed: " + t);
        }
    }

    private static void hookDeviceIntegrationInputPermission(ClassLoader loader) {
        try {
            Class<?> service = Class.forName(
                    "com.android.server.input.InputManagerService",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    service,
                    "checkCallingPermission",
                    String.class,
                    String.class,
                    boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!INJECT_EVENTS_PERMISSION.equals(param.args[0])) {
                                return;
                            }

                            Object contextValue = readField(param.thisObject, "mContext");
                            if (!(contextValue instanceof Context)) {
                                return;
                            }

                            Context context = (Context) contextValue;
                            String[] packages = context.getPackageManager().getPackagesForUid(
                                    Binder.getCallingUid());
                            if (packages == null) {
                                return;
                            }
                            for (String packageName : packages) {
                                if (!DEVICE_INTEGRATION_PACKAGE.equals(packageName)
                                        && !TARGET_PACKAGE.equals(packageName)) {
                                    continue;
                                }
                                param.setResult(Boolean.TRUE);
                                if (!inputPermissionLogged) {
                                    inputPermissionLogged = true;
                                    log("allowed DIS to inject remote input events");
                                }
                                return;
                            }
                        }
                    });
            log("hooked DIS-only InputManager permission");
        } catch (Throwable t) {
            log("DIS InputManager permission hook failed: " + t);
        }
    }

    private static void hookMicrosoftTrustedDisplayPermission(ClassLoader loader) {
        try {
            Class<?> contextImpl = Class.forName(
                    "android.app.ContextImpl",
                    false,
                    loader);
            int hooked = 0;
            for (Method method : contextImpl.getDeclaredMethods()) {
                String name = method.getName();
                Class<?>[] parameters = method.getParameterTypes();
                if ((!"checkPermission".equals(name)
                        && !"checkCallingPermission".equals(name))
                        || method.getReturnType() != int.class
                        || parameters.length == 0
                        || parameters[0] != String.class) {
                    continue;
                }
                final boolean hasExplicitUid = "checkPermission".equals(name);

                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!ADD_TRUSTED_DISPLAY_PERMISSION.equals(param.args[0])) {
                            return;
                        }

                        int uid = Binder.getCallingUid();
                        if (hasExplicitUid
                                && param.args.length >= 3
                                && param.args[2] instanceof Integer) {
                            uid = ((Integer) param.args[2]).intValue();
                        }
                        if (!(param.thisObject instanceof Context)
                                || !uidOwnsPackage(
                                        (Context) param.thisObject,
                                        uid,
                                        TARGET_PACKAGE)) {
                            return;
                        }

                        param.setResult(Integer.valueOf(
                                PackageManager.PERMISSION_GRANTED));
                        if (!trustedDisplayPermissionLogged) {
                            trustedDisplayPermissionLogged = true;
                            log("allowed AppManager to create trusted virtual displays");
                        }
                    }
                });
                hooked++;
            }
            log("hooked AppManager trusted-display permission checks count="
                    + hooked);
        } catch (Throwable t) {
            log("trusted-display permission hook failed: " + t);
        }
    }

    private static boolean uidOwnsPackage(
            Context context,
            int uid,
            String expectedPackage) {
        try {
            String[] packages = context.getPackageManager().getPackagesForUid(uid);
            if (packages == null) {
                return false;
            }
            for (String packageName : packages) {
                if (expectedPackage.equals(packageName)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void hookMicrosoftTaskVisibility(ClassLoader loader) {
        try {
            Class<?> service = Class.forName(
                    "com.android.server.wm.ActivityTaskManagerService",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    service,
                    "isGetTasksAllowed",
                    String.class,
                    int.class,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Object contextValue = readField(param.thisObject, "mContext");
                            if (!(contextValue instanceof Context)
                                    || !(param.args[2] instanceof Integer)) {
                                return;
                            }
                            int uid = ((Integer) param.args[2]).intValue();
                            if (!uidOwnsPackage(
                                    (Context) contextValue,
                                    uid,
                                    TARGET_PACKAGE)) {
                                return;
                            }
                            param.setResult(Boolean.TRUE);
                            if (!taskVisibilityPermissionLogged) {
                                taskVisibilityPermissionLogged = true;
                                log("allowed AppManager to observe virtual-display tasks");
                            }
                        }
                    });
            log("hooked AppManager task visibility");
        } catch (Throwable t) {
            log("AppManager task visibility hook failed: " + t);
        }
    }

    private static boolean isMicrosoftMediaProjectionPermissionStart(
            Intent intent, ActivityInfo info, String callingPackage) {
        if (info == null || !BROKER_PACKAGE.equals(callingPackage)) {
            return false;
        }
        if (!DEVICE_INTEGRATION_PACKAGE.equals(info.packageName)
                || !MEDIA_PROJECTION_PERMISSION_ACTIVITY.equals(info.name)
                || !DEVICE_INTEGRATION_PERMISSION.equals(info.permission)) {
            return false;
        }
        if (intent == null || intent.getComponent() == null) {
            return true;
        }
        return DEVICE_INTEGRATION_PACKAGE.equals(intent.getComponent().getPackageName())
                && MEDIA_PROJECTION_PERMISSION_ACTIVITY.equals(intent.getComponent().getClassName());
    }

    private static void hookMissingCrossDeviceFramework(ClassLoader loader) {
        try {
            Class<?> genericUtils = Class.forName(
                    "com.microsoft.deviceExperiences.utils.GenericUtils", false, loader);
            XposedHelpers.findAndHookMethod(genericUtils, "checkFeatureSupport", String.class,
                    XC_MethodReplacement.returnConstant(null));
            XposedHelpers.findAndHookMethod(genericUtils, "isFeatureDefined", String.class,
                    XC_MethodReplacement.returnConstant(Boolean.FALSE));
            XposedHelpers.findAndHookMethod(genericUtils, "isFeatureSupport", String.class,
                    XC_MethodReplacement.returnConstant(Boolean.FALSE));
            hookDeviceExperiencesContentProviderCompat(loader);
            hookMissingConnectionStateNotification(loader);
            hookMissingVirtualKeyboardService(loader);
            hookUnsupportedBlackScreenOverlay(loader);
            hookUnsupportedDragDropOverlay(loader);
            hookStandardInputInjection(loader);
            hookMissingRemoteTaskFramework(loader);
            hookMissingRemoteTaskDelegate(loader);
            hookDisMediaProjectionLaunchBypass(loader);
            hookDisMediaProjectionResult(loader);
            log("hooked missing Android CrossDeviceManager feature probes");
        } catch (Throwable t) {
            log("CrossDeviceManager compatibility hook failed: " + t);
        }
    }

    private static void hookUnsupportedBlackScreenOverlay(ClassLoader loader) {
        try {
            Class<?> controller = Class.forName(
                    "com.microsoft.deviceExperiences.blackscreen.BlackScreenControllerImpl",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    controller,
                    "showBlackScreen",
                    XC_MethodReplacement.returnConstant(null));
            log("disabled unsupported Xiaomi black-screen window");
        } catch (Throwable t) {
            log("black-screen window bypass failed: " + t);
        }
    }

    private static void hookUnsupportedDragDropOverlay(ClassLoader loader) {
        try {
            Class<?> view = Class.forName(
                    "com.microsoft.deviceExperiences.draganddrop.DragAndDropView",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    view,
                    "a",
                    XC_MethodReplacement.returnConstant(null));
            log("disabled unsupported Xiaomi drag-and-drop overlay window");
        } catch (Throwable t) {
            log("drag-and-drop overlay bypass failed: " + t);
        }
    }

    private static void hookStandardInputInjection(ClassLoader loader) {
        try {
            Class<?> helper = Class.forName(
                    "com.microsoft.deviceExperiences.utils.CrossDeviceManagerHelper",
                    false,
                    loader);
            Constructor<?> constructor = helper.getDeclaredConstructor(Context.class);
            XposedBridge.hookMethod(constructor, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Context context = (Context) param.args[0];
                    standardInputManager = context.getSystemService("input");
                }
            });
            XposedHelpers.findAndHookMethod(
                    helper,
                    "injectInputEvent",
                    InputEvent.class,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Class<?> inputManagerClass = Class.forName(
                                        "android.hardware.input.InputManager");
                                Object inputManager = standardInputManager;
                                if (inputManager == null) {
                                    throw new IllegalStateException(
                                            "InputManager system service is unavailable");
                                }
                                Method injectInputEvent = inputManagerClass.getDeclaredMethod(
                                        "injectInputEvent",
                                        InputEvent.class,
                                        int.class);
                                injectInputEvent.setAccessible(true);
                                Object result = injectInputEvent.invoke(
                                        inputManager,
                                        param.args[0],
                                        param.args[1]);
                                if (!inputBackendLogged) {
                                    inputBackendLogged = true;
                                    log("using Android InputManager for remote input; result=" + result);
                                }
                            } catch (Throwable t) {
                                if (!inputBackendFailureLogged) {
                                    inputBackendFailureLogged = true;
                                    log("Android InputManager injection failed: " + t);
                                }
                            }
                            param.setResult(null);
                        }
                    });
            log("replaced missing Xiaomi input-injection backend");
        } catch (Throwable t) {
            log("standard input-injection hook failed: " + t);
        }
    }

    private static void hookMissingVirtualKeyboardService(ClassLoader loader) {
        try {
            Class<?> controller = Class.forName(
                    "com.microsoft.deviceExperiences.VirtualKeyboardController",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    controller,
                    "tryBindAndAttach",
                    XC_MethodReplacement.returnConstant(null));
            XposedHelpers.findAndHookMethod(
                    controller,
                    "sendKey",
                    int.class,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Context context = null;
                            Object contextValue = readField(param.thisObject, "a");
                            if (contextValue instanceof Context) {
                                context = (Context) contextValue;
                            }
                            int pressed = ((Integer) param.args[0]).intValue();
                            int scanCode = ((Integer) param.args[1]).intValue();
                            if (sendVirtualKeyboardKey(context, pressed, scanCode)) {
                                param.setResult(Boolean.TRUE);
                            }
                        }
                    });
            log("replaced unavailable stock virtual-keyboard service");
        } catch (Throwable t) {
            log("virtual-keyboard service bypass failed: " + t);
        }
    }

    private static boolean sendVirtualKeyboardKey(
            Context context,
            int pressed,
            int scanCode) {
        if (context == null || scanCode <= 0) {
            return false;
        }

        File eventFile = new File(
                context.getFilesDir(),
                KEYBOARD_EVENT_FILE_NAME);
        File readyFile = new File(
                context.getFilesDir(),
                KEYBOARD_READY_FILE_NAME);
        if (!readyFile.isFile()
                || System.currentTimeMillis() - readyFile.lastModified() > 5000L) {
            return false;
        }

        String pipePath = eventFile.getAbsolutePath();
        synchronized (virtualKeyboardPipeLock) {
            try {
                if (virtualKeyboardPipe == null
                        || !pipePath.equals(virtualKeyboardPipePath)) {
                    closeVirtualKeyboardPipe();
                    virtualKeyboardPipe = new DataOutputStream(
                            new FileOutputStream(eventFile, true));
                    virtualKeyboardPipePath = pipePath;
                }

                virtualKeyboardPipe.writeInt(KEYBOARD_PACKET_MAGIC);
                virtualKeyboardPipe.writeInt(pressed != 0 ? 1 : 0);
                virtualKeyboardPipe.writeInt(scanCode);
                virtualKeyboardPipe.flush();
                if (!virtualKeyboardLogged) {
                    virtualKeyboardLogged = true;
                    log("routing remote scan codes through Android keyboard layouts");
                }
                return true;
            } catch (Throwable t) {
                closeVirtualKeyboardPipe();
                if (!virtualKeyboardFailureLogged) {
                    virtualKeyboardFailureLogged = true;
                    log("virtual keyboard unavailable; using InputManager fallback: "
                            + t);
                }
                return false;
            }
        }
    }

    private static void closeVirtualKeyboardPipe() {
        if (virtualKeyboardPipe != null) {
            try {
                virtualKeyboardPipe.close();
            } catch (Throwable ignored) {
            }
        }
        virtualKeyboardPipe = null;
        virtualKeyboardPipePath = null;
    }

    private static void hookPhoneScreenSettingsLaunchFallback(ClassLoader loader) {
        try {
            Class<?> launcher = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.phonescreen.PhoneScreenAppsLauncher",
                    false,
                    loader);
            for (Method method : launcher.getDeclaredMethods()) {
                if (!"launchPhoneScreenApp".equals(method.getName())
                        || method.getParameterTypes().length != 3) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object launchTypeValue = param.args[2];
                        String launchType = launchTypeValue instanceof Enum
                                ? ((Enum<?>) launchTypeValue).name()
                                : String.valueOf(launchTypeValue);
                        if (!"LAUNCH_HARD_KEYBOARD_SETTINGS".equals(launchType)) {
                            return;
                        }

                        Object contextValue = readField(param.thisObject, "context");
                        if (!(contextValue instanceof Context)) {
                            log("physical-keyboard settings fallback has no context");
                            return;
                        }

                        Intent intent = new Intent("android.settings.HARD_KEYBOARD_SETTINGS");
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        try {
                            ((Context) contextValue).startActivity(intent);
                            param.setResult(null);
                            log("launched Android physical-keyboard settings directly");
                        } catch (Throwable t) {
                            log("direct physical-keyboard settings launch failed: " + t);
                        }
                    }
                });
                log("hooked physical-keyboard settings launch fallback");
                return;
            }
            log("PhoneScreenAppsLauncher.launchPhoneScreenApp not found");
        } catch (Throwable t) {
            log("physical-keyboard settings fallback skipped: " + t);
        }
    }

    private static void hookAppRemoteMainDisplayFallback(ClassLoader loader) {
        try {
            Class<?> wrapper = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.rthsupport.RTHContainerManagerWrapper",
                    false,
                    loader);
            for (Method method : wrapper.getDeclaredMethods()) {
                if (!"createRemoteTaskInstance".equals(method.getName())
                        || method.getParameterTypes().length != 5
                        || method.getParameterTypes()[0] != boolean.class) {
                    continue;
                }

                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        mainDisplayFallbackLaunch.remove();
                        if (!Boolean.FALSE.equals(param.args[0])) {
                            return;
                        }

                        String packageName = (String) param.args[1];
                        Intent suppliedIntent = (Intent) param.args[3];
                        boolean isKeyboardSettings = suppliedIntent != null
                                && HARD_KEYBOARD_SETTINGS_ACTION.equals(
                                        suppliedIntent.getAction());
                        if (!isKeyboardSettings) {
                            return;
                        }

                        Object contextValue = readField(param.thisObject, "context");
                        if (!(contextValue instanceof Context)) {
                            log("main-display app fallback has no context for " + packageName);
                            return;
                        }

                        Context context = (Context) contextValue;
                        Intent launchIntent = suppliedIntent == null
                                ? context.getPackageManager()
                                        .getLaunchIntentForPackage(packageName)
                                : new Intent(suppliedIntent);
                        if (launchIntent == null) {
                            log("main-display app fallback has no launch intent for "
                                    + packageName);
                            return;
                        }
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        if (isKeyboardSettings) {
                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        }

                        mainDisplayFallbackLaunch.set(new MainDisplayFallbackLaunch(
                                packageName,
                                launchIntent,
                                isKeyboardSettings));
                        param.args[0] = Boolean.TRUE;
                        log("routing " + packageName + " through phone-screen container"
                                + (isKeyboardSettings ? " for keyboard settings" : ""));
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        MainDisplayFallbackLaunch fallback = mainDisplayFallbackLaunch.get();
                        mainDisplayFallbackLaunch.remove();
                        if (fallback == null
                                || param.getThrowable() != null
                                || param.getResult() == null) {
                            return;
                        }

                        try {
                            Method launch = findMethodByNameAndCount(
                                    param.getResult().getClass(),
                                    "launch",
                                    1);
                            if (launch == null) {
                                log("phone-screen container has no launch(Intent) method");
                                return;
                            }
                            launch.setAccessible(true);
                            launch.invoke(param.getResult(), fallback.intent);
                            log("launched " + fallback.packageName
                                    + " on the mirrored main display"
                                    + (fallback.keyboardSettings
                                            ? " for keyboard settings"
                                            : ""));
                        } catch (Throwable t) {
                            log("main-display app launch failed for "
                                    + fallback.packageName + ": " + t);
                        }
                    }
                });
                log("hooked app-remote main-display fallback");
                return;
            }
            log("RTHContainerManagerWrapper.createRemoteTaskInstance not found");
        } catch (Throwable t) {
            log("app-remote main-display fallback skipped: " + t);
        }
    }

    private static void hookIsolatedAppVirtualDisplays(ClassLoader loader) {
        try {
            Class<?> container = Class.forName(
                    "com.microsoft.appmanager.extgeneric.appremote.RTHContainer",
                    false,
                    loader);

            XposedHelpers.findAndHookMethod(
                    container,
                    "launch",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (startIsolatedAppContainer(param.thisObject)) {
                                param.setResult(null);
                            }
                        }
                    });

            XposedHelpers.findAndHookMethod(
                    container,
                    "setSurface",
                    Surface.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            IsolatedDisplayState state =
                                    isolatedDisplays.get(param.thisObject);
                            if (state == null) {
                                return;
                            }
                            try {
                                Surface surface = (Surface) param.args[0];
                                state.virtualDisplay.setSurface(surface);
                                if (surface != null && surface.isValid()) {
                                    warmUpKeyboardSettingsDisplay(state);
                                }
                                log("updated isolated display surface id="
                                        + state.displayId + " valid="
                                        + (surface != null && surface.isValid()));
                            } catch (Throwable t) {
                                log("isolated display surface update failed: " + t);
                            }
                        }
                    });

            XposedHelpers.findAndHookMethod(
                    container,
                    "injectInput",
                    InputEvent.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            IsolatedDisplayState state =
                                    isolatedDisplays.get(param.thisObject);
                            if (state == null) {
                                return;
                            }
                            injectIsolatedDisplayInput(
                                    state,
                                    (InputEvent) param.args[0]);
                            param.setResult(null);
                        }
                    });

            XposedHelpers.findAndHookMethod(
                    container,
                    "setSize",
                    int.class,
                    int.class,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            resizeIsolatedDisplay(
                                    param.thisObject,
                                    ((Integer) param.args[0]).intValue(),
                                    ((Integer) param.args[1]).intValue(),
                                    ((Integer) param.args[2]).intValue());
                        }
                    });

            Class<?> closeReason = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.appremote.ContainerCloseReason",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    container,
                    "close",
                    closeReason,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            closeIsolatedDisplay(
                                    param.thisObject,
                                    param.args[0]);
                        }
                    });

            log("hooked standard isolated-app virtual displays");
        } catch (Throwable t) {
            log("isolated-app virtual display hook failed: " + t);
        }
    }

    private static boolean startIsolatedAppContainer(Object container) {
        Object idValue = readField(container, "mId");
        if (!(idValue instanceof String)
                || PHONE_SCREEN_CONTAINER_ID.equals(idValue)) {
            return false;
        }

        IsolatedDisplayState existing = isolatedDisplays.get(container);
        if (existing != null) {
            return true;
        }

        Object contextValue = readField(container, "mContext");
        if (!(contextValue instanceof Context)) {
            log("isolated display has no context for container " + idValue);
            return false;
        }

        Context context = (Context) contextValue;
        String packageName = String.valueOf(readField(container, "mPackageName"));
        int width = readIntField(container, "mWidth", 1080);
        int height = readIntField(container, "mHeight", 1920);
        int dpi = readIntField(
                container,
                "mDpi",
                context.getResources().getDisplayMetrics().densityDpi);
        Surface initialSurface = null;
        Object surfaceValue = readField(container, "mSurface");
        if (surfaceValue instanceof Surface
                && ((Surface) surfaceValue).isValid()) {
            initialSurface = (Surface) surfaceValue;
        }

        Intent launchIntent = null;
        Object launchValue = readField(container, "mLaunchIntent");
        if (launchValue instanceof Intent) {
            launchIntent = new Intent((Intent) launchValue);
        }
        if (launchIntent == null) {
            launchIntent = context.getPackageManager()
                    .getLaunchIntentForPackage(packageName);
        }
        if (launchIntent == null) {
            log("isolated display has no launch intent for " + packageName);
            return false;
        }
        boolean keyboardSettings = HARD_KEYBOARD_SETTINGS_ACTION.equals(
                launchIntent.getAction());

        VirtualDisplay virtualDisplay = null;
        try {
            DisplayManager displayManager =
                    (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (displayManager == null) {
                throw new IllegalStateException("DisplayManager is unavailable");
            }

            int baseFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    | VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH_COMPAT
                    | VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT_COMPAT
                    | VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_COMPAT;
            int preferredFlags = baseFlags
                    | VIRTUAL_DISPLAY_FLAG_TRUSTED_COMPAT
                    | VIRTUAL_DISPLAY_FLAG_OWN_FOCUS_COMPAT;
            int fallbackFlags = baseFlags;
            String name = "LinkToWindows:" + idValue;
            try {
                virtualDisplay = displayManager.createVirtualDisplay(
                        name,
                        width,
                        height,
                        dpi,
                        initialSurface,
                        preferredFlags);
            } catch (SecurityException deniedTrustedDisplay) {
                log("trusted isolated display unavailable; using app-owned display: "
                        + deniedTrustedDisplay.getMessage());
                virtualDisplay = displayManager.createVirtualDisplay(
                        name,
                        width,
                        height,
                        dpi,
                        initialSurface,
                        fallbackFlags);
            }
            if (virtualDisplay == null || virtualDisplay.getDisplay() == null) {
                throw new IllegalStateException("DisplayManager returned no display");
            }

            IsolatedDisplayState state = new IsolatedDisplayState(
                    context,
                    virtualDisplay,
                    virtualDisplay.getDisplay().getDisplayId(),
                    packageName,
                    keyboardSettings,
                    width,
                    height,
                    dpi);
            IsolatedDisplayState raced = isolatedDisplays.putIfAbsent(
                    container,
                    state);
            if (raced != null) {
                virtualDisplay.release();
                return true;
            }

            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!keyboardSettings) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            }

            ActivityOptions options = ActivityOptions.makeBasic();
            options.setLaunchDisplayId(state.displayId);
            context.startActivity(launchIntent, options.toBundle());
            notifyIsolatedContainerCreated(container);
            state.createdNotified = true;
            startIsolatedDisplayTaskMonitor(container, state);
            log("started isolated app " + packageName
                    + " on display=" + state.displayId
                    + " size=" + width + "x" + height + "@" + dpi);
            return true;
        } catch (Throwable t) {
            isolatedDisplays.remove(container);
            if (virtualDisplay != null) {
                try {
                    virtualDisplay.release();
                } catch (Throwable ignored) {
                }
            }
            log("isolated app launch failed for " + packageName + ": " + t);
            return false;
        }
    }

    private static void notifyIsolatedContainerCreated(Object container)
            throws Exception {
        Object manager = readField(container, "mRTHContainerManager");
        Method getListener = findMethodByNameAndCount(
                manager.getClass(),
                "getContainerChangeListener",
                0);
        if (getListener == null) {
            throw new NoSuchMethodException(
                    "RTHContainerManager.getContainerChangeListener");
        }
        getListener.setAccessible(true);
        Object listener = getListener.invoke(manager);
        if (listener == null) {
            throw new IllegalStateException(
                    "RTH container change listener is unavailable");
        }
        Method onCreated = findMethodByNameAndCount(
                listener.getClass(),
                "onContainerCreated",
                2);
        if (onCreated == null) {
            throw new NoSuchMethodException(
                    "IRTHContainerChangedListener.onContainerCreated");
        }
        onCreated.setAccessible(true);
        onCreated.invoke(listener, container, Boolean.FALSE);
    }

    private static void notifyIsolatedContainerPlayed(
            Object container,
            IsolatedDisplayState state) {
        if (state.playedNotified) {
            return;
        }
        try {
            Object manager = readField(container, "mRTHContainerManager");
            if (manager == null) {
                throw new IllegalStateException(
                        "RTH container manager is unavailable");
            }
            Method onPlayed = findMethodByNameAndCount(
                    manager.getClass(),
                    "onContainerPlayed",
                    1);
            if (onPlayed == null) {
                throw new NoSuchMethodException(
                        "RTHContainerManager.onContainerPlayed");
            }
            onPlayed.setAccessible(true);
            onPlayed.invoke(manager, container);
            state.playedNotified = true;
            log("notified isolated app ready display=" + state.displayId
                    + " package=" + state.packageName);
        } catch (Throwable t) {
            if (!state.playedNotificationFailureLogged) {
                state.playedNotificationFailureLogged = true;
                log("isolated app ready notification failed: " + t);
            }
        }
    }

    private static void resizeIsolatedDisplay(
            Object container,
            int width,
            int height,
            int dpi) {
        IsolatedDisplayState state = isolatedDisplays.get(container);
        if (state == null || width <= 0 || height <= 0 || dpi <= 0) {
            return;
        }
        try {
            state.width = width;
            state.height = height;
            state.dpi = dpi;
            state.virtualDisplay.resize(width, height, dpi);
            log("resized isolated display id=" + state.displayId
                    + " to " + width + "x" + height + "@" + dpi);
        } catch (Throwable t) {
            log("isolated display resize failed: " + t);
        }
    }

    private static void warmUpKeyboardSettingsDisplay(
            final IsolatedDisplayState state) {
        if (!state.keyboardSettings || state.firstFrameWarmUpStarted) {
            return;
        }
        synchronized (state) {
            if (state.firstFrameWarmUpStarted) {
                return;
            }
            state.firstFrameWarmUpStarted = true;
        }

        final int width = state.width;
        final int height = state.height;
        final int dpi = state.dpi;
        final int warmUpHeight = height > 1 ? height - 1 : height + 1;
        try {
            state.virtualDisplay.resize(width, warmUpHeight, dpi);
        } catch (Throwable t) {
            log("keyboard-settings first-frame warm-up failed: " + t);
            return;
        }

        Thread restoreThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(120L);
                    if (state.released) {
                        return;
                    }
                    state.virtualDisplay.resize(
                            state.width,
                            state.height,
                            state.dpi);
                    log("forced keyboard-settings redraw on display="
                            + state.displayId);
                } catch (Throwable t) {
                    if (!state.released) {
                        log("keyboard-settings redraw restore failed: " + t);
                    }
                }
            }
        }, "L2W-KeyboardSettingsWarmUp");
        restoreThread.setDaemon(true);
        restoreThread.start();
    }

    private static void startIsolatedDisplayTaskMonitor(
            final Object container,
            final IsolatedDisplayState state) {
        Thread monitorThread = new Thread(new Runnable() {
            @Override
            public void run() {
                ActivityManager activityManager = (ActivityManager)
                        state.context.getSystemService(Context.ACTIVITY_SERVICE);
                if (activityManager == null) {
                    return;
                }

                boolean observedTask = false;
                int consecutiveEmptySamples = 0;
                try {
                    while (!state.released
                            && isolatedDisplays.get(container) == state) {
                        notifyIsolatedDisplayRotation(container, state);
                        boolean taskPresent = false;
                        List<ActivityManager.RunningTaskInfo> tasks =
                                activityManager.getRunningTasks(100);
                        for (ActivityManager.RunningTaskInfo task : tasks) {
                            if (readIntField(task, "displayId", -1)
                                    == state.displayId
                                    && task.numActivities > 0) {
                                taskPresent = true;
                                break;
                            }
                        }

                        if (taskPresent) {
                            notifyIsolatedContainerPlayed(container, state);
                            if (!observedTask) {
                                observedTask = true;
                                log("observing isolated task lifecycle display="
                                        + state.displayId);
                            }
                            consecutiveEmptySamples = 0;
                        } else if (observedTask) {
                            consecutiveEmptySamples++;
                            if (consecutiveEmptySamples >= 4) {
                                Object reason = getContainerCloseReason(
                                        container,
                                        "APP_IS_CLOSED");
                                log("isolated display became taskless id="
                                        + state.displayId);
                                closeIsolatedDisplay(container, reason);
                                return;
                            }
                        }
                        Thread.sleep(250L);
                    }
                } catch (Throwable t) {
                    if (!state.released) {
                        log("isolated task lifecycle monitor failed: " + t);
                    }
                }
            }
        }, "L2W-IsolatedTaskMonitor-" + state.displayId);
        monitorThread.setDaemon(true);
        monitorThread.start();
    }

    private static void notifyIsolatedDisplayRotation(
            Object container,
            IsolatedDisplayState state) {
        try {
            android.view.Display display = state.virtualDisplay.getDisplay();
            if (display == null) {
                return;
            }
            int rotation = display.getRotation();
            if (rotation == state.rotation) {
                return;
            }
            state.rotation = rotation;
            Method orientationChanged = findMethodByNameAndCount(
                    container.getClass(),
                    "onRemoteTaskInstanceOrientationChanged",
                    1);
            if (orientationChanged == null) {
                throw new NoSuchMethodException(
                        "RTHContainer.onRemoteTaskInstanceOrientationChanged");
            }
            orientationChanged.setAccessible(true);
            orientationChanged.invoke(container, Integer.valueOf(rotation));
            log("isolated display rotation=" + rotation
                    + " id=" + state.displayId);
        } catch (Throwable t) {
            if (!state.rotationFailureLogged) {
                state.rotationFailureLogged = true;
                log("isolated display rotation notification failed: " + t);
            }
        }
    }

    private static Object getContainerCloseReason(
            Object container,
            String name) {
        try {
            Class<?> reason = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.appremote.ContainerCloseReason",
                    false,
                    container.getClass().getClassLoader());
            return reason.getField(name).get(null);
        } catch (Throwable t) {
            log("container close reason lookup failed: " + t);
            return null;
        }
    }

    private static void injectIsolatedDisplayInput(
            IsolatedDisplayState state,
            InputEvent event) {
        try {
            Method setDisplayId = findMethodByNameAndCount(
                    InputEvent.class,
                    "setDisplayId",
                    1);
            if (setDisplayId == null) {
                throw new NoSuchMethodException("InputEvent.setDisplayId");
            }
            setDisplayId.setAccessible(true);
            setDisplayId.invoke(event, Integer.valueOf(state.displayId));

            Object inputManager = state.context.getSystemService(Context.INPUT_SERVICE);
            Method injectInputEvent = findMethodByNameAndCount(
                    inputManager.getClass(),
                    "injectInputEvent",
                    2);
            if (injectInputEvent == null) {
                throw new NoSuchMethodException("InputManager.injectInputEvent");
            }
            injectInputEvent.setAccessible(true);
            Object result = injectInputEvent.invoke(
                    inputManager,
                    event,
                    Integer.valueOf(0));
            if (!state.inputLogged) {
                state.inputLogged = true;
                log("isolated display input backend result=" + result
                        + " display=" + state.displayId);
            }
        } catch (Throwable t) {
            if (!state.inputFailureLogged) {
                state.inputFailureLogged = true;
                log("isolated display input failed: " + t);
            }
        }
    }

    private static void closeIsolatedDisplay(
            Object container,
            Object closeReason) {
        IsolatedDisplayState state = isolatedDisplays.remove(container);
        if (state == null) {
            return;
        }
        state.released = true;
        try {
            state.virtualDisplay.release();
        } catch (Throwable t) {
            log("isolated display release failed: " + t);
        }

        try {
            Object manager = readField(container, "mRTHContainerManager");
            Method onClosed = findMethodByNameAndCount(
                    manager.getClass(),
                    "onContainerClosed",
                    3);
            if (onClosed != null) {
                onClosed.setAccessible(true);
                onClosed.invoke(
                        manager,
                        container,
                        closeReason,
                        Boolean.FALSE);
            }
        } catch (Throwable t) {
            log("isolated container close notification failed: " + t);
        }
        log("closed isolated app " + state.packageName
                + " display=" + state.displayId);
    }

    private static int readIntField(
            Object target,
            String name,
            int fallback) {
        Object value = readField(target, name);
        return value instanceof Integer
                ? ((Integer) value).intValue()
                : fallback;
    }

    private static final class IsolatedDisplayState {
        final Context context;
        final VirtualDisplay virtualDisplay;
        final int displayId;
        final String packageName;
        final boolean keyboardSettings;
        volatile int width;
        volatile int height;
        volatile int dpi;
        volatile int rotation = -1;
        volatile boolean createdNotified;
        volatile boolean playedNotified;
        volatile boolean playedNotificationFailureLogged;
        volatile boolean inputLogged;
        volatile boolean inputFailureLogged;
        volatile boolean rotationFailureLogged;
        volatile boolean firstFrameWarmUpStarted;
        volatile boolean released;

        IsolatedDisplayState(
                Context context,
                VirtualDisplay virtualDisplay,
                int displayId,
                String packageName,
                boolean keyboardSettings,
                int width,
                int height,
                int dpi) {
            this.context = context;
            this.virtualDisplay = virtualDisplay;
            this.displayId = displayId;
            this.packageName = packageName;
            this.keyboardSettings = keyboardSettings;
            this.width = width;
            this.height = height;
            this.dpi = dpi;
        }
    }

    private static void hookPhoneScreenAssociationCollision(ClassLoader loader) {
        try {
            Class<?> associator = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.container.ContainerCreationAssociator",
                    false,
                    loader);
            for (Method method : associator.getDeclaredMethods()) {
                if (!"createCalled".equals(method.getName())
                        || method.getParameterTypes().length != 3) {
                    continue;
                }

                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    @SuppressWarnings("unchecked")
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!PHONE_SCREEN_CONTAINER_ID.equals(param.args[1])) {
                            return;
                        }

                        Object mapValue = readField(
                                param.thisObject,
                                "containerIdToStateMap");
                        if (!(mapValue instanceof Map)) {
                            return;
                        }

                        Map<Object, Object> states = (Map<Object, Object>) mapValue;
                        Object state = states.get(PHONE_SCREEN_CONTAINER_ID);
                        if (state == null) {
                            return;
                        }

                        Object creationId = readField(state, "creationId");
                        Object executionContainer = readField(
                                state,
                                "executionContainer");
                        if (creationId != null && executionContainer == null) {
                            states.remove(PHONE_SCREEN_CONTAINER_ID);
                            log("replaced stale pending phone-screen association "
                                    + creationId + " with " + param.args[0]);
                        }
                    }
                });
                log("hooked phone-screen association collision guard");
                return;
            }
            log("ContainerCreationAssociator.createCalled not found");
        } catch (Throwable t) {
            log("phone-screen association collision guard skipped: " + t);
        }
    }

    private static final class MainDisplayFallbackLaunch {
        final String packageName;
        final Intent intent;
        final boolean keyboardSettings;

        MainDisplayFallbackLaunch(
                String packageName,
                Intent intent,
                boolean keyboardSettings) {
            this.packageName = packageName;
            this.intent = intent;
            this.keyboardSettings = keyboardSettings;
        }
    }

    private static void hookMissingConnectionStateNotification(ClassLoader loader) {
        try {
            Class<?> application = Class.forName(
                    "com.microsoft.deviceExperiences.di.DeviceExperiencesApplication",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    application,
                    "a",
                    boolean.class,
                    XC_MethodReplacement.returnConstant(null));

            Class<?> listener = Class.forName(
                    "com.microsoft.deviceExperiences.di.a",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    listener,
                    "onDisplayConnectionStateChanged",
                    boolean.class,
                    XC_MethodReplacement.returnConstant(null));
            log("bypassed missing CrossDeviceManager connection-state notification");
        } catch (Throwable t) {
            log("CrossDeviceManager connection-state bypass failed: " + t);
        }
    }

    private static void hookDeviceExperiencesContentProviderCompat(ClassLoader loader) {
        try {
            Class<?> provider = Class.forName(
                    "com.microsoft.deviceExperiences.DeviceExperiencesContentProvider",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(provider, "call",
                    String.class, String.class, Bundle.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            String method = (String) param.args[0];
                            if (method == null) {
                                return;
                            }

                            Bundle result = null;
                            if ("getAssetCategory".equals(method)) {
                                result = new Bundle();
                                result.putInt("getAssetCategory", 0);
                            } else if ("getMaxFps".equals(method)) {
                                result = copyBundle((Bundle) param.args[2]);
                                int appsFeatureType = result.getInt(
                                        "appsFeatureType",
                                        0);
                                Context context = param.thisObject
                                        instanceof ContentProvider
                                        ? ((ContentProvider) param.thisObject)
                                                .getContext()
                                        : null;
                                MirrorSettings.Snapshot settings =
                                        readMirrorSettings(context);
                                int maxFps;
                                if (settings.fpsOverride) {
                                    maxFps = settings.fps;
                                } else {
                                    maxFps = appsFeatureType == 1
                                            || appsFeatureType == 2
                                            ? 30
                                            : 15;
                                }
                                result.putInt("fps", maxFps);
                            } else if ("isThreeStageVolumeDevice".equals(method)) {
                                result = copyBundle((Bundle) param.args[2]);
                                result.putBoolean("isThreeStageVolumeDevice", false);
                            } else if ("isPhoneScreenDelegateSupported".equals(method)) {
                                result = new Bundle();
                                result.putBoolean("isPhoneScreenDelegateSupported", true);
                            } else if ("isSessionBasedMediaProjectionSupported".equals(method)) {
                                result = new Bundle();
                                result.putBoolean("isSessionBasedMediaProjectionSupported", true);
                            }

                            if (result != null) {
                                param.setResult(result);
                                log("bypassed DeviceExperiencesContentProvider." + method
                                        + " missing CrossDeviceManager call");
                            }
                        }
                    });
            log("hooked DeviceExperiencesContentProvider CrossDeviceManager calls");
        } catch (Throwable t) {
            log("DeviceExperiencesContentProvider compatibility hook failed: " + t);
        }
    }

    private static Bundle copyBundle(Bundle source) {
        return source == null ? new Bundle() : new Bundle(source);
    }

    private static void hookMirrorQualityOverrides(ClassLoader loader) {
        hookAdjustedVideoSizeOverrides(loader);
        hookImmutableVideoSizeOverrides(loader);
        hookVideoBitrateOverride(loader);
    }

    private static void hookAdjustedVideoSizeOverrides(ClassLoader loader) {
        try {
            Class<?> adjustedVideoSize = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.videosize.AdjustedVideoSize",
                    false,
                    loader);
            hookScaledVideoSizeGetter(adjustedVideoSize, "getWidth", false);
            hookScaledVideoSizeGetter(adjustedVideoSize, "getHeight", false);
            hookScaledVideoSizeGetter(adjustedVideoSize, "getDpi", true);
            log("hooked negotiated mirror resolution getters");
        } catch (Throwable t) {
            log("mirror resolution getter hooks skipped: " + t);
        }
    }

    private static void hookScaledVideoSizeGetter(
            Class<?> videoSizeClass,
            String methodName,
            final boolean dpi) {
        XposedHelpers.findAndHookMethod(
                videoSizeClass,
                methodName,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.getResult() instanceof Integer)) {
                            return;
                        }
                        MirrorSettings.Snapshot settings =
                                readMirrorSettings(null);
                        if (!settings.resolutionOverride) {
                            return;
                        }
                        int original = ((Integer) param.getResult()).intValue();
                        param.setResult(Integer.valueOf(scaleVideoSize(
                                original,
                                settings.resolutionPercent,
                                dpi)));
                    }
                });
    }

    private static void hookImmutableVideoSizeOverrides(ClassLoader loader) {
        try {
            final Class<?> immutableVideoSize = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.videosize.ImmutableAdjustedVideoSize",
                    false,
                    loader);
            final Field width = immutableVideoSize.getDeclaredField("width");
            final Field height = immutableVideoSize.getDeclaredField("height");
            final Field dpi = immutableVideoSize.getDeclaredField("dpi");
            width.setAccessible(true);
            height.setAccessible(true);
            dpi.setAccessible(true);

            Constructor<?> constructor = immutableVideoSize.getDeclaredConstructor(
                    int.class,
                    int.class,
                    int.class);
            XposedBridge.hookMethod(constructor, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param)
                        throws Throwable {
                    MirrorSettings.Snapshot settings =
                            readMirrorSettings(null);
                    if (!settings.resolutionOverride) {
                        return;
                    }
                    width.setInt(
                            param.thisObject,
                            scaleVideoSize(
                                    width.getInt(param.thisObject),
                                    settings.resolutionPercent,
                                    false));
                    height.setInt(
                            param.thisObject,
                            scaleVideoSize(
                                    height.getInt(param.thisObject),
                                    settings.resolutionPercent,
                                    false));
                    dpi.setInt(
                            param.thisObject,
                            scaleVideoSize(
                                    dpi.getInt(param.thisObject),
                                    settings.resolutionPercent,
                                    true));
                }
            });
            log("hooked immutable negotiated mirror resolution");
        } catch (Throwable t) {
            log("immutable mirror resolution hook skipped: " + t);
        }
    }

    private static void hookVideoBitrateOverride(ClassLoader loader) {
        try {
            Class<?> codecConfiguration = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.videocodec.qos.CodecConfiguration",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(
                    codecConfiguration,
                    "getBitrate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!(param.getResult() instanceof Integer)) {
                                return;
                            }
                            MirrorSettings.Snapshot settings =
                                    readMirrorSettings(null);
                            if (settings.bitrateMode
                                    == MirrorSettings.BITRATE_ADAPTIVE) {
                                return;
                            }

                            int requested = settings.bitrateMbps * 1000000;
                            int original = ((Integer) param.getResult())
                                    .intValue();
                            int applied = original;
                            if (settings.bitrateMode
                                    == MirrorSettings.BITRATE_MAXIMUM) {
                                if (original > requested) {
                                    applied = requested;
                                }
                            } else {
                                applied = requested;
                            }
                            if (applied != original) {
                                param.setResult(Integer.valueOf(applied));
                            }

                            String description = settings.bitrateMode
                                    + ":" + applied;
                            if (!description.equals(
                                    mirrorBitrateOverrideLogged)) {
                                mirrorBitrateOverrideLogged = description;
                                log("mirror bitrate override applied="
                                        + (applied / 1000000)
                                        + " Mbps original="
                                        + (original / 1000000)
                                        + " Mbps");
                            }
                        }
                    });
            log("hooked mirror AVC bitrate configuration");
        } catch (Throwable t) {
            log("mirror bitrate hook skipped: " + t);
        }
    }

    private static int scaleVideoSize(
            int original,
            int percent,
            boolean dpi) {
        if (original <= 0 || percent >= 100) {
            return original;
        }
        int scaled = (int) (((long) original * percent + 50L) / 100L);
        if (dpi) {
            return Math.max(72, scaled);
        }
        if ((scaled & 1) != 0) {
            scaled--;
        }
        return Math.max(2, scaled);
    }

    private static MirrorSettings.Snapshot readMirrorSettings(
            Context preferredContext) {
        Context context = preferredContext != null
                ? preferredContext
                : currentApplicationContext();
        MirrorSettings.Snapshot settings = MirrorSettings.read(context);
        String description = settings.describe();
        if (!description.equals(mirrorQualitySettingsLogged)) {
            mirrorQualitySettingsLogged = description;
            log("mirror quality settings " + description);
        }
        return settings;
    }

    private static Context currentApplicationContext() {
        Context current = applicationContext;
        if (current != null) {
            return current;
        }
        try {
            Class<?> activityThread = Class.forName(
                    "android.app.ActivityThread");
            Method currentApplication = activityThread.getDeclaredMethod(
                    "currentApplication");
            currentApplication.setAccessible(true);
            Object application = currentApplication.invoke(null);
            if (application instanceof Context) {
                Context context = ((Context) application)
                        .getApplicationContext();
                applicationContext = context != null
                        ? context
                        : (Context) application;
                return applicationContext;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void hookMicrosoftMediaProjectionService(ClassLoader loader) {
        try {
            Class<?> binder = Class.forName(
                    "com.android.server.media.projection.MediaProjectionManagerService$BinderService",
                    false,
                    loader);
            for (Method method : binder.getDeclaredMethods()) {
                if (!"createProjection".equals(method.getName())
                        || method.getParameterTypes().length != 5) {
                    continue;
                }

                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            String packageName = (String) param.args[1];
                            if (!TARGET_PACKAGE.equals(packageName)
                                    && !DEVICE_INTEGRATION_PACKAGE.equals(packageName)) {
                                return;
                            }

                            Object service = readField(param.thisObject, "this$0");
                            if (service == null || String.valueOf(service).startsWith("field ")) {
                                log("MediaProjection service owner unavailable: " + service);
                                return;
                            }
                            Method createInternal = findMethodByNameAndCount(
                                    service.getClass(), "createProjectionInternal", 5);
                            if (createInternal == null) {
                                log("createProjectionInternal not found");
                                return;
                            }
                            createInternal.setAccessible(true);
                            Object projection = createInternal.invoke(service,
                                    param.args[0], param.args[1], param.args[2],
                                    param.args[3], param.args[4]);
                            param.setResult(projection);
                            log("allowed Microsoft createProjection for " + packageName);
                        } catch (Throwable t) {
                            log("MediaProjection createProjection allow failed: " + t);
                            return;
                        }
                    }
                });
                log("hooked MediaProjectionManagerService.BinderService.createProjection");
                return;
            }
            log("MediaProjectionManagerService.BinderService.createProjection not found");
        } catch (Throwable t) {
            log("MediaProjection service hook failed: " + t);
        }
    }

    private static void hookMicrosoftMediaProjectionBal(ClassLoader loader) {
        try {
            Class<?> controller = Class.forName(
                    "com.android.server.wm.BackgroundActivityStartController", false, loader);
            final Class<?> verdictClass = Class.forName(
                    "com.android.server.wm.BackgroundActivityStartController$BalVerdict",
                    false,
                    loader);
            for (Method method : controller.getDeclaredMethods()) {
                if (!"checkBackgroundActivityStart".equals(method.getName())
                        || method.getParameterTypes().length != 11) {
                    continue;
                }

                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Intent intent = (Intent) param.args[9];
                            String callingPackage = (String) param.args[2];
                            if (!isDisMediaProjectionPermissionIntent(intent)
                                    || (!DEVICE_INTEGRATION_PACKAGE.equals(callingPackage)
                                    && !BROKER_PACKAGE.equals(callingPackage))) {
                                return;
                            }

                            java.lang.reflect.Constructor<?> constructor =
                                    verdictClass.getDeclaredConstructor(int.class, String.class);
                            constructor.setAccessible(true);
                            Object verdict = constructor.newInstance(Integer.valueOf(2),
                                    "Microsoft media projection permission");
                            verdictClass.getMethod("allowNewTask").invoke(verdict);
                            try {
                                verdictClass.getMethod("setVisibleOrForeground").invoke(verdict);
                            } catch (Throwable ignored) {
                            }
                            param.setResult(verdict);
                            log("allowed Microsoft DIS MediaProjection permission BAL for "
                                    + callingPackage);
                        } catch (Throwable ignored) {
                            log("BAL allow failed: " + ignored);
                        }
                    }
                });
                log("hooked BackgroundActivityStartController.checkBackgroundActivityStart");
                return;
            }
            log("BackgroundActivityStartController.checkBackgroundActivityStart not found");
        } catch (Throwable t) {
            log("BAL hook failed: " + t);
        }
    }

    private static void hookDisMediaProjectionLaunchBypass(ClassLoader loader) {
        try {
            Class<?> manager = Class.forName(
                    "com.microsoft.deviceExperiences.ServiceBrokerManager", false, loader);
            XposedHelpers.findAndHookMethod(manager, "launchBackgroundActivityAsync",
                    Intent.class, Bundle.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            Intent intent = (Intent) param.args[0];
                            if (!isDisMediaProjectionPermissionIntent(intent)) {
                                return;
                            }

                            android.content.Context context =
                                    (android.content.Context) readField(param.thisObject, "a");
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            try {
                                sendActivityPendingIntent(context, intent);
                            } catch (Throwable t) {
                                log("MediaProjection PendingIntent launch failed: " + t);
                                return;
                            }
                            param.setResult(CompletableFuture.completedFuture(Boolean.TRUE));
                            log("started DIS MediaProjection permission activity via PendingIntent");
                        }
                    });
            log("hooked ServiceBrokerManager.launchBackgroundActivityAsync for MediaProjection");
        } catch (Throwable t) {
            log("DIS MediaProjection launch bypass failed: " + t);
        }
    }

    private static void hookDisMediaProjectionResult(ClassLoader loader) {
        try {
            Class<?> manager = Class.forName(
                    "com.microsoft.deviceExperiences.permission.MediaProjectionManager",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(manager, "onPermissionResult",
                    boolean.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            boolean granted = Boolean.TRUE.equals(param.args[0]);
                            if (!granted) {
                                return;
                            }

                            Object callback = readField(param.thisObject, "d");
                            if (callback == null || String.valueOf(callback).startsWith("field ")) {
                                return;
                            }

                            android.content.Context context =
                                    (android.content.Context) readField(param.thisObject, "a");
                            Object brokerManager = readField(param.thisObject, "b");
                            int uid = context.getPackageManager()
                                    .getPackageUid(TARGET_PACKAGE, 0);
                            Intent projectionIntent = buildMediaProjectionIntent(uid, TARGET_PACKAGE);
                            if (!hasMediaProjectionBinder(projectionIntent)) {
                                log("direct MediaProjection token unavailable; trying broker manager");
                                Method getIntent = findMethodByNameAndCount(
                                        brokerManager.getClass(), "getMediaProjectionIntent", 2);
                                if (getIntent == null) {
                                    return;
                                }
                                getIntent.setAccessible(true);
                                projectionIntent = (Intent) getIntent.invoke(
                                        brokerManager,
                                        Integer.valueOf(uid),
                                        TARGET_PACKAGE);
                            }
                            if (projectionIntent == null) {
                                return;
                            }
                            projectionIntent.putExtra("EXTRA_APP_REMOTE_PERMISSION_GRANTED", true);
                            Method grantedMethod = findMethodByNameAndCount(
                                    callback.getClass(), "onRemoteAccessPermissionGranted", 1);
                            if (grantedMethod == null) {
                                return;
                            }
                            grantedMethod.setAccessible(true);
                            grantedMethod.invoke(callback, projectionIntent);
                            writeField(param.thisObject, "d", null);
                            param.setResult(null);
                            log("returned MediaProjection token after DIS permission approval"
                                    + " hasBinder=" + hasMediaProjectionBinder(projectionIntent));
                        }
                    });
            log("hooked DIS MediaProjectionManager.onPermissionResult token handoff");
        } catch (Throwable t) {
            log("DIS MediaProjection result hook failed: " + t);
        }
    }

    private static void hookBrokerMediaProjectionIntent(ClassLoader loader) {
        try {
            Class<?> broker = Class.forName(
                    "com.microsoftsdk.crossdeviceservicebroker.CrossDeviceServiceBroker$1",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(broker, "getMediaProjectionIntent",
                    int.class, String.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            int uid = ((Integer) param.args[0]).intValue();
                            String packageName = (String) param.args[1];
                            Intent intent = buildMediaProjectionIntent(uid, packageName);
                            if (intent == null) {
                                intent = new Intent();
                            }
                            param.setResult(intent);
                            log("broker getMediaProjectionIntent => hasBinder="
                                    + hasMediaProjectionBinder(intent)
                                    + " package=" + packageName
                                    + " uid=" + uid);
                        }
                    });
            log("hooked broker getMediaProjectionIntent for Android 16 createProjection");
        } catch (Throwable t) {
            log("broker MediaProjection hook failed: " + t);
        }
    }

    private static boolean isDisMediaProjectionPermissionIntent(Intent intent) {
        if (intent == null || intent.getComponent() == null) {
            return false;
        }
        return DEVICE_INTEGRATION_PACKAGE.equals(intent.getComponent().getPackageName())
                && MEDIA_PROJECTION_PERMISSION_ACTIVITY.equals(intent.getComponent().getClassName());
    }

    private static void sendActivityPendingIntent(android.content.Context context, Intent intent) throws Exception {
        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                2001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Object options = Class.forName("android.app.ActivityOptions")
                .getMethod("makeBasic")
                .invoke(null);
        allowPendingIntentBackgroundStart(options);
        Bundle bundle = (Bundle) options.getClass().getMethod("toBundle").invoke(options);
        pendingIntent.send(context, 0, null, null, null, null, bundle);
    }

    private static void allowPendingIntentBackgroundStart(Object options) {
        invokeIntMethodIfPresent(options, "setPendingIntentBackgroundActivityStartMode", 1);
        invokeIntMethodIfPresent(options, "setPendingIntentCreatorBackgroundActivityStartMode", 1);
    }

    private static void invokeIntMethodIfPresent(Object target, String methodName, int value) {
        try {
            target.getClass().getMethod(methodName, int.class).invoke(target, Integer.valueOf(value));
            log("set ActivityOptions." + methodName + "(" + value + ")");
        } catch (Throwable t) {
            log("ActivityOptions." + methodName + " skipped: " + t);
        }
    }

    private static Intent buildMediaProjectionIntent(int uid, String packageName) {
        try {
            Object service = Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class)
                    .invoke(null, "media_projection");
            Object manager = Class.forName("android.media.projection.IMediaProjectionManager$Stub")
                    .getMethod("asInterface", android.os.IBinder.class)
                    .invoke(null, service);
            if (manager == null) {
                log("media_projection service unavailable");
                return null;
            }

            Object projection = createProjectionCompat(manager, uid, packageName);
            if (!(projection instanceof android.os.IInterface)) {
                log("createProjection returned unexpected object=" + projection);
                return null;
            }

            Bundle extras = new Bundle();
            extras.putBinder("android.media.projection.extra.EXTRA_MEDIA_PROJECTION",
                    ((android.os.IInterface) projection).asBinder());
            Intent intent = new Intent();
            intent.putExtras(extras);
            return intent;
        } catch (Throwable t) {
            log("build MediaProjection intent failed for " + packageName + ": " + t);
            return null;
        }
    }

    private static Object createProjectionCompat(Object manager, int uid, String packageName)
            throws Exception {
        Method createProjection5 = findMethodByNameAndCount(
                manager.getClass(), "createProjection", 5);
        if (createProjection5 != null) {
            createProjection5.setAccessible(true);
            return createProjection5.invoke(manager, Integer.valueOf(uid), packageName,
                    Integer.valueOf(0), Boolean.FALSE, Integer.valueOf(0));
        }

        Method createProjection4 = findMethodByNameAndCount(
                manager.getClass(), "createProjection", 4);
        if (createProjection4 != null) {
            createProjection4.setAccessible(true);
            return createProjection4.invoke(manager, Integer.valueOf(uid), packageName,
                    Integer.valueOf(0), Boolean.FALSE);
        }

        throw new NoSuchMethodException("IMediaProjectionManager.createProjection");
    }

    private static boolean hasMediaProjectionBinder(Intent intent) {
        if (intent == null || intent.getExtras() == null) {
            return false;
        }
        return intent.getExtras()
                .getBinder("android.media.projection.extra.EXTRA_MEDIA_PROJECTION") != null;
    }

    private static void hookMissingRemoteTaskFramework(ClassLoader loader) {
        try {
            Class<?> provider = Class.forName(
                    "com.microsoft.deviceExperiences.ai.AISkillContentProvider", false, loader);
            XposedHelpers.findAndHookMethod(provider, "call",
                    String.class, String.class, Bundle.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            String method = (String) param.args[0];
                            if ("enableBackgroundLaunch".equals(method)
                                    || "updateBackgroundActivityList".equals(method)) {
                                param.setResult(new Bundle());
                                log("bypassed removed remote-task API for AISkillContentProvider." + method);
                            }
                        }
                    });
        } catch (Throwable t) {
            log("remote-task compatibility hook failed: " + t);
        }
    }

    private static void hookMissingRemoteTaskDelegate(ClassLoader loader) {
        try {
            Class<?> service = Class.forName("com.microsoft.deviceExperiences.OemService", false, loader);
            XposedHelpers.findAndHookMethod(service, "deInitRemoteTaskService",
                    XC_MethodReplacement.returnConstant(null));
            log("bypassed missing RemoteTaskServiceDelegate deinit");
        } catch (Throwable t) {
            log("remote-task delegate deinit bypass skipped: " + t);
        }
    }

    private static void hookUserManagerProfileMask() {
        try {
            for (Method method : UserManager.class.getDeclaredMethods()) {
                String name = method.getName();
                if (("getUsers".equals(name) || "getProfiles".equals(name) || "getUserProfiles".equals(name))
                        && List.class.isAssignableFrom(method.getReturnType())) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object result = param.getResult();
                            if (result instanceof List) {
                                param.setResult(filterOwnerUsers((List) result));
                                log("masked UserManager." + method.getName() + " to owner profile");
                            }
                        }
                    });
                    log("hooked UserManager." + method);
                } else if ("getUserCount".equals(name)
                        && method.getParameterTypes().length == 0
                        && method.getReturnType() == int.class) {
                    XposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(Integer.valueOf(1)));
                    log("hooked UserManager." + method + " => 1");
                } else if (("isManagedProfile".equals(name)
                        || "isPrivateProfile".equals(name)
                        || "isProfile".equals(name)
                        || "isSystemUser".equals(name))
                        && method.getReturnType() == boolean.class) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if ("isSystemUser".equals(method.getName())) {
                                param.setResult(Boolean.TRUE);
                            } else {
                                param.setResult(Boolean.FALSE);
                            }
                            log("masked UserManager." + method.getName() + " => " + param.getResult());
                        }
                    });
                    log("hooked UserManager." + method);
                }
            }
        } catch (Throwable t) {
            log("UserManager profile mask skipped: " + t);
        }
    }

    private static List filterOwnerUsers(List users) {
        ArrayList filtered = new ArrayList();
        for (Object user : users) {
            if (user == null) {
                continue;
            }
            if (user instanceof UserHandle) {
                if (((UserHandle) user).hashCode() == 0) {
                    filtered.add(user);
                }
                continue;
            }
            try {
                Field id = user.getClass().getField("id");
                if (id.getInt(user) == 0) {
                    filtered.add(user);
                }
            } catch (Throwable ignored) {
            }
        }
        if (filtered.isEmpty() && !users.isEmpty()) {
            filtered.add(users.get(0));
        }
        return filtered;
    }

    private static void hookBrand(ClassLoader loader) {
        try {
            final Class<?> brandClass = Class.forName("com.microsoft.appmanager.device.DeviceBrand", false, loader);
            final Object samsung = Enum.valueOf((Class<Enum>) brandClass.asSubclass(Enum.class), "SAMSUNG");

            Class<?> provider = Class.forName("com.microsoft.appmanager.utils.DeviceInfoProvider", false, loader);
            XposedHelpers.findAndHookMethod(provider, "getBrand", XC_MethodReplacement.returnConstant(samsung));

            Class<?> companion = Class.forName("com.microsoft.appmanager.device.DeviceBrand$Companion", false, loader);
            XposedHelpers.findAndHookMethod(companion, "getBRAND", XC_MethodReplacement.returnConstant(samsung));
            log("hooked DeviceBrand as SAMSUNG");
        } catch (Throwable t) {
            log("brand hook skipped: " + t);
        }
    }

    private static void hookSamsungFeatureProbes(ClassLoader loader) {
        hookStaticBooleanMethodsWithOneArg(loader,
                "com.samsung.android.sdk.mdx.windowslink.compatibility.Feature",
                "isAppsOnWindowsSupported",
                "isInputInjectorSupported",
                "isRemoteTaskTransferSupported",
                "isBlackScreenControllerSupported",
                "isRemoteLockSimulationSupported",
                "isDragAndDropBrokerSupported",
                "isRecentAppSupported",
                "isLaunchActivitySupported");
        hookStaticBooleanMethodsWithOneArg(loader,
                "com.samsung.android.sdk.mdx.windowslink.compatibility.Feature",
                "isVirtualDeviceStreamingSupported");
    }

    private static void hookSamsungPackageSignatureChecker(ClassLoader loader) {
        hookBooleanMethodsByName(loader,
                "com.samsung.android.sdk.mdx.windowslink.bluetoothtransport.PackageSignatureChecker",
                "isShipBuild",
                "isSignatureAllowed");
    }

    private static void hookMissingImProviderObserverBypass() {
        try {
            for (Method method : android.content.ContentResolver.class.getDeclaredMethods()) {
                if (!"registerContentObserver".equals(method.getName())
                        || method.getParameterTypes().length == 0
                        || method.getParameterTypes()[0] != Uri.class) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Uri uri = (Uri) param.args[0];
                        if (uri != null && "im".equals(uri.getAuthority())) {
                            param.setResult(null);
                            log("bypassed missing im provider observer for " + uri);
                        }
                    }
                });
                log("hooked ContentResolver." + method);
            }
        } catch (Throwable t) {
            log("missing im provider observer bypass skipped: " + t);
        }
    }

    private static void hookMissingImProviderQueryBypass() {
        try {
            for (Method method : android.content.ContentResolver.class.getDeclaredMethods()) {
                if (!"query".equals(method.getName())
                        || method.getParameterTypes().length == 0
                        || method.getParameterTypes()[0] != Uri.class) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Uri uri = (Uri) param.args[0];
                        if (uri == null || !"im".equals(uri.getAuthority())) {
                            return;
                        }

                        String[] projection = null;
                        if (param.args.length > 1 && param.args[1] instanceof String[]) {
                            projection = (String[]) param.args[1];
                        }
                        if (projection == null || projection.length == 0) {
                            projection = new String[] {"_id"};
                        }

                        param.setResult(new MatrixCursor(projection));
                        log("returned empty cursor for missing im provider query " + uri);
                    }
                });
                log("hooked ContentResolver." + method);
            }
        } catch (Throwable t) {
            log("missing im provider query bypass skipped: " + t);
        }
    }

    private static void hookCompanionDevicePermissionBypass(ClassLoader loader) {
        hookBooleanNoArgMethods(loader,
                "com.microsoft.appmanager.ext.companiondevice.ExtCompanionDevicePermissionManagerImpl",
                "isAssociated",
                "isInProximity");
        hookBooleanNoArgMethodsFalse(loader,
                "com.microsoft.appmanager.ext.companiondevice.ExtCompanionDevicePermissionManagerImpl",
                "isMediaProjectionPermanentlyGranted");
        hookBooleanNoArgMethods(loader,
                "com.microsoft.appmanager.ext.companiondevice.ExtCompanionDevicePermissionManagerImpl",
                "isCompanionDeviceAppStreamingSupported",
                "isVirtualDeviceStreamingSupported");

        try {
            Class<?> manager = Class.forName("com.microsoft.appmanager.ext.companiondevice.ExtCompanionDevicePermissionManagerImpl", false, loader);
            Class<?> associationCallback = Class.forName("com.microsoft.deviceExperiences.apps.ICompanionDeviceAssociationCallback", false, loader);
            XposedHelpers.findAndHookMethod(manager, "associate", associationCallback, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                        param.args[0].getClass().getMethod("onAssociationCreated").invoke(param.args[0]);
                    }
                    param.setResult(null);
                    log("bypassed CompanionDevicePermissionManager.associate");
                }
            });

            log("hooked companion device permission bypass");
        } catch (Throwable t) {
            log("companion device permission bypass skipped: " + t);
        }
    }

    private static void hookSamsungCompanionSdk(ClassLoader loader) {
        hookStaticBooleanMethodsWithOneArg(loader,
                "com.samsung.android.sdk.mdx.windowslink.compatibility.Feature",
                "isCompanionDeviceAppStreamingSupported");
        hookBooleanMethodsByName(loader,
                "com.samsung.android.sdk.mdx.windowslink.companiondevice.CompanionDevicePermissionManager",
                "isAssociated");
        hookBooleanMethodsByNameFalse(loader,
                "com.samsung.android.sdk.mdx.windowslink.companiondevice.CompanionDevicePermissionManager",
                "isMediaProjectionPermanentlyGranted");

        try {
            Class<?> manager = Class.forName("com.samsung.android.sdk.mdx.windowslink.companiondevice.PhoneScreenMirroringManager", false, loader);
            for (Method method : manager.getDeclaredMethods()) {
                if ("init".equals(method.getName())) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("PhoneScreenMirroringManager.init called");
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            log("PhoneScreenMirroringManager.init result=" + param.getResult() + " throwable=" + param.getThrowable());
                        }
                    });
                } else if ("createVirtualDisplay".equals(method.getName())) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("PhoneScreenMirroringManager.createVirtualDisplay called");
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            log("PhoneScreenMirroringManager.createVirtualDisplay result=" + param.getResult() + " throwable=" + param.getThrowable());
                        }
                    });
                } else if ("registerMediaProjectionCallback".equals(method.getName())) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("PhoneScreenMirroringManager.registerMediaProjectionCallback called");
                        }
                    });
                }
            }
            log("hooked Samsung PhoneScreenMirroringManager tracing");
        } catch (Throwable t) {
            log("Samsung PhoneScreenMirroringManager trace hook skipped: " + t);
        }
    }

    private static void hookMdxMediaProjectionTracing(ClassLoader loader) {
        hookAfterMethodsByName(loader,
                "com.samsung.android.mdx.windowslink.companiondevice.view.MediaProjectionActivity",
                "e");
        hookAfterMethodsByName(loader, "b1.v", "onReceive");
        hookAfterMethodsByName(loader, "b1.c", "onGranted", "onDenied");
        hookAfterMethodsByName(loader, "b1.x", "grantScreenScrapPermission", "isGranted", "isPermanentlyGranted");
        hookAfterMethodsByName(loader, "b1.u",
                "createVirtualDisplay",
                "registerMediaProjectionCallback",
                "releaseVirtualDisplay",
                "resizeVirtualDisplay",
                "unregisterMediaProjectionCallback");
        hookAfterMethodsByName(loader, "b1.i", "onTransact", "createVirtualDisplay");
        hookAfterMethodsByName(loader,
                "com.samsung.android.mdx.windowslink.companiondevice.PhoneScreenMirroringService",
                "onCreate",
                "onBind",
                "onDestroy",
                "b",
                "c");
        try {
            Class<?> handler = Class.forName("b1.p", false, loader);
            for (Method method : handler.getDeclaredMethods()) {
                String name = method.getName();
                if ("init".equals(name) || "createVirtualDisplay".equals(name) || "registerMediaProjectionCallback".equals(name)) {
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("MDX " + method + " called");
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            log("MDX " + method + " result=" + param.getResult()
                                    + " throwable=" + param.getThrowable()
                                    + " mediaProjection=" + readField(param.thisObject, "e"));
                        }
                    });
                    log("tracing MDX " + method);
                }
            }
        } catch (Throwable t) {
            log("MDX media projection trace hook skipped: " + t);
        }
    }

    private static Object readField(Object target, String name) {
        try {
            if (target == null) {
                return null;
            }
            Class<?> current = target.getClass();
            while (current != null) {
                try {
                    Field field = current.getDeclaredField(name);
                    field.setAccessible(true);
                    return field.get(target);
                } catch (NoSuchFieldException ignored) {
                    current = current.getSuperclass();
                }
            }
            return "field " + name + " unavailable";
        } catch (Throwable t) {
            return "field " + name + " unavailable: " + t;
        }
    }

    private static void writeField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Method findMethodByNameAndCount(Class<?> clazz, String name, int parameterCount) {
        Class<?> current = clazz;
        while (current != null) {
            for (Method method : current.getDeclaredMethods()) {
                if (name.equals(method.getName())
                        && method.getParameterTypes().length == parameterCount) {
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static void hookOemDeviceInfo(ClassLoader loader) {
        hookIntegerNoArgMethods(loader,
                "com.microsoft.deviceExperiences.BaseOemDeviceInfo",
                "getExtModelNameNumber", CLIENT_MODEL_GE,
                "getExtModelRevisionNumber", CLIENT_MODEL_REVISION);
        hookIntegerNoArgMethods(loader,
                "com.microsoft.appmanager.extgeneric.ExtGenericOemDeviceInfo",
                "getExtModelNameNumber", CLIENT_MODEL_GE,
                "getExtModelRevisionNumber", CLIENT_MODEL_REVISION);
        hookIntegerNoArgMethods(loader,
                "com.microsoft.appmanager.ext.OemDeviceInfoImpl",
                "getExtModelNameNumber", CLIENT_MODEL_GE,
                "getExtModelRevisionNumber", CLIENT_MODEL_REVISION);
    }

    private static void hookConnectionPayloads(ClassLoader loader) {
        try {
            Class<?> handler = Class.forName("com.microsoft.mmx.agents.ConnectionRequestHandler", false, loader);
            Class<?> context = Class.forName("android.content.Context", false, loader);
            XposedHelpers.findAndHookMethod(handler, "createDeviceAttributeBlob", context, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    forceDeviceInfoMap(param.getResult());
                }
            });
            log("hooked ConnectionRequestHandler device attribute map");
        } catch (Throwable t) {
            log("ConnectionRequestHandler device attribute hook skipped: " + t);
        }

        try {
            Class<?> handler = Class.forName("com.microsoft.mmx.agents.ConnectionRequestHandler", false, loader);
            Class<?> context = Class.forName("android.content.Context", false, loader);
            Class<?> deviceData = Class.forName("com.microsoft.mmx.agents.DeviceData", false, loader);
            XposedHelpers.findAndHookMethod(handler, "createDeviceCapabilityBlob", context, deviceData, String.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    forceCapabilityMap(param.getResult());
                }
            });
            log("hooked ConnectionRequestHandler capability map");
        } catch (Throwable t) {
            log("ConnectionRequestHandler capability hook skipped: " + t);
        }
    }

    private static void hookRemotingCapabilities(ClassLoader loader) {
        try {
            Class<?> provider = Class.forName("com.microsoft.mmx.agents.mirroring.RemotingCapabilityProvider", false, loader);
            final Class<?> capability = Class.forName("com.microsoft.mmx.agents.mirroring.RemotingCapability", false, loader);
            XposedHelpers.findAndHookMethod(provider, "getCapabilities", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    EnumSet capabilities = EnumSet.allOf(capability.asSubclass(Enum.class));
                    param.setResult(capabilities);
                    log("RemotingCapabilityProvider.getCapabilities => " + capabilities);
                }
            });
            log("hooked RemotingCapabilityProvider.getCapabilities with all capabilities");
        } catch (Throwable t) {
            log("RemotingCapabilityProvider hook skipped: " + t);
        }
    }

    private static void hookDeviceDataPermissions(ClassLoader loader) {
        try {
            Class<?> deviceData = Class.forName("com.microsoft.mmx.agents.DeviceData", false, loader);
            final Class<?> permissionTypes = Class.forName("com.microsoft.mmx.agents.PermissionTypes", false, loader);
            XposedHelpers.findAndHookMethod(deviceData, "getRegisteredTypes", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    EnumSet allTypes = EnumSet.allOf(permissionTypes.asSubclass(Enum.class));
                    param.setResult(allTypes);
                    log("DeviceData.getRegisteredTypes => " + allTypes);
                }
            });
            XposedHelpers.findAndHookMethod(deviceData, "getOverriddenStateForType", permissionTypes, boolean.class,
                    XC_MethodReplacement.returnConstant(Boolean.TRUE));
            XposedHelpers.findAndHookMethod(deviceData, "setPhoneAppsSupportedByPC", boolean.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.args[0] = Boolean.TRUE;
                    log("forced DeviceData.setPhoneAppsSupportedByPC(true)");
                }
            });
            log("hooked DeviceData permission publication");
        } catch (Throwable t) {
            log("DeviceData permission hook skipped: " + t);
        }
    }

    private static void hookScreenMirrorStrategy(ClassLoader loader) {
        try {
            final Class<?> strategyClass = Class.forName("com.microsoft.deviceExperiences.ScreenMirrorStrategy", false, loader);
            final Object defaultStrategy = Enum.valueOf((Class<Enum>) strategyClass.asSubclass(Enum.class), "DEFAULT");
            hookReturnConstantNoArg(loader,
                    "com.microsoft.appmanager.ext.appremote.ExtScreenMirrorPermissionCacheStrategyManagerImpl",
                    "getScreenMirrorStrategy",
                    defaultStrategy);
            hookReturnConstantNoArg(loader,
                    "com.microsoft.deviceExperiences.ExtGenericScreenMirrorPermissionCacheStrategyManagerImpl",
                    "getScreenMirrorStrategy",
                    defaultStrategy);
            log("hooked screen mirror strategy as DEFAULT");
        } catch (Throwable t) {
            log("screen mirror strategy hook skipped: " + t);
        }
    }

    private static void hookScreenMirrorWorkflowTracing(ClassLoader loader) {
        hookAfterMethodsByName(loader,
                "com.microsoft.mmx.screenmirroringsrc.di.PlatformWorkflowModule",
                "provideEarlyLaunchPlatformWorkflow",
                "provideNearbyPlatformWorkflow",
                "provideOrchestratorPlatformWorkflow",
                "providePermissionPlatformWorkflow");
        hookAfterMethodsByName(loader,
                "com.microsoft.mmx.screenmirroringsrc.container.PhoneScreenExecutionExecutionContainerFactory",
                "create");
    }

    private static void hookRthMediaProjectionIntentPreservation(ClassLoader loader) {
        hookBooleanNoArgMethodsFalse(loader,
                "com.microsoft.appmanager.extgeneric.appremote.RTHPermissionManagerV2",
                "supportCustomMediaProjectionDialog");

        hookPermissionPairTracing(loader,
                "com.microsoft.appmanager.extgeneric.appremote.RTHPermissionAdapter",
                "requestPermission",
                "requestScreenScrapePermission",
                "accessScreenScrapePermission");

        try {
            Class<?> callback = Class.forName(
                    "com.microsoft.appmanager.extgeneric.appremote.RTHPermissionManagerV2$requestRemoteAccessPermission$2$1",
                    false,
                    loader);
            XposedHelpers.findAndHookMethod(callback, "onRemoteAccessPermissionGranted",
                    Intent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("RTH V2 callback granted "
                                    + describeProjectionIntent((Intent) param.args[0]));
                        }
                    });
            log("tracing RTH V2 permission callback intent");
        } catch (Throwable t) {
            log("RTH V2 callback trace skipped: " + t);
        }
    }

    private static void hookPermissionPairTracing(
            ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (!methodName.equals(method.getName())) {
                        continue;
                    }
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log(method + " called args=" + describeArgs(param.args));
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            log(method + " pair=" + describePermissionPair(param.getResult())
                                    + " throwable=" + param.getThrowable());
                        }
                    });
                    log("tracing permission pair method " + method);
                }
            }
        } catch (Throwable t) {
            log("permission pair trace skipped for " + className + ": " + t);
        }
    }

    private static void hookAppManagerMediaProjectionTracing(ClassLoader loader) {
        hookAfterMethodsByName(loader,
                "com.microsoft.mmx.screenmirroringsrc.mediaprojection.MediaProjectionService",
                "makeMediaProjection",
                "makeMediaProjectionHolder",
                "registerCallback",
                "unregisterCallback",
                "releaseMediaProjectionHolder");
        hookAfterMethodsByName(loader,
                "com.microsoft.mmx.screenmirroringsrc.container.PhoneScreenExecutionContainer",
                "ensureScreenScrapePermission",
                "createVirtualDisplay",
                "initializeDevice");

        try {
            XposedHelpers.findAndHookMethod(android.media.projection.MediaProjectionManager.class,
                    "getMediaProjection", int.class, Intent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log("MediaProjectionManager.getMediaProjection resultCode="
                                    + param.args[0] + " "
                                    + describeProjectionIntent((Intent) param.args[1]));
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            log("MediaProjectionManager.getMediaProjection result="
                                    + param.getResult() + " throwable=" + param.getThrowable());
                        }
                    });
            log("tracing MediaProjectionManager.getMediaProjection in AppManager");
        } catch (Throwable t) {
            log("MediaProjectionManager trace skipped: " + t);
        }

        try {
            Class<?> mediaProjection = Class.forName(
                    "android.media.projection.MediaProjection", false, loader);
            for (Method method : mediaProjection.getDeclaredMethods()) {
                if (!"createVirtualDisplay".equals(method.getName())) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args.length >= 6) {
                            log("MediaProjection.createVirtualDisplay called name="
                                    + param.args[0]
                                    + " size=" + param.args[1] + "x" + param.args[2]
                                    + " dpi=" + param.args[3]
                                    + " flags=" + param.args[4]
                                    + " surface=" + param.args[5]);
                        } else {
                            log("MediaProjection.createVirtualDisplay called args="
                                    + describeArgs(param.args));
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        log("MediaProjection.createVirtualDisplay result="
                                + param.getResult() + " throwable=" + param.getThrowable());
                    }
                });
                log("tracing " + method);
            }
        } catch (Throwable t) {
            log("MediaProjection.createVirtualDisplay trace skipped: " + t);
        }
    }

    private static void hookScreenMirrorControlFlowTracing(ClassLoader loader) {
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.permission.PermissionWorkflowInstance",
                "startAsync",
                "stop",
                "onPermissionRequested",
                "onCheckPermissionReceived",
                "onShowPermissionReceived",
                "onLaunchSettingsReceived");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.agents.triggerscreenmirror.TriggerScreenMirrorManager",
                "startScreenMirror",
                "stopScreenMirror",
                "onPermissionGranted",
                "onPermissionDenied",
                "onAppStarted",
                "onAppStopped");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.agents.phonecommand.PhoneCommandCoordinator",
                "launchDisplay");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.ScreenMirrorService",
                "onCreate",
                "onBind",
                "onDestroy",
                "onUnbind");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.ScreenMirrorService$1",
                "startServer",
                "stopServer",
                "stop",
                "stopWithReason",
                "stopByAgentService",
                "closeContainer",
                "isConnectionActive");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirrorinterface.ScreenMirrorProvider",
                "startServer",
                "stopServer",
                "stop",
                "stopWithReason",
                "closeContainer");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.agents.NanoHandshakeProvider",
                "initializeAndStartNanoServer",
                "startServer");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.agents.NanoHandshakeProvider$startServer$serverStartCallback$1",
                "onServerStarted");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.connectionsvc.ConnectionService",
                "startServerAsync",
                "onServerStarted",
                "notifyConnectionStateChanged");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.connectionsvc.connect.ConnectionInstance",
                "startServerAsync",
                "onServerStarted",
                "onConnectionOpened",
                "onConnectionClosed",
                "notifyConnectionStateChanged",
                "getConnectionState");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.connectionsvc.connect.ServerConnectAdapter",
                "initialize",
                "startServerAsync",
                "getConnectionOpenEvent",
                "OnSetupComplete",
                "OnOpened",
                "OnClosed");
        hookPermissionMessageSendTracing(loader);
    }

    private static void hookAppRemoteChannelTracing(ClassLoader loader) {
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.appremote.ApiMediator",
                "initializeAsync",
                "initializeChannelAsync",
                "initializeObservers",
                "close");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.channeladapter.OrchestratorMessageChannelAdapter",
                "onPhoneScreenAppLaunchMessageReceived",
                "onAppLaunchMessageReceived",
                "onConfigReceived",
                "onWakeScreenReceived",
                "sendLaunchAppResult",
                "sendPhoneConfig",
                "setAppRemoteLaunchDelegate",
                "OnClosed");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.platform.channeladapter.PlatformOrchestratorMessageChannelAdapter",
                "onPhoneScreenAppLaunchMessageReceived",
                "onAppLaunchMessageReceived",
                "onConfigReceived",
                "onWakeScreenReceived",
                "sendLaunchAppResult",
                "setAppRemoteLaunchDelegate",
                "OnClosed");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.observer.appremote.PeerPackageLaunchDelegate",
                "startPhoneScreenAppLaunch",
                "startAppLaunch");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.appremote.AppLauncher",
                "launchPhoneScreenApp",
                "launchApp",
                "prelaunchCheck",
                "transferRecentTask");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.phonescreen.PhoneScreenAppsLauncher",
                "launchPhoneScreenApp");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.container.ContainerManagerBroker",
                "init",
                "supportRTH",
                "createAppInstance",
                "createAppInstanceWithOptions",
                "getRemoteSupportResult",
                "setContainerChangeListener",
                "setStartActivityInterceptedListener",
                "closeContainer",
                "closeTask");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.rthsupport.RTHContainerManagerWrapper",
                "init",
                "supportRTH",
                "createAppInstance",
                "createAppInstanceWithOptions",
                "createRemoteTaskInstance",
                "tryToStartMainDisplay",
                "onInternalContainerCreated",
                "setEarlyLaunchRTHContainerLifeCycleListener",
                "setContainerChangeListener",
                "setStartActivityInterceptedListener",
                "closeContainer",
                "closeTask");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.container.PhoneScreenExecutionContainerManager",
                "init",
                "createAppInstance",
                "createAppInstanceWithOptions",
                "setContainerChangeListener",
                "setStartActivityInterceptedListener",
                "closeContainer",
                "closeTask");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.observer.appremote.RemoteAppExecutionContainerLifecycleListener",
                "onInitialize",
                "onOpen",
                "onContainerCreated",
                "onContainerPlayed",
                "onContainerClosed",
                "onMovingToVirtualDisplayDetected",
                "onBringVirtualDisplayToForeground",
                "onPendingIntentAppReadyToLaunch");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.appremote.AppContainerFactory",
                "create",
                "setConnectionHandle");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.appremote.AppContainer",
                "initializeAsync",
                "openChannel",
                "close",
                "play",
                "pause",
                "setScreenLayout");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.appmanager.extgeneric.appremote.RTHContainerManager",
                "init",
                "createTaskInstance",
                "createVirtualDisplay",
                "createMainDisplay",
                "setOnChangedListener",
                "setEarlyLaunchRTHContainerLifeCycleListener",
                "supportRTH",
                "closeContainer",
                "closeTask");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.appmanager.extgeneric.appremote.RTHPhoneScreenContainer",
                "startMainDisplay",
                "initMediaProjection",
                "initMediaProjectionInternal",
                "initVirtualDisplay",
                "setSurface",
                "close");
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.appmanager.extgeneric.appremote.RTHContainer",
                "launch",
                "launchChecked",
                "setRemoteTaskInstance",
                "setSurface",
                "close");
        hookMessageChannelReceiveTracing(loader);
    }

    private static void hookPermissionMessageSendTracing(ClassLoader loader) {
        hookMethodsByNameWithArgsTracing(loader,
                "com.microsoft.mmx.screenmirroringsrc.permission.PermissionMessageChannelAdapter",
                "sendPermissionStatus",
                "respondCheckPermission",
                "respondShowPermission",
                "respondLaunchSettingsForPermission");
        try {
            Class<?> adapter = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.channeladapter.BaseMessageChannelAdapter",
                    false,
                    loader);
            for (Method method : adapter.getDeclaredMethods()) {
                if (!"send".equals(method.getName())
                        || method.getParameterTypes().length != 3
                        || method.getReturnType() != boolean.class) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        String scope = String.valueOf(param.args[0]);
                        String path = String.valueOf(param.args[1]);
                        if (!shouldTraceMessagePath(scope, path)) {
                            return;
                        }
                        log("BaseMessageChannelAdapter.send scope=" + scope
                                + " path=" + path
                                + " payload=" + describeObjectFields(param.args[2]));
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        String scope = String.valueOf(param.args[0]);
                        String path = String.valueOf(param.args[1]);
                        if (!shouldTraceMessagePath(scope, path)) {
                            return;
                        }
                        log("BaseMessageChannelAdapter.send result=" + param.getResult()
                                + " throwable=" + param.getThrowable());
                    }
                });
                log("tracing BaseMessageChannelAdapter.send");
                return;
            }
        } catch (Throwable t) {
            log("permission message send trace skipped: " + t);
        }
    }

    private static void hookMessageChannelReceiveTracing(ClassLoader loader) {
        try {
            Class<?> adapter = Class.forName(
                    "com.microsoft.mmx.screenmirroringsrc.channeladapter.BaseMessageChannelAdapter",
                    false,
                    loader);
            for (Method method : adapter.getDeclaredMethods()) {
                if (!"receive".equals(method.getName())
                        || method.getParameterTypes().length != 4) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        String scope = String.valueOf(param.args[0]);
                        String path = String.valueOf(param.args[1]);
                        if (!shouldTraceMessagePath(scope, path)) {
                            return;
                        }
                        Object payload = param.args[3];
                        String payloadDescription = payload instanceof byte[]
                                ? describePayloadBytes((byte[]) payload)
                                : String.valueOf(payload);
                        log("BaseMessageChannelAdapter.receive scope=" + scope
                                + " path=" + path
                                + " clazz=" + param.args[2]
                                + " payload=" + payloadDescription);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        String scope = String.valueOf(param.args[0]);
                        String path = String.valueOf(param.args[1]);
                        if (!shouldTraceMessagePath(scope, path)) {
                            return;
                        }
                        log("BaseMessageChannelAdapter.receive result="
                                + describeObjectFields(param.getResult())
                                + " throwable=" + param.getThrowable());
                    }
                });
                log("tracing BaseMessageChannelAdapter.receive");
                return;
            }
        } catch (Throwable t) {
            log("message receive trace skipped: " + t);
        }
    }

    private static boolean shouldTraceMessagePath(String scope, String path) {
        return (scope != null && (scope.contains("AppRemote") || scope.contains("Perm")))
                || (path != null && (path.contains("/mirror/")
                        || path.contains("/permission/")
                        || path.contains("/audio/")));
    }

    private static void hookMethodsByNameWithArgsTracing(
            ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (!methodName.equals(method.getName())) {
                        continue;
                    }
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            log(method + " called args=" + describeArgs(param.args));
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object result = param.getResult();
                            log(method + " result=" + describeValue(result)
                                    + " throwable=" + param.getThrowable());
                            if (result instanceof CompletableFuture) {
                                traceFutureCompletion(method.toString(), (CompletableFuture) result);
                            }
                        }
                    });
                    log("tracing " + method);
                }
            }
        } catch (Throwable t) {
            log("trace hook skipped for " + className + ": " + t);
        }
    }

    private static void traceFutureCompletion(
            final String label, CompletableFuture future) {
        try {
            future.whenComplete(new BiConsumer<Object, Throwable>() {
                @Override
                public void accept(Object result, Throwable throwable) {
                    log(label + " completed result=" + describeValue(result)
                            + " throwable=" + throwable);
                }
            });
        } catch (Throwable t) {
            log(label + " future trace failed: " + t);
        }
    }

    private static String describeArgs(Object[] args) {
        if (args == null) {
            return "[]";
        }
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            Object arg = args[i];
            if (arg instanceof Intent) {
                builder.append(describeProjectionIntent((Intent) arg));
            } else if (arg instanceof byte[]) {
                builder.append(describePayloadBytes((byte[]) arg));
            } else {
                builder.append(describeValue(arg));
            }
        }
        builder.append(']');
        return builder.toString();
    }

    private static String describeValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof byte[]) {
            return "byte[" + ((byte[]) value).length + "]";
        }
        String className = value.getClass().getName();
        String rendered = String.valueOf(value);
        if (value instanceof String) {
            if (rendered.length() > 160) {
                return "String(length=" + rendered.length() + ")";
            }
            return rendered;
        }
        if ("org.json.JSONObject".equals(className)
                || "org.json.JSONArray".equals(className)) {
            return value.getClass().getSimpleName()
                    + "(length=" + rendered.length() + ")";
        }
        if (rendered.length() > 240) {
            return value.getClass().getSimpleName()
                    + "(length=" + rendered.length() + ")";
        }
        return rendered;
    }

    private static String describePermissionPair(Object pair) {
        if (pair == null) {
            return "null";
        }
        try {
            Method component1 = pair.getClass().getMethod("component1");
            Method component2 = pair.getClass().getMethod("component2");
            Object status = component1.invoke(pair);
            Object intent = component2.invoke(pair);
            return "status=" + status
                    + " intent=" + (intent instanceof Intent
                    ? describeProjectionIntent((Intent) intent)
                    : String.valueOf(intent));
        } catch (Throwable t) {
            return String.valueOf(pair) + " describe failed: " + t;
        }
    }

    private static String describeProjectionIntent(Intent intent) {
        if (intent == null) {
            return "intent=null";
        }
        Bundle extras = intent.getExtras();
        return "intent{granted="
                + intent.getBooleanExtra("EXTRA_APP_REMOTE_PERMISSION_GRANTED", false)
                + ", fallback="
                + intent.getBooleanExtra("EXTRA_APP_REMOTE_PERMISSION_FALLBACK", false)
                + ", hasBinder=" + hasMediaProjectionBinder(intent)
                + ", extras=" + (extras == null ? "null" : extras.keySet())
                + "}";
    }

    private static String describeObjectFields(Object object) {
        if (object == null) {
            return "null";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(object.getClass().getName()).append('{');
        Field[] fields = object.getClass().getDeclaredFields();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            Field field = fields[i];
            try {
                field.setAccessible(true);
                builder.append(field.getName()).append('=').append(field.get(object));
            } catch (Throwable t) {
                builder.append(field.getName()).append("=<").append(t.getClass().getSimpleName()).append('>');
            }
        }
        builder.append('}');
        return builder.toString();
    }

    private static String describePayloadBytes(byte[] payload) {
        if (payload == null) {
            return "null";
        }
        int max = Math.min(payload.length, 240);
        String text;
        try {
            text = new String(payload, 0, max);
        } catch (Throwable t) {
            text = "<decode failed " + t + ">";
        }
        if (payload.length > max) {
            text += "...";
        }
        return "bytes{len=" + payload.length + ", text=" + text + "}";
    }

    private static void forceDeviceInfoMap(Object result) {
        if (!(result instanceof Map)) {
            return;
        }
        Map map = (Map) result;
        map.put("clientModelName", Integer.valueOf(CLIENT_MODEL_GE));
        map.put("clientModelRevision", Integer.valueOf(CLIENT_MODEL_REVISION));
        map.put("yppCapabilities", Integer.valueOf(127));
        log("device attribute map => " + map);
    }

    private static void forceCapabilityMap(Object result) {
        if (!(result instanceof Map)) {
            return;
        }
        Map map = (Map) result;
        map.put("deviceCapabilityNegotiation", Integer.valueOf(DEVICE_CAPABILITY_NEGOTIATION));
        map.put("inputInjectorAvailable", Boolean.TRUE);
        map.put("blackScreenAvailable", Boolean.TRUE);
        map.put("yppCapabilities", Integer.valueOf(127));
        map.put("registeredPermissionTypes", Integer.valueOf(0x7fffffff));
        log("device capability map => " + map);
    }

    private static void hookBooleanNoArgMethods(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName())
                            && method.getParameterTypes().length == 0
                            && method.getReturnType() == boolean.class) {
                        hookReturnTrue(method);
                    }
                }
            }
        } catch (Throwable t) {
            log("class hook skipped for " + className + ": " + t);
        }
    }

    private static void hookBooleanNoArgMethodsFalse(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName())
                            && method.getParameterTypes().length == 0
                            && method.getReturnType() == boolean.class) {
                        hookReturnFalse(method);
                    }
                }
            }
        } catch (Throwable t) {
            log("false class hook skipped for " + className + ": " + t);
        }
    }

    private static void hookIntegerNoArgMethods(ClassLoader loader, String className, Object... methodNamesAndValues) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (int i = 0; i + 1 < methodNamesAndValues.length; i += 2) {
                String methodName = (String) methodNamesAndValues[i];
                Integer value = Integer.valueOf((Integer) methodNamesAndValues[i + 1]);
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName())
                            && method.getParameterTypes().length == 0
                            && method.getReturnType() == int.class) {
                        hookReturnInt(method, value);
                    }
                }
            }
        } catch (Throwable t) {
            log("integer class hook skipped for " + className + ": " + t);
        }
    }

    private static void hookStaticBooleanMethodsWithOneArg(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName())
                            && method.getParameterTypes().length == 1
                            && method.getReturnType() == boolean.class) {
                        hookReturnTrue(method);
                    }
                }
            }
        } catch (Throwable t) {
            log("static feature hook skipped for " + className + ": " + t);
        }
    }

    private static void hookStaticBooleanMethodsWithOneArgFalse(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName())
                            && method.getParameterTypes().length == 1
                            && method.getReturnType() == boolean.class) {
                        hookReturnFalse(method);
                    }
                }
            }
        } catch (Throwable t) {
            log("static false feature hook skipped for " + className + ": " + t);
        }
    }

    private static void hookBooleanMethodsByName(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName()) && method.getReturnType() == boolean.class) {
                        hookReturnTrue(method);
                    }
                }
            }
        } catch (Throwable t) {
            log("boolean method hook skipped for " + className + ": " + t);
        }
    }

    private static void hookBooleanMethodsByNameFalse(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName()) && method.getReturnType() == boolean.class) {
                        hookReturnFalse(method);
                    }
                }
            }
        } catch (Throwable t) {
            log("false boolean method hook skipped for " + className + ": " + t);
        }
    }

    private static void hookReturnConstantNoArg(ClassLoader loader, String className, String methodName, Object value) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (Method method : clazz.getDeclaredMethods()) {
                if (methodName.equals(method.getName()) && method.getParameterTypes().length == 0) {
                    XposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(value));
                    log("hooked " + method + " => " + value);
                }
            }
        } catch (Throwable t) {
            log("constant method hook skipped for " + className + "." + methodName + ": " + t);
        }
    }

    private static void hookAfterMethodsByName(ClassLoader loader, String className, String... methodNames) {
        try {
            Class<?> clazz = Class.forName(className, false, loader);
            for (String methodName : methodNames) {
                for (Method method : clazz.getDeclaredMethods()) {
                    if (methodName.equals(method.getName())) {
                        XposedBridge.hookMethod(method, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                Object result = param.getResult();
                                log(method + " result=" + result + " throwable=" + param.getThrowable());
                            }
                        });
                        log("tracing " + method);
                    }
                }
            }
        } catch (Throwable t) {
            log("trace hook skipped for " + className + ": " + t);
        }
    }

    private static void hookReturnTrue(Member member) {
        try {
            XposedBridge.hookMethod(member, XC_MethodReplacement.returnConstant(Boolean.TRUE));
            log("hooked " + member);
        } catch (Throwable t) {
            log("method hook failed for " + member + ": " + t);
        }
    }

    private static void hookReturnFalse(Member member) {
        try {
            XposedBridge.hookMethod(member, XC_MethodReplacement.returnConstant(Boolean.FALSE));
            log("hooked " + member + " => false");
        } catch (Throwable t) {
            log("false method hook failed for " + member + ": " + t);
        }
    }

    private static void hookReturnInt(Member member, Integer value) {
        try {
            XposedBridge.hookMethod(member, XC_MethodReplacement.returnConstant(value));
            log("hooked " + member + " => " + value);
        } catch (Throwable t) {
            log("integer method hook failed for " + member + ": " + t);
        }
    }

    private static void spoofBuildForTargetOnly() {
        setBuildString("MANUFACTURER", "samsung");
        setBuildString("BRAND", "samsung");
    }

    private static void setBuildString(String fieldName, String value) {
        try {
            Field field = Build.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(null, value);
        } catch (Throwable t) {
            log("Build." + fieldName + " spoof skipped: " + t);
        }
    }

    private static void log(String message) {
        XposedBridge.log(message);
    }
}
