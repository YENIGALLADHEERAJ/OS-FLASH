package com.covertmode;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;

/**
 * Unit tests for {@link KeystoreHelper}.
 *
 * Robolectric provides a Bouncy-Castle-backed shadow for the Android Keystore
 * so that encrypt/decrypt can be exercised in a JVM environment.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KeystoreHelperTest {

    private KeystoreHelper helper;

    @Before
    public void setUp() {
        helper = new KeystoreHelper();
    }

    /**
     * encrypt() must return a non-null, non-empty Base64 string.
     */
    @Test
    public void encrypt_returnsNonNullBase64String() throws Exception {
        byte[] plaintext = "hello world".getBytes(StandardCharsets.UTF_8);
        String encrypted = helper.encrypt(plaintext);
        assertNotNull("encrypt() must return a non-null string", encrypted);
        assertFalse("encrypt() must return a non-empty string", encrypted.isEmpty());
    }

    /**
     * decrypt(encrypt(plaintext)) must return the original plaintext bytes.
     */
    @Test
    public void decryptAfterEncrypt_returnsOriginalPlaintext() throws Exception {
        byte[] original  = "secret-payload-42".getBytes(StandardCharsets.UTF_8);
        String encrypted = helper.encrypt(original);
        byte[] decrypted = helper.decrypt(encrypted);
        assertArrayEquals("Decrypted bytes must equal original plaintext", original, decrypted);
    }

    /**
     * Two separate encrypt() calls on the same plaintext must produce different
     * ciphertext because AES-GCM uses a randomised IV for each operation.
     */
    @Test
    public void encrypt_twoCalls_produceDifferentCiphertext() throws Exception {
        byte[] plaintext  = "same-data".getBytes(StandardCharsets.UTF_8);
        String encrypted1 = helper.encrypt(plaintext);
        String encrypted2 = helper.encrypt(plaintext);
        assertNotEquals(
                "Two encryptions of the same plaintext must yield different ciphertext (IV randomness)",
                encrypted1, encrypted2);
    }

    /**
     * encrypt() on empty input must still return a valid ciphertext that can
     * be round-tripped through decrypt().
     */
    @Test
    public void encryptDecrypt_emptyInput_succeeds() throws Exception {
        byte[] empty     = new byte[0];
        String encrypted = helper.encrypt(empty);
        assertNotNull(encrypted);
        byte[] decrypted = helper.decrypt(encrypted);
        assertArrayEquals("Decrypt of empty-plaintext encryption must return empty array",
                empty, decrypted);
    }
}
