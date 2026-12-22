package com.s23.enhancements;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

/**
 * Adds Soft reboot, Recovery, and Download mode entries to One UI's GlobalActions power menu
 * by hooking {@code SamsungGlobalActionsPresenter#createDefaultActions()}.
 */
public final class ExtendedPowerMenuHook {

    private static final String TAG = "S23Enhancer";
    public static final String PREF = PrefKeys.SYSTEM_EXTENDED_POWER_MENU;

    private static final String PRESENTER_CLASS =
            "com.samsung.android.globalactions.presentation.SamsungGlobalActionsPresenter";
    private static final String VIEW_MODEL_CLASS =
            "com.samsung.android.globalactions.presentation.viewmodel.ActionViewModel";
    private static final String ACTION_INFO_CLASS =
            "com.samsung.android.globalactions.presentation.viewmodel.ActionInfo";
    private static final String VIEW_TYPE_CLASS =
            "com.samsung.android.globalactions.presentation.viewmodel.ViewType";
    private static final String TOGGLE_STATE_CLASS =
            "com.samsung.android.globalactions.presentation.viewmodel.ActionViewModel$ToggleState";
    private static final String RESOURCE_TYPE_CLASS =
            "com.samsung.android.globalactions.presentation.view.ResourceType";

    private static volatile boolean sInstalled;

    private ExtendedPowerMenuHook() {
    }

    public static synchronized void install(HookEntry entry, ClassLoader cl) {
        if (sInstalled || entry == null || cl == null) return;
        sInstalled = true;
        try {
            Class<?> presenterCls = cl.loadClass(PRESENTER_CLASS);
            int hooked = 0;
            for (Method m : presenterCls.getDeclaredMethods()) {
                if (!"createDefaultActions".equals(m.getName()) || m.getParameterCount() != 0) {
                    continue;
                }
                entry.hook(m).intercept(chain -> {
                    Object res = chain.proceed();
                    try {
                        if (entry.isPref(PREF, false)) {
                            addExtendedActions(chain.getThisObject(), cl, entry.appContext());
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "ExtendedPowerMenuHook add error: " + t.getMessage());
                    }
                    return res;
                });
                hooked++;
            }
            Log.i(TAG, "Hooked SamsungGlobalActionsPresenter#createDefaultActions (" + hooked + ")");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook SamsungGlobalActionsPresenter: " + t.getMessage());
        }
    }

    private static void addExtendedActions(Object presenter, ClassLoader cl, Context ctx)
            throws Throwable {
        if (presenter == null) return;

        Class<?> viewModelCls = cl.loadClass(VIEW_MODEL_CLASS);
        Class<?> actionInfoCls = cl.loadClass(ACTION_INFO_CLASS);
        @SuppressWarnings("unchecked")
        Class<? extends Enum> viewTypeCls = (Class<? extends Enum>) cl.loadClass(VIEW_TYPE_CLASS);
        @SuppressWarnings("unchecked")
        Class<? extends Enum> toggleStateCls = (Class<? extends Enum>) cl.loadClass(TOGGLE_STATE_CLASS);

        int restartIcon = findRestartIcon(presenter);
        if (restartIcon <= 0) {
            restartIcon = resolveResource(presenter, cl, "DRAWABLE_RESTART");
        }
        if (restartIcon <= 0) {
            restartIcon = android.R.drawable.ic_menu_rotate;
        }
        int recoveryIcon = resolveResource(presenter, cl, "DRAWABLE_SAFEMODE");
        if (recoveryIcon <= 0) recoveryIcon = restartIcon;
        int downloadIcon = resolveResource(presenter, cl, "DRAWABLE_DATAMODE");
        if (downloadIcon <= 0) downloadIcon = restartIcon;

        boolean isCzech = HookEntry.isCzech(ctx);
        Object toggleOff = Enum.valueOf(toggleStateCls, "off");

        Object softReboot = createActionProxy(
                presenter, viewModelCls, actionInfoCls, toggleOff, ctx,
                "s23_soft_reboot",
                "Soft reboot",
                isCzech ? "Klepnutím znovu provedete Soft reboot."
                        : "Tap again to soft reboot your phone.",
                restartIcon,
                Enum.valueOf(viewTypeCls, "CENTER_ICON_6P_VIEW"),
                PowerMenuActionReceiver.CMD_SOFT_REBOOT);

        Object recovery = createActionProxy(
                presenter, viewModelCls, actionInfoCls, toggleOff, ctx,
                "s23_recovery",
                "Recovery",
                isCzech ? "Klepnutím znovu restartujete do Recovery."
                        : "Tap again to restart into Recovery.",
                recoveryIcon,
                Enum.valueOf(viewTypeCls, "CENTER_ICON_7P_VIEW"),
                PowerMenuActionReceiver.CMD_RECOVERY);

        Object download = createActionProxy(
                presenter, viewModelCls, actionInfoCls, toggleOff, ctx,
                "s23_download",
                "Download mode",
                isCzech ? "Klepnutím znovu restartujete do Download mode."
                        : "Tap again to restart into Download mode.",
                downloadIcon,
                Enum.valueOf(viewTypeCls, "CENTER_ICON_8P_VIEW"),
                PowerMenuActionReceiver.CMD_DOWNLOAD);

        Method addAction = presenter.getClass().getMethod("addAction", viewModelCls);
        if (!hasAction(presenter, "s23_soft_reboot")) addAction.invoke(presenter, softReboot);
        if (!hasAction(presenter, "s23_recovery")) addAction.invoke(presenter, recovery);
        if (!hasAction(presenter, "s23_download")) addAction.invoke(presenter, download);
    }

