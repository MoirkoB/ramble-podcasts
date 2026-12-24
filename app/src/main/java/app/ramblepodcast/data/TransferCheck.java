package app.ramblepodcast.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.BooleanSupplier;

final class TransferCheck {
    private TransferCheck() {}

    static String digest(InputStream in, OutputStream out, long expected, BooleanSupplier active)
            throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
        byte[] buffer = new byte[128 * 1024];
        long count = 0;
        while (true) {
            if (!active.getAsBoolean()) throw new IOException("Transfer paused");
            int n = in.read(buffer);
            if (n < 0) break;
            if (n == 0) {
                int one = in.read();
                if (one < 0) break;
                buffer[0] = (byte) one;
                n = 1;
            }
            if (!active.getAsBoolean()) throw new IOException("Transfer paused");
            if (n > expected - count) throw new IOException("Unexpected file size");
            count += n;
            if (out != null) out.write(buffer, 0, n);
            digest.update(buffer, 0, n);
        }
        if (count != expected) throw new IOException("Incomplete transfer");
        byte[] data = digest.digest();
        char[] result = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            result[i * 2] = Character.forDigit((data[i] >>> 4) & 15, 16);
            result[i * 2 + 1] = Character.forDigit(data[i] & 15, 16);
        }
        return new String(result);
    }
}
