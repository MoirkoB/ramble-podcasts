package app.ramblepodcast.data.abs;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keystore-backed device-local credentials, intentionally outside the portable backup. */
public final class AbsSecrets {
    private static final String ALIAS = "ramble.abs.credentials";
    private final SharedPreferences prefs;

    public AbsSecrets(Context app) {
        prefs = app.getSharedPreferences("abs_credentials", Context.MODE_PRIVATE);
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey existing = (SecretKey) ks.getKey(ALIAS, null);
        if (existing != null) return existing;
        KeyGenerator g =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(
                new KeyGenParameterSpec.Builder(
                                ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
        return g.generateKey();
    }

    public synchronized void save(String source, String access, String refresh) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        c.updateAAD(source.getBytes(StandardCharsets.UTF_8));
        byte[] data =
                c.doFinal(
                        new JSONObject()
                                .put("access", access)
                                .put("refresh", refresh)
                                .toString()
                                .getBytes(StandardCharsets.UTF_8));
        if (!prefs.edit()
                .putString(
                        source,
                        Base64.encodeToString(c.getIV(), Base64.NO_WRAP)
                                + ":"
                                + Base64.encodeToString(data, Base64.NO_WRAP))
                .commit()) throw new java.io.IOException("Could not save credentials securely.");
    }

    public synchronized AbsClient open(String source, String base) throws Exception {
        String saved = prefs.getString(source, "");
        if (saved.isEmpty())
            throw new java.io.IOException("Connect your Audiobookshelf account again.");
        String[] parts = saved.split(":", 2);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(
                Cipher.DECRYPT_MODE,
                key(),
                new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        c.updateAAD(source.getBytes(StandardCharsets.UTF_8));
        JSONObject value =
                new JSONObject(
                        new String(
                                c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                                StandardCharsets.UTF_8));
        String[] expected = {saved};
        return new AbsClient(
                base,
                value.getString("access"),
                value.optString("refresh"),
                (access, refresh) -> rotate(source, expected, access, refresh));
    }

    private synchronized void rotate(
            String source, String[] expected, String access, String refresh) throws Exception {
        if (!expected[0].equals(prefs.getString(source, "")))
            throw new java.io.IOException("Audiobookshelf account changed.");
        save(source, access, refresh);
        expected[0] = prefs.getString(source, "");
    }

    public synchronized void remove(String source) {
        prefs.edit().remove(source).apply();
    }
}
