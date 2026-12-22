package ir.dualworkspace.app;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Cryptographic primitive for the next vault format. Not yet wired into storage. */
final class VaultCrypto {
    private VaultCrypto() {}

    private static String alias(String space) {
        if (!"cafe".equals(space) && !"library".equals(space))
            throw new IllegalArgumentException("Invalid workspace");
        return "dualworkspace.v1." + space;
    }

    private static synchronized SecretKey key(String space, boolean create) throws Exception {
        String alias = alias(space);
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(alias, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        if (!create || store.containsAlias(alias))
            throw new GeneralSecurityException("Vault key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    static Cipher encrypt(String space, byte[] aad) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(space, true));
        if (cipher.getIV().length != 12)
            throw new GeneralSecurityException("Unexpected IV length");
        cipher.updateAAD(aad);
        return cipher;
    }

    static Cipher decrypt(String space, byte[] iv, byte[] aad) throws Exception {
        if (iv.length != 12) throw new GeneralSecurityException("Invalid IV");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(space, false), new GCMParameterSpec(128, iv));
        cipher.updateAAD(aad);
        return cipher;
    }
}