    private static boolean hasAction(Object presenter, String actionName) {
        try {
            Field f = presenter.getClass().getDeclaredField("mActions");
            f.setAccessible(true);
            Object val = f.get(presenter);
            if (!(val instanceof List<?>)) return false;
            for (Object vm : (List<?>) val) {
                if (vm == null) continue;
                Object info = vm.getClass().getMethod("getActionInfo").invoke(vm);
                if (info == null) continue;
                Object name = info.getClass().getMethod("getName").invoke(info);
                if (actionName.equals(name)) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Object createActionProxy(
            Object presenter,
            Class<?> viewModelCls,
            Class<?> actionInfoCls,
            Object toggleOff,
            Context ctx,
            String name,
            String label,
            String description,
            int iconResId,
            Object viewType,
            String cmd) throws Throwable {
        Object info = actionInfoCls.getConstructor().newInstance();
        actionInfoCls.getMethod("setName", String.class).invoke(info, name);
        actionInfoCls.getMethod("setLabel", String.class).invoke(info, label);
        actionInfoCls.getMethod("setDescription", String.class).invoke(info, description);
        actionInfoCls.getMethod("setIcon", int.class).invoke(info, iconResId);
        actionInfoCls.getMethod("setViewType", viewType.getClass()).invoke(info, viewType);

        final Object[] infoHolder = {info};
        return Proxy.newProxyInstance(
                viewModelCls.getClassLoader(),
                new Class<?>[]{viewModelCls},
                (proxy, method, args) -> {
                    String m = method.getName();
                    switch (m) {
                        case "getActionInfo":
                            return infoHolder[0];
                        case "setActionInfo":
                            if (args != null && args.length == 1) infoHolder[0] = args[0];
                            return null;
                        case "showBeforeProvisioning":
                        case "isAvailableShow":
                            return Boolean.TRUE;
                        case "getState":
                            return toggleOff;
                        case "onPress":
                            boolean confirming = Boolean.TRUE.equals(
                                    presenter.getClass().getMethod("isActionConfirming").invoke(presenter));
                            if (!confirming) {
                                presenter.getClass().getMethod("confirmAction", viewModelCls)
                                        .invoke(presenter, proxy);
                            } else {
                                presenter.getClass().getMethod("dismissDialog", boolean.class)
                                        .invoke(presenter, Boolean.FALSE);
                                dispatchPowerAction(ctx, cmd);
                            }
                            return null;
                        case "onPressSecureConfirm":
                            presenter.getClass().getMethod("dismissDialog", boolean.class)
                                    .invoke(presenter, Boolean.FALSE);
                            dispatchPowerAction(ctx, cmd);
                            return null;
                        case "equals":
                            return args != null && args.length == 1 && proxy == args[0];
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "toString":
                            return "ExtendedPowerMenuAction(" + name + ")";
                        default:
                            Class<?> ret = method.getReturnType();
                            if (ret == boolean.class) return Boolean.FALSE;
                            if (ret == int.class) return 0;
                            if (ret == long.class) return 0L;
                            return null;
                    }
                });
    }

    private static void dispatchPowerAction(Context ctx, String cmd) {
        if (ctx == null) {
            Log.w(TAG, "ExtendedPowerMenuHook: null context for " + cmd);
            return;
        }
        // Authenticated path: a provider call from this (system_uid) process. The provider
        // re-checks the calling UID and validates the action before executing anything,
        // so no exported component can trigger a reboot.
        new Thread(() -> {
            try {
                Bundle extras = new Bundle();
                extras.putString(LocalSummaryProvider.ARG_ACTION, cmd);
                Bundle res = ctx.getContentResolver().call(
                        LocalSummaryProvider.URI, LocalSummaryProvider.METHOD_POWER_MENU,
                        null, extras);
                if (res == null || !res.getBoolean(LocalSummaryProvider.RES_OK, false)) {
                    Log.w(TAG, "ExtendedPowerMenuHook dispatch rejected for " + cmd);
                }
            } catch (Throwable t) {
                Log.w(TAG, "ExtendedPowerMenuHook dispatch failed: " + t.getMessage());
            }
        }, "s23enh-power-dispatch").start();
    }

    private static int findRestartIcon(Object presenter) {
        try {
            Field f = presenter.getClass().getDeclaredField("mActions");
            f.setAccessible(true);
            Object val = f.get(presenter);
            if (!(val instanceof List<?>)) return -1;
            for (Object vm : (List<?>) val) {
                if (vm == null) continue;
                Object info = vm.getClass().getMethod("getActionInfo").invoke(vm);
                if (info == null) continue;
                Object name = info.getClass().getMethod("getName").invoke(info);
                if ("restart".equals(name)) {
                    Object icon = info.getClass().getMethod("getIcon").invoke(info);
                    if (icon instanceof Integer && (Integer) icon > 0) {
                        return (Integer) icon;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    @SuppressWarnings("unchecked")
    private static int resolveResource(Object presenter, ClassLoader cl, String enumName) {
        try {
            Field vmFactoryField = presenter.getClass().getDeclaredField("mViewModelFactory");
            vmFactoryField.setAccessible(true);
            Object vmFactory = vmFactoryField.get(presenter);
            if (vmFactory == null) return -1;

            Field resFactoryField = vmFactory.getClass().getDeclaredField("mResourceFactory");
            resFactoryField.setAccessible(true);
            Object resFactory = resFactoryField.get(vmFactory);
            if (resFactory == null) return -1;

            Class<? extends Enum> resTypeCls = (Class<? extends Enum>) cl.loadClass(RESOURCE_TYPE_CLASS);
            Object enumVal = Enum.valueOf(resTypeCls, enumName);
            Method getMethod = resFactory.getClass().getMethod("get", resTypeCls);
            Object out = getMethod.invoke(resFactory, enumVal);
            return out instanceof Integer ? (Integer) out : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }
}
