package app.words;

import org.springframework.stereotype.Service;
import java.nio.file.*;
import java.time.Instant;
import static app.words.ProjectPaths.resource;
import static app.words.Input.bad;

@Service
class MailService {
    boolean localMail() {
        return System.getenv("WORDS_SMTP_HOST") == null;
    }

    void deliver(String email, String t, String action) {
        String body = action + "验证码（一次有效）：" + t;
        try {
            if (!localMail()) {
                var p = new ProcessBuilder("python", "-X", "utf8",
                        resource("scripts", "mail.py").toString())
                        .redirectError(ProcessBuilder.Redirect.INHERIT).start();
                try (var w = p.outputWriter(java.nio.charset.StandardCharsets.UTF_8)) {
                    w.write(email + "\n" + body);
                }
                if (!p.waitFor(25, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() != 0) {
                    p.destroyForcibly();
                    throw new Exception();
                }
            } else {
                var f = resource("data", "mailbox.txt");
                Files.createDirectories(f.getParent());
                Files.writeString(f, Instant.now() + " " + email + " " + body + "\n",
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        } catch (Exception e) {
            throw bad("邮件投递失败，请联系站主");
        }
    }
}
