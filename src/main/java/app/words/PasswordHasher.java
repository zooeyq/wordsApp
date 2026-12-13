package app.words;

import org.springframework.stereotype.Service;
import java.security.*;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import static app.words.Input.bad;

@Service
class PasswordHasher {
    private final SecureRandom random = new SecureRandom();

    String nonce() {
        byte[] b = new byte[32];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private String hash(String pw, String salt) {
        try {
            var spec = new PBEKeySpec(pw.toCharArray(), HexFormat.of().parseHex(salt), 210000, 256);
            return salt + ":" + HexFormat.of().formatHex(SecretKeyFactory
                    .getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    String newHash(String pw) {
        if (pw.length() < 8 || pw.length() > 160)
            throw bad("密码需要 8 至 160 个字符");
        return hash(pw, nonce());
    }

    boolean matches(String pw, String stored) {
        return pw.length() <= 160
                && MessageDigest.isEqual(hash(pw, stored.split(":")[0]).getBytes(), stored.getBytes());
    }
}
