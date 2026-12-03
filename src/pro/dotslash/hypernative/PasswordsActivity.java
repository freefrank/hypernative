package pro.dotslash.hypernative;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Launcher entry for the AOSP "Passwords, passkeys & accounts" page, which HyperOS CN
 * keeps in Settings but never links to.
 */
public class PasswordsActivity extends Activity {
    static final ComponentName ACCOUNTS = new ComponentName(
            "com.android.settings", "com.android.settings.Settings$AccountDashboardActivity");

    static void open(Context ctx) {
        Intent i = new Intent().setComponent(ACCOUNTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(ctx, "无法打开 密码和账号：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        open(this);
        finish();
    }
}
