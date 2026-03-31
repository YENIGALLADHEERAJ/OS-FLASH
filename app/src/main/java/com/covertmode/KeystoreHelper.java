package com.covertmode;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Provides AES-256-GCM encryption and decryption backed by the Android Keystore.
 *
 * The key is created the first time it is needed and is stored securely in the
 * hardware-backed (or software-backed) Keystore under {@link #KEY_ALIAS}.
 *
 * Encrypted output format (Base64-encoded):
 *   [ 4 bytes: IV length | IV bytes | ciphertext bytes ]
 */
public class KeystoreHelper {

    private static final String TAG              = "KeystoreHelper";
    private static final String KEY_ALIAS        = "com.covertmode.aes_key";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String TRANSFORMATION   = "AES/GCM/NoPadding";
    private static final int    GCM_TAG_LENGTH   = 128; // bits
    private static final int    KEY_SIZE_BITS    = 256;

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Encrypts {@code plaintext} with AES-256-GCM.
     *
     * @param plaintext the raw bytes to encrypt
     * @return Base64-encoded string containing the IV and ciphertext
     * @throws GeneralSecurityException on any crypto failure
     */
    public String encrypt(byte[] plaintext) throws GeneralSecurityException {
        SecretKey key = getOrCreateKey();

        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key);

        byte[] iv         = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(plaintext);

        // Pack: [4-byte IV length][IV][ciphertext]
        ByteBuffer buffer = ByteBuffer.allocate(4 + iv.length + ciphertext.length);
        buffer.putInt(iv.length);
        buffer.put(iv);
        buffer.put(ciphertext);

        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP);
    }

    /**
     * Decrypts a Base64-encoded string previously produced by {@link #encrypt(byte[])}.
     *
     * @param encryptedBase64 the Base64-encoded blob
     * @return the original plaintext bytes
     * @throws GeneralSecurityException on any crypto failure
     */
    public byte[] decrypt(String encryptedBase64) throws GeneralSecurityException {
        byte[] packed = Base64.decode(encryptedBase64, Base64.NO_WRAP);

        ByteBuffer buffer = ByteBuffer.wrap(packed);
        int ivLength = buffer.getInt();
        if (ivLength < 1 || ivLength > packed.length - 4) {
            throw new GeneralSecurityException("Invalid IV length: " + ivLength);
        }

        byte[] iv         = new byte[ivLength];
        byte[] ciphertext = new byte[packed.length - 4 - ivLength];
        buffer.get(iv);
        buffer.get(ciphertext);

        SecretKey key    = getOrCreateKey();
        Cipher    cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));

        return cipher.doFinal(ciphertext);
    }

    // -------------------------------------------------------------------------
    // Key management
    // -------------------------------------------------------------------------

    private SecretKey getOrCreateKey() throws GeneralSecurityException {
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
            keyStore.load(null);

            if (keyStore.containsAlias(KEY_ALIAS)) {
                KeyStore.SecretKeyEntry entry =
                        (KeyStore.SecretKeyEntry) keyStore.getEntry(KEY_ALIAS, null);
                if (entry != null) {
                    return entry.getSecretKey();
                }
            }

            return generateKey();
        } catch (IOException e) {
            throw new GeneralSecurityException("Failed to load KeyStore", e);
        }
    }

    private SecretKey generateKey() throws GeneralSecurityException {
        KeyGenerator keyGenerator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);

        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(KEY_SIZE_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build();

        keyGenerator.init(spec);
        SecretKey key = keyGenerator.generateKey();
        Log.d(TAG, "New AES-256-GCM key generated in AndroidKeyStore");
        return key;
    }
}
