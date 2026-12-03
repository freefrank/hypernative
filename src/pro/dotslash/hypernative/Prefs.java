package pro.dotslash.hypernative;

/** Shared preference keys. The module UI writes them, hooks read them via XSharedPreferences. */
final class Prefs {
    static final String FILE = "config";

    /** system_server: stop redirecting ACTION_OPEN_DOCUMENT to Xiaomi File Manager. */
    static final String NATIVE_PICKER = "native_picker";
    /** com.android.settings: treat credential provider pages as international build. */
    static final String SETTINGS_PROVIDERS = "settings_providers";
    /** com.miui.securitycenter: block resetting default autofill/credential provider to Xiaomi. */
    static final String BLOCK_SC_RESET = "block_securitycenter_reset";
    /** system_server: use Google's credential chooser UI. */
    static final String GMS_CHOOSER = "gms_chooser";
    /** system_server: use Google's hybrid (cross-device QR) passkey service. */
    static final String GMS_HYBRID = "gms_hybrid";
    /** com.xiaomi.scanner: let FIDO QR codes go to the system instead of Xiaomi apps. */
    static final String SCANNER_FIDO = "scanner_fido";

    static final String[] ALL = {NATIVE_PICKER, SETTINGS_PROVIDERS, BLOCK_SC_RESET, GMS_CHOOSER, GMS_HYBRID, SCANNER_FIDO};

    private Prefs() {
    }
}
