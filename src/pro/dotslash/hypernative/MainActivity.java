package pro.dotslash.hypernative;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.DataOutputStream;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private boolean moduleActive;
    private TextView status;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle state) {
        setTheme(android.R.style.Theme_DeviceDefault_DayNight);
        super.onCreate(state);
        prefs = openPrefs();

        if ("test_picker".equals(getIntent().getStringExtra("action"))) {
            testPicker();
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        setContentView(scroll);

        status = text("", 14);

        header("文件选择器");
        toggle(Prefs.NATIVE_PICKER, "使用原生文件选择器",
                "打开文件时不再跳转到小米文件管理，使用 Android DocumentsUI。需要重启手机。");
        button("测试文件选择器", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testPicker();
            }
        });

        header("密码与通行密钥");
        button("打开 密码和账号（选择密码管理器）", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PasswordsActivity.open(MainActivity.this);
            }
        });
        button("把“密码和账号”添加到桌面", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pinPasswordsShortcut();
            }
        });
        button("打开当前首选密码管理器", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPrimaryProvider();
            }
        });
        toggle(Prefs.SETTINGS_PROVIDERS, "设置中显示全部提供方",
                "让“密码和账号”列出所有第三方 passkey 提供方，可设为首选并打开其设置。");
        toggle(Prefs.BLOCK_SC_RESET, "阻止手机管家重置为小米",
                "手机管家启动时会把默认自动填充 / passkey 提供方改回小米密码管理。");
        toggle(Prefs.GMS_CHOOSER, "使用 Google 凭据选择界面",
                "登录时弹出的 passkey / 密码选择框使用 Google Play 服务提供的界面。需要重启手机。");
        toggle(Prefs.GMS_HYBRID, "跨设备 passkey 使用 Google 服务",
                "扫码在其他设备上使用本机 passkey（hybrid）。小米默认指向小米密码管理。需要重启手机。");
        toggle(Prefs.SCANNER_FIDO, "扫一扫不拦截 passkey 二维码",
                "FIDO 二维码交给系统处理，而不是跳转小米应用。");

        header("生效");
        button("重启设置 / 手机管家 / 扫一扫（需要 root）", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restartApps();
            }
        });
        text("作用域：系统框架、设置、手机管家、扫一扫、设置存储。系统框架相关选项需要重启手机。", 13);

        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (status != null) refreshStatus();
    }

    @SuppressWarnings("deprecation")
    private SharedPreferences openPrefs() {
        try {
            // LSPosed redirects world-readable prefs so hooked processes can read them.
            SharedPreferences p = getSharedPreferences(Prefs.FILE, Context.MODE_WORLD_READABLE);
            moduleActive = true;
            return p;
        } catch (SecurityException e) {
            moduleActive = false;
            return getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE);
        }
    }

    private void refreshStatus() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder sb = new StringBuilder();
                sb.append(moduleActive ? "模块已激活" : "模块未激活：请在 LSPosed 中启用并勾选作用域").append('\n');
                sb.append("首选 passkey：").append(label(secure("credential_service_primary"))).append('\n');
                sb.append("自动填充：").append(label(secure("autofill_service"))).append('\n');
                sb.append("小米文件管理：").append(installed("com.android.fileexplorer") ? "已安装" : "未安装");
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(sb);
                    }
                });
            }
        }).start();
    }

    private String secure(String key) {
        // Hidden keys (credential_service*) are unreadable for apps since Android 12; the module's
        // SettingsProvider hook lets this app read them (active after a reboot). Root is a fallback.
        try {
            String v = Settings.Secure.getString(getContentResolver(), key);
            if (v != null && !v.isEmpty()) return v;
        } catch (SecurityException ignored) {
        }
        try {
            // Settings.Secure.getString refuses hidden keys client-side before asking the provider,
            // so call the provider directly; the SettingsProvider hook answers for this app only.
            Bundle b = getContentResolver().call(Settings.Secure.CONTENT_URI, "GET_secure", key, null);
            if (b != null) {
                String v = b.getString("value");
                return v == null ? "" : v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "settings get secure " + key});
            java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            String v = in.readLine();
            p.waitFor();
            if (v != null && !v.isEmpty() && !v.equals("null")) return v;
        } catch (Throwable ignored) {
        }
        return UNKNOWN;
    }

    private static final String UNKNOWN = "\u0000unknown";

    private String label(String flat) {
        if (UNKNOWN.equals(flat)) return "无法读取（重启手机后由模块放行）";
        if (flat == null || flat.isEmpty()) return "无";
        String first = flat.split(":")[0];
        ComponentName cn = ComponentName.unflattenFromString(first);
        if (cn == null) return flat;
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(cn.getPackageName(), 0)) + "（" + cn.getPackageName() + "）";
        } catch (PackageManager.NameNotFoundException e) {
            return cn.getPackageName() + "（未安装）";
        }
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void openPrimaryProvider() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String flat = secure("credential_service_primary");
                if (flat == null || flat.isEmpty() || UNKNOWN.equals(flat)) flat = secure("autofill_service");
                if (UNKNOWN.equals(flat)) flat = null;
                ComponentName cn = flat == null ? null : ComponentName.unflattenFromString(flat.split(":")[0]);
                final Intent launch = cn == null ? null : getPackageManager().getLaunchIntentForPackage(cn.getPackageName());
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (launch == null) toast("没有可打开的首选密码管理器");
                        else startActivity(launch);
                    }
                });
            }
        }).start();
    }

    private void pinPasswordsShortcut() {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            toast("桌面不支持添加快捷方式，可长按 HyperNative 图标使用");
            return;
        }
        int icon = getResources().getIdentifier("ic_passwords", "mipmap", getPackageName());
        Intent intent = new Intent(Intent.ACTION_VIEW).setClass(this, PasswordsActivity.class);
        ShortcutInfo info = new ShortcutInfo.Builder(this, "passwords_pinned")
                .setShortLabel("密码和账号")
                .setLongLabel("密码、通行密钥和账号")
                .setIcon(Icon.createWithResource(this, icon))
                .setIntent(intent)
                .build();
        sm.requestPinShortcut(info, null);
    }

    private void testPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(i, 1);
        } catch (Throwable t) {
            toast("无法打开文件选择器：" + t.getMessage());
        }
    }

    private void restartApps() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                try {
                    Process p = Runtime.getRuntime().exec("su");
                    DataOutputStream out = new DataOutputStream(p.getOutputStream());
                    out.writeBytes("am force-stop com.android.settings\n");
                    out.writeBytes("am force-stop com.miui.securitycenter\n");
                    out.writeBytes("am force-stop com.xiaomi.scanner\n");
                    out.writeBytes("exit\n");
                    out.flush();
                    ok = p.waitFor() == 0;
                } catch (Throwable t) {
                    ok = false;
                }
                final boolean done = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        toast(done ? "已重启" : "失败：没有 root 权限");
                    }
                });
            }
        }).start();
    }

    // ---------------------------------------------------------------- tiny view helpers

    private void toggle(final String key, String label, String summary) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        final Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sw.setChecked(prefs.getBoolean(key, true));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                prefs.edit().putBoolean(key, checked).apply();
            }
        });
        row.addView(sw);
        TextView s = new TextView(this);
        s.setText(summary);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        s.setAlpha(0.7f);
        row.addView(s);
        root.addView(row);
    }

    private void button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setOnClickListener(l);
        root.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void title(String s) {
        TextView t = text(s, 26);
        t.setTypeface(Typeface.DEFAULT_BOLD);
    }

    private void header(String s) {
        TextView t = text(s, 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(24), 0, dp(4));
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        t.setTextColor(night ? 0xFF8AB4F8 : 0xFF1A73E8);
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setPadding(0, dp(4), 0, dp(4));
        root.addView(t);
        return t;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
