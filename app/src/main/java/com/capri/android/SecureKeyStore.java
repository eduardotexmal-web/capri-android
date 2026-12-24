package com.capri.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class SecureKeyStore {

    private static final String STORE = "capri_secure_keys";
    private static final String KEY_ALIAS = "capri_api_keys_v1";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH = 128;

    private final SharedPreferences prefs;

    public SecureKeyStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);

        if (keyStore.containsAlias(KEY_ALIAS)) {
            return ((SecretKey) keyStore.getKey(KEY_ALIAS, null));
        }

        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
        );

        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());

        return generator.generateKey();
    }

    private SecretKey getExistingKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);

        if (!keyStore.containsAlias(KEY_ALIAS)) {
            throw new IllegalStateException(
                    "No existe la clave de cifrado de Capri."
            );
        }

        return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
    }

    public synchronized void put(String id, String value) throws Exception {
        if (id == null || !id.matches("[A-Za-z0-9_.-]{1,80}")) {
            throw new IllegalArgumentException("Identificador inválido.");
        }

        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Credencial vacía.");
        }

        byte[] plain = null;
        byte[] encrypted = null;
        byte[] combined = null;

        try {
            plain = value.getBytes(StandardCharsets.UTF_8);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());

            encrypted = cipher.doFinal(plain);
            byte[] iv = cipher.getIV();

            combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            Arrays.fill(iv, (byte) 0);

            boolean saved = prefs.edit()
                    .putString(id, Base64.encodeToString(combined, Base64.NO_WRAP))
                    .commit();

            if (!saved) {
                throw new IllegalStateException("No se pudo guardar la credencial.");
            }
        } finally {
            if (plain != null) Arrays.fill(plain, (byte) 0);
            if (encrypted != null) Arrays.fill(encrypted, (byte) 0);
            if (combined != null) Arrays.fill(combined, (byte) 0);
        }
    }

    public synchronized String get(String id) throws Exception {
        if (id == null || !id.matches("[A-Za-z0-9_.-]{1,80}")) {
            throw new IllegalArgumentException("Identificador inválido.");
        }

        String encoded = prefs.getString(id, null);
        if (encoded == null) return null;

        byte[] combined = null;
        byte[] iv = null;
        byte[] encrypted = null;
        byte[] plain = null;

        try {
            combined = Base64.decode(encoded, Base64.NO_WRAP);
            int ivLength = 12;

            if (combined.length <= ivLength) {
                throw new IllegalStateException("Credencial cifrada inválida.");
            }

            iv = Arrays.copyOfRange(combined, 0, ivLength);
            encrypted = Arrays.copyOfRange(
                    combined, ivLength, combined.length
            );

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    getExistingKey(),
                    new GCMParameterSpec(GCM_TAG_LENGTH, iv)
            );

            plain = cipher.doFinal(encrypted);
            return new String(plain, StandardCharsets.UTF_8);
        } finally {
            if (combined != null) Arrays.fill(combined, (byte) 0);
            if (iv != null) Arrays.fill(iv, (byte) 0);
            if (encrypted != null) Arrays.fill(encrypted, (byte) 0);
            if (plain != null) Arrays.fill(plain, (byte) 0);
        }
    }

    public synchronized void remove(String id) {
        prefs.edit().remove(id).apply();
    }

    public synchronized boolean contains(String id) {
        return prefs.contains(id);
    }
}
