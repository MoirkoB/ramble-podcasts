package app.ramblepodcast.data.hardcover;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Dedicated Keystore key; credentials and PKCE state never enter Ramble backups. */
final class HardcoverVault {
    private static final String ALIAS = "ramble.hardcover.credentials";
    private final SharedPreferences preferences;

    HardcoverVault(Context app) {
        preferences = app.getSharedPreferences("hardcover_credentials", Context.MODE_PRIVATE);
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(ALIAS, null);
        if (existing != null) return existing;
        KeyGenerator generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(
                new KeyGenParameterSpec.Builder(
                                ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
        return generator.generateKey();
    }

    synchronized void put(String name, JSONObject json) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        byte[] ciphertext = cipher.doFinal(json.toString().getBytes(StandardCharsets.UTF_8));
        if (!preferences
                .edit()
                .putString(
                        name,
                        Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                                + ":"
                                + Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .commit()) throw new IOException("Could not save Hardcover authorization.");
    }

    synchronized JSONObject get(String name) throws Exception {
        String stored = preferences.getString(name, "");
        if (stored.isEmpty()) return null;
        String[] parts = stored.split(":", 2);
        if (parts.length != 2) throw new IOException("Invalid stored authorization.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return new JSONObject(
                new String(
                        cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                        StandardCharsets.UTF_8));
    }

    synchronized boolean remove(String name) {
        // The caller must know that the consumed verifier or revoked tokens are gone on disk.
        return preferences.edit().remove(name).commit();
    }
}
