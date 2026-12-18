package com.local.council;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores API keys encrypted with a key that never leaves the phone's Android Keystore.
 * Keys are never logged or shown again after saving; the app only shows the last 4 characters.
 */
final class Vault {
    private static final String ALIAS = "council-keys";
    private final SharedPreferences prefs;

    Vault(Context c) {
        prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE);
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return g.generateKey();
    }

    void put(String provider, String secret) {
        if (secret == null || secret.trim().isEmpty()) {
            prefs.edit().remove(provider).apply();
            return;
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] enc = c.doFinal(secret.trim().getBytes(StandardCharsets.UTF_8));
            prefs.edit().putString(provider, Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(enc, Base64.NO_WRAP)).apply();
        } catch (Exception e) {
            throw new RuntimeException("Couldn't save the key securely");
        }
    }

    String get(String provider) {
        String v = prefs.getString(provider, null);
        if (v == null) return null;
        try {
            String[] p = v.split(":", 2);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    boolean has(String provider) {
        return prefs.contains(provider);
    }

    /** "…a1b2" for display, never the whole key. */
    String hint(String provider) {
        String k = get(provider);
        if (k == null || k.length() < 8) return null;
        return "…" + k.substring(k.length() - 4);
    }
}
