package ir.dualworkspace.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import javax.crypto.Cipher;

/** Staging helper; callers must commit metadata before removing legacy data. */
final class EncryptedPayload {
    private static final byte[] MAGIC = {'D','W','V',1};
    private EncryptedPayload() {}

    private static byte[] aad(String space, String id) {
        return (space + ":" + id).getBytes(StandardCharsets.UTF_8);
    }

    static void encryptVerified(File source, File destination, String space, String id) throws Exception {
        if (!destination.createNewFile()) throw new IOException("Destination exists");
        boolean success = false;
        try {
            MessageDigest original = MessageDigest.getInstance("SHA-256");
            Cipher cipher = VaultCrypto.encrypt(space, aad(space,id));
            try (InputStream in = new BufferedInputStream(new FileInputStream(source));
                 FileOutputStream out = new FileOutputStream(destination)) {
                out.write(MAGIC);
                out.write(cipher.getIV());
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    original.update(buffer,0,n);
                    byte[] block = cipher.update(buffer,0,n);
                    if (block != null) out.write(block);
                }
                out.write(cipher.doFinal());
                out.getFD().sync();
            }
            MessageDigest verified = MessageDigest.getInstance("SHA-256");
            decrypt(destination, space, id, new OutputStream() {
                @Override public void write(int b) { verified.update((byte)b); }
                @Override public void write(byte[] b,int off,int len) { verified.update(b,off,len); }
            });
            if (!MessageDigest.isEqual(original.digest(),verified.digest()))
                throw new IOException("Verification failed");
            success = true;
        } finally {
            if (!success) Files.deleteIfExists(destination.toPath());
        }
    }

    // Output must be private staging data and must not be published until this returns.
    static void decrypt(File source, String space, String id, OutputStream out) throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(source)))) {
            byte[] magic = new byte[4], iv = new byte[12];
            in.readFully(magic);
            if (!java.util.Arrays.equals(magic,MAGIC)) throw new IOException("Invalid format");
            in.readFully(iv);
            Cipher cipher = VaultCrypto.decrypt(space,iv,aad(space,id));
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) != -1) {
                byte[] block = cipher.update(buffer,0,n);
                if (block != null) out.write(block);
            }
            byte[] last = cipher.doFinal();
            if (last != null) out.write(last);
            out.flush();
        }
    }
}
