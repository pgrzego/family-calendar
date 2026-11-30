package pl.pandadev.calendar.core.crypto

/**
 * Authenticated encryption with associated data. The Android implementation uses Tink
 * AES-256-GCM (doc/security.md); `:core` only needs the interface, so its logic is tested on the
 * computer.
 */
public interface Aead {
    /** Ciphertext including the random nonce and the tag. */
    public fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray

    /** Throws `GeneralSecurityException` when the ciphertext or the associated data were changed. */
    public fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray
}
