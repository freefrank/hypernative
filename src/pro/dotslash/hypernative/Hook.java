package pro.dotslash.hypernative;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Restores native Android behaviour on HyperOS (CN):
 * - DocumentsUI file picker instead of Xiaomi File Manager,
 * - third-party passkey / credential providers (replacement for HyperPasskey).
 */
public class Hook implements IXposedHookLoadPackage {
    static final String TAG = "HyperNative";
    static final String SELF = "pro.dotslash.hypernative";

    static final String GMS_CHOOSER = "com.google.android.gms/.identitycredentials.ui.CredentialChooserActivity";
    static final String GMS_HYBRID = "com.google.android.gms/.auth.api.credentials.credman.service.RemoteService";
    static final Set<String> PROVIDER_KEYS = new HashSet<>(Arrays.asList(
            "autofill_service", "credential_service", "credential_service_primary"));

    static XSharedPreferences sPrefs;

    static boolean on(String key) {
        try {
            if (sPrefs == null) {
                sPrefs = new XSharedPreferences(SELF, Prefs.FILE);
            }
            if (sPrefs.hasFileChanged()) sPrefs.reload();
            return sPrefs.getBoolean(key, true);
        } catch (Throwable t) {
            return true; // default: everything enabled
        }
    }

    static void log(String msg) {
        Log.i(TAG, msg);
    }

    static void warn(String msg, Throwable t) {
        Log.w(TAG, msg, t);
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        String pkg = lp.packageName;
        ClassLoader cl = lp.classLoader;
        boolean systemServer = "android".equals(lp.processName) || "system".equals(lp.processName);
        if (systemServer) log("system_server: load " + pkg);
        if ("android".equals(pkg) && systemServer) {
            hookSystemServer(cl);
        } else if ("com.android.settings".equals(pkg)) {
            hookSettings(cl);
        } else if ("com.miui.securitycenter".equals(pkg)) {
            hookSecurityCenter(cl, lp.processName);
        } else if ("com.xiaomi.scanner".equals(pkg)) {
            hookScanner(cl);
        } else if ("com.android.providers.settings".equals(pkg)) {
            hookSettingsProvider(cl);
        }
    }

    // ---------------------------------------------------------------- system_server

