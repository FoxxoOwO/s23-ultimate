package com.s23.enhancements;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypts the user's AI API key with an AndroidKeyStore-backed AES-256-GCM key
 * stored in dedicated private preferences instead of plaintext {@code s23_preferences}.
 */
public final class AiKeyStore {

    private static final String TAG = "S23Enhancer";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "s23_ai_api_key_v1";
    private static final String SECRETS_PREFS = "s23_ai_secrets";
    private static final String KEY_CIPHERTEXT = "enc_api_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private AiKeyStore() {
    }

    /** Returns the decrypted API key, migrating any legacy plaintext value on first read. */
    public static synchronized String get(Context ctx) {
        if (ctx == null) return "";
        migrateLegacyPlaintextIfPresent(ctx);
        SharedPreferences secrets = ctx.getSharedPreferences(SECRETS_PREFS, Context.MODE_PRIVATE);
        String blob = secrets.getString(KEY_CIPHERTEXT, "");
        if (blob == null || blob.isEmpty()) return "";
        String decrypted = decrypt(blob);
        if (decrypted == null) {
            secrets.edit().remove(KEY_CIPHERTEXT).apply();
            return "";
        }
        return decrypted;
    }

    /** Encrypts and persists {@code rawKey}, or clears it if null/blank. */
    public static synchronized boolean set(Context ctx, String rawKey) {
        if (ctx == null) return false;
        String trimmed = rawKey == null ? "" : rawKey.trim();
        clearLegacyPlaintext(ctx);
        SharedPreferences secrets = ctx.getSharedPreferences(SECRETS_PREFS, Context.MODE_PRIVATE);
        if (trimmed.isEmpty()) {
            secrets.edit().remove(KEY_CIPHERTEXT).apply();
            return true;
        }
        String blob = encrypt(trimmed);
        if (blob == null) {
            return false;
        }
        secrets.edit().putString(KEY_CIPHERTEXT, blob).apply();
        return true;
    }

    /** Removes any stored API key (used on URL changes or reset). */
    public static synchronized void clear(Context ctx) {
        set(ctx, "");
    }

    private static void migrateLegacyPlaintextIfPresent(Context ctx) {
        try {
            SharedPreferences legacy = ctx.getSharedPreferences(
                    AiApiClient.PREFS, Context.MODE_PRIVATE);
            String plain = legacy.getString(PrefKeys.AI_API_KEY, "");
            boolean shouldRemove = true;
            if (plain != null && !plain.trim().isEmpty()) {
                String trimmed = plain.trim();
                String blob = encrypt(trimmed);
                if (blob != null) {
                    ctx.getSharedPreferences(SECRETS_PREFS, Context.MODE_PRIVATE)
                            .edit()
                            .putString(KEY_CIPHERTEXT, blob)
                            .apply();
                } else {
                    shouldRemove = false;
                }
            }
            if (shouldRemove && legacy.contains(PrefKeys.AI_API_KEY)) {
                legacy.edit().remove(PrefKeys.AI_API_KEY).apply();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Legacy AI key migration failed: " + t.getMessage());
        }
    }

    private static void clearLegacyPlaintext(Context ctx) {
        try {
            SharedPreferences legacy = ctx.getSharedPreferences(
                    AiApiClient.PREFS, Context.MODE_PRIVATE);
            if (legacy.contains(PrefKeys.AI_API_KEY)) {
                legacy.edit().remove(PrefKeys.AI_API_KEY).apply();
            }
        } catch (Throwable ignored) {
        }
    }

    private static SecretKey getOrCreateKey(boolean createIfMissing) throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
        ks.load(null);
        KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        if (!createIfMissing) {
            return null;
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build();
        gen.init(spec);
        return gen.generateKey();
    }

    private static String encrypt(String plaintext) {
        try {
            SecretKey key = getOrCreateKey(true);
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Throwable t) {
            Log.w(TAG, "AiKeyStore encrypt failed: " + t.getMessage());
            return null;
        }
    }

    private static String decrypt(String blob) {
        int sep = blob.indexOf(':');
        if (sep <= 0 || sep >= blob.length() - 1) return null;
        try {
            SecretKey key = getOrCreateKey(false);
            if (key == null) return null;
            byte[] iv = Base64.decode(blob.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(blob.substring(sep + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] pt = cipher.doFinal(ct);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Log.w(TAG, "AiKeyStore decrypt failed: " + t.getMessage());
            return null;
        }
    }
}
