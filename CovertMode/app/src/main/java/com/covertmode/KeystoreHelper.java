package com.covertmode;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM encryption and decryption backed by the Android Keystore.
 *
 * <p>The key is stored with alias {@value #KEY_ALIAS} and is
 * <em>not</em> user-authentication-required so that it is accessible even when
 * the screen is locked (which is the normal state during Covert Mode operation).
 *
 * <p>Encrypted output format: {@code Base64(12-byte IV || ciphertext)}.
 */
public class KeystoreHelper {

    private static final String TAG = "KeystoreHelper";

    /** Android Keystore provider name. */
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";

    /** Alias under which the AES key is stored. */
    public static final String KEY_ALIAS = "CovertModeTrackingKey";

    /** AES/GCM cipher transformation. */
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    /** GCM authentication tag length in bits. */
    private static final int GCM_TAG_LENGTH_BITS = 128;

    /** IV length for AES/GCM. */
    private static final int GCM_IV_LENGTH = 12;

    public KeystoreHelper() {
        try {
            ensureKeyExists();
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialise keystore key", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Encrypts {@code plaintext} using AES-256-GCM.
     *
     * @param plaintext The UTF-8 string to encrypt.
     * @return Base64-encoded string containing a 12-byte IV followed by the
     *         GCM ciphertext (including auth tag).
     * @throws Exception If encryption fails for any reason.
     */
    public String encrypt(String plaintext) throws Exception {
        SecretKey key = loadKey();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);

        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(
                plaintext.getBytes(StandardCharsets.UTF_8));

        // Prepend the IV to the ciphertext.
        ByteBuffer buffer = ByteBuffer.allocate(iv.length + ciphertext.length);
        buffer.put(iv);
        buffer.put(ciphertext);

        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP);
    }

    /**
     * Decrypts a payload produced by {@link #encrypt(String)}.
     *
     * @param encryptedData Base64-encoded {@code IV || ciphertext}.
     * @return The original plaintext string.
     * @throws Exception If decryption fails (wrong key, tampered data, etc.).
     */
    public String decrypt(String encryptedData) throws Exception {
        byte[] decoded = Base64.decode(encryptedData, Base64.NO_WRAP);

        if (decoded.length < GCM_IV_LENGTH) {
            throw new IllegalArgumentException(
                    "Encrypted data is too short to contain a valid IV");
        }

        byte[] iv = new byte[GCM_IV_LENGTH];
        byte[] ciphertext = new byte[decoded.length - GCM_IV_LENGTH];
        ByteBuffer.wrap(decoded).get(iv).get(ciphertext);

        SecretKey key = loadKey();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key,
                new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));

        byte[] plaintext = cipher.doFinal(ciphertext);
        return new String(plaintext, StandardCharsets.UTF_8);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Key management
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Generates the AES-256-GCM key in the hardware-backed Android Keystore
     * if it does not already exist.
     */
    private void ensureKeyExists() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
        ks.load(null);

        if (ks.containsAlias(KEY_ALIAS)) {
            return; // already created
        }

        KeyGenerator keyGen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);

        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(false) // works on locked screen
                .build();

        keyGen.init(spec);
        keyGen.generateKey();
        Log.i(TAG, "AES-256-GCM key generated in Android Keystore");
    }

    private SecretKey loadKey() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE_PROVIDER);
        ks.load(null);

        KeyStore.SecretKeyEntry entry =
                (KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null);
        if (entry == null) {
            // Key may have been wiped (factory reset). Re-create.
            ensureKeyExists();
            entry = (KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null);
            if (entry == null) {
                throw new IllegalStateException(
                        "Keystore key '" + KEY_ALIAS + "' could not be created or loaded");
            }
        }
        return entry.getSecretKey();
    }
}