    static void hookSystemServer(ClassLoader cl) {
        // File picker: ActivityTaskManagerServiceImpl.mayReferToFileExplore rewrites OPEN_DOCUMENT
        // to hyper.intent.action.OPEN_DOCUMENT in com.android.fileexplorer.
        try {
            Class<?> atms = XposedHelpers.findClass("com.android.server.wm.ActivityTaskManagerServiceImpl", cl);
            XposedBridge.hookAllMethods(atms, "mayReferToFileExplore", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (on(Prefs.NATIVE_PICKER) && p.args.length > 0 && p.args[0] instanceof Intent) {
                        p.setResult(p.args[0]);
                    }
                }
            });
            log("system: file picker hook installed");
        } catch (Throwable t) {
            warn("system: file picker hook failed", t);
        }

        // Credential chooser UI: use Google's (Xiaomi leaves the OEM component empty on CN builds).
        try {
            Class<?> factory = XposedHelpers.findClass("android.credentials.selection.IntentFactory", cl);
            XposedBridge.hookAllMethods(factory, "getOemOverrideComponentName", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!on(Prefs.GMS_CHOOSER) || p.args.length < 2 || !(p.args[0] instanceof Context)) return;
                    try {
                        ComponentName cn = ComponentName.unflattenFromString(GMS_CHOOSER);
                        if (!isUsable((Context) p.args[0], cn)) return;
                        Object builder = p.args[1];
                        XposedHelpers.callMethod(builder, "setOemUiPackageName", cn.getPackageName());
                        Class<?> status = XposedHelpers.findClass(
                                "android.credentials.selection.IntentCreationResult$OemUiUsageStatus", cl);
                        XposedHelpers.callMethod(builder, "setOemUiUsageStatus",
                                XposedHelpers.getStaticObjectField(status, "SUCCESS"));
                        p.setResult(cn);
                    } catch (Throwable t) {
                        warn("system: OEM chooser override failed", t);
                    }
                }
            });
            log("system: credential chooser hook installed");
        } catch (Throwable t) {
            warn("system: credential chooser hook failed", t);
        }

        // Hybrid (cross-device) passkeys: Xiaomi points config to com.miui.passwords.
        try {
            Class<?> session = XposedHelpers.findClass("com.android.server.credentials.RequestSession", cl);
            final Field hybrid = XposedHelpers.findField(session, "mHybridService");
            XposedBridge.hookAllConstructors(session, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!on(Prefs.GMS_HYBRID)) return;
                    try {
                        hybrid.set(p.thisObject, GMS_HYBRID);
                    } catch (Throwable t) {
                        warn("system: set mHybridService failed", t);
                    }
                }
            });
            log("system: hybrid service hook installed");
        } catch (Throwable t) {
            warn("system: hybrid service hook failed", t);
        }
    }

    static boolean isUsable(Context ctx, ComponentName cn) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ActivityInfo ai = pm.getActivityInfo(cn, PackageManager.MATCH_SYSTEM_ONLY);
            int state = pm.getComponentEnabledSetting(cn);
            boolean enabled = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && ai.enabled);
            return enabled && ai.exported;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- Settings

    static final ReentrantLock SPOOF_LOCK = new ReentrantLock(true);
    static final ThreadLocal<int[]> SPOOF_DEPTH = new ThreadLocal<int[]>() {
        @Override
        protected int[] initialValue() {
            return new int[1];
        }
    };
    static Field sIntlField;
    static boolean sIntlOriginal;
    static Object sUnsafe;
    static long sIntlOffset;

    static void setIntl(boolean value) {
        XposedHelpers.callMethod(sUnsafe, "putBoolean",
                new Class<?>[]{Object.class, long.class, boolean.class},
                sIntlField.getDeclaringClass(), sIntlOffset, value);
    }

    /** Temporarily reports miui.os.Build.IS_INTERNATIONAL_BUILD = true while the hooked method runs. */
    static final XC_MethodHook INTL_SPOOF = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam p) {
            if (sIntlField == null || !on(Prefs.SETTINGS_PROVIDERS)) return;
            SPOOF_LOCK.lock();
            int[] depth = SPOOF_DEPTH.get();
            try {
                if (depth[0]++ == 0) {
                    setIntl(true);
                }
            } catch (Throwable t) {
                warn("settings: spoof failed", t);
            }
            p.setObjectExtra("hn_spoof", Boolean.TRUE);
        }

        @Override
        protected void afterHookedMethod(MethodHookParam p) {
            if (p.getObjectExtra("hn_spoof") == null) return;
            int[] depth = SPOOF_DEPTH.get();
            try {
                if (--depth[0] == 0) setIntl(sIntlOriginal);
            } catch (Throwable t) {
                warn("settings: restore failed", t);
            } finally {
                SPOOF_LOCK.unlock();
            }
        }
    };

    static void hookSettings(ClassLoader cl) {
        try {
            sIntlField = XposedHelpers.findField(XposedHelpers.findClass("miui.os.Build", cl), "IS_INTERNATIONAL_BUILD");
            // ART refuses Field.set on static final fields: write the static slot with Unsafe instead.
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            sUnsafe = XposedHelpers.getStaticObjectField(unsafeClass, "theUnsafe");
            sIntlOffset = XposedHelpers.getIntField(sIntlField, "offset");
            sIntlOriginal = sIntlField.getBoolean(null);
            log("settings: IS_INTERNATIONAL_BUILD=" + sIntlOriginal + " offset=" + sIntlOffset);
        } catch (Throwable t) {
            warn("settings: miui.os.Build.IS_INTERNATIONAL_BUILD not found", t);
            return;
        }
        String base = "com.android.settings.applications.credentials.";
        // Provider list: CN build filters to Xiaomi's whitelist.
        hookAll(cl, base + "DefaultCombinedPreferenceController", "getCombinedProviderInfos");
        // Picking a provider: CN build replaces the choice with Xiaomi's provider.
        hookAll(cl, base + "DefaultCombinedPicker", "setDefaultKey");
        // Gear / left side of a provider row: CN build refuses to open the provider's settings.
        try {
            Class<?> listener = XposedHelpers.findClass(
                    base + "CredentialManagerPreferenceController$CombiPreference$OnCombiPreferenceClickListener", cl);
            int n = 0;
            for (int i = 1; i < 30; i++) {
                Class<?> c = XposedHelpers.findClassIfExists(base + "CredentialManagerPreferenceController$" + i, cl);
                if (c == null || !listener.isAssignableFrom(c)) continue;
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals("onLeftSideClicked")) {
                        XposedBridge.hookMethod(m, INTL_SPOOF);
                        n++;
                    }
                }
            }
            log("settings: onLeftSideClicked hooks=" + n);
        } catch (Throwable t) {
            warn("settings: onLeftSideClicked hook failed", t);
        }
    }

    static void hookAll(ClassLoader cl, String cls, String method) {
        try {
            int n = XposedBridge.hookAllMethods(XposedHelpers.findClass(cls, cl), method, INTL_SPOOF).size();
            log("settings: " + cls.substring(cls.lastIndexOf('.') + 1) + "." + method + " hooks=" + n);
        } catch (Throwable t) {
            warn("settings: hook " + cls + "." + method + " failed", t);
        }
    }

    // ---------------------------------------------------------------- Security Center

    static void hookSecurityCenter(ClassLoader cl, String process) {
        XC_MethodHook guard = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (p.args.length < 3 || !PROVIDER_KEYS.contains(String.valueOf(p.args[1]))) return;
                if (!on(Prefs.BLOCK_SC_RESET)) return;
                log("securitycenter: blocked " + p.args[1] + "=" + p.args[2]);
                p.setResult(Boolean.TRUE);
            }
        };
        try {
            Class<?> secure = android.provider.Settings.Secure.class;
            int n = XposedBridge.hookAllMethods(secure, "putString", guard).size()
                    + XposedBridge.hookAllMethods(secure, "putStringForUser", guard).size();
            log("securitycenter(" + process + "): provider reset guard hooks=" + n);
        } catch (Throwable t) {
            warn("securitycenter: hook failed", t);
        }
    }

    // ---------------------------------------------------------------- SettingsProvider (system_server)

    /** Let the module UI read the hidden credential_service* keys to show the current provider. */
    static void hookSettingsProvider(ClassLoader cl) {
        Class<?> provider = XposedHelpers.findClassIfExists("com.android.providers.settings.SettingsProvider", cl);
        if (provider == null) {
            log("settingsprovider: class not found");
            return;
        }
        // enforceSettingReadable is private and gets inlined into its AOT-compiled callers, so hooking
        // it has no effect. Instead, run HyperNative's own GET_secure calls for these keys as system.
        int n = XposedBridge.hookAllMethods(provider, "call", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (p.args.length != 3 || !"GET_secure".equals(p.args[0])
                        || !PROVIDER_KEYS.contains(String.valueOf(p.args[1]))) return;
                try {
                    if (SELF.equals(XposedHelpers.callMethod(p.thisObject, "getCallingPackage"))) {
                        p.setObjectExtra("token", android.os.Binder.clearCallingIdentity());
                    }
                } catch (Throwable ignored) {
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                Object token = p.getObjectExtra("token");
                if (token != null) android.os.Binder.restoreCallingIdentity((Long) token);
            }
        }).size();
        log("settingsprovider: readable hook=" + n);
    }

    // ---------------------------------------------------------------- Scanner

    static void hookScanner(ClassLoader cl) {
        Class<?> bean = XposedHelpers.findClassIfExists("com.xiaomi.scanner.module.code.utils.bean.MiFiDoBean", cl);
        if (bean == null) {
            log("scanner: MiFiDoBean not found");
            return;
        }
        XposedBridge.hookAllMethods(bean, "getAppPackageName", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (on(Prefs.SCANNER_FIDO)) p.setResult("");
            }
        });
        log("scanner: FIDO hook installed");
    }
}
