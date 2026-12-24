package app.ramblepodcast.playback;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;

/** Browser and artwork use the same allowlist. Package names alone are not authorization. */
public final class CarClients {
    private static final String AUTO = "com.google.android.projection.gearhead";
    private static final String ASSISTANT = "com.google.android.googlequicksearchbox";
    private static final String SIMULATOR = "com.google.android.autosimulator";
    // Google Android Auto/Assistant release and simulator certificates, published by the UAMP
    // sample.
    private static final byte[] AUTO_RELEASE =
            hex("fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf");
    private static final byte[] AUTO_ROTATED =
            hex("1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295");
    private static final byte[] GOOGLE_RELEASE =
            hex("f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83");
    private static final byte[] GOOGLE_TEST =
            hex("1975b2f17177bc89a5dff31f9e64a6cae281a53dc1d1d59b1d147fe1c82afa00");

    private CarClients() {}

    public static boolean allows(Context context, String pkg, int uid) {
        if (uid == Process.myUid() || uid == Process.SYSTEM_UID) return true;
        if (pkg == null) return false;
        PackageManager manager = context.getPackageManager();
        try {
            if (manager.getPackageUid(pkg, 0) != uid) return false;
            if (manager.checkSignatures("android", pkg) == PackageManager.SIGNATURE_MATCH)
                return true;
            if (AUTO.equals(pkg)) {
                return signed(manager, pkg, AUTO_RELEASE) || signed(manager, pkg, AUTO_ROTATED);
            }
            if (ASSISTANT.equals(pkg)) return signed(manager, pkg, GOOGLE_RELEASE);
            return SIMULATOR.equals(pkg)
                    && (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                    && signed(manager, pkg, GOOGLE_TEST);
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    private static boolean signed(PackageManager manager, String pkg, byte[] digest) {
        return manager.hasSigningCertificate(pkg, digest, PackageManager.CERT_INPUT_SHA256);
    }

    private static byte[] hex(String s) {
        byte[] bytes = new byte[s.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }
}
