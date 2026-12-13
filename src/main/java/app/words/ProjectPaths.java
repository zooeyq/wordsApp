package app.words;

import java.nio.file.*;

final class ProjectPaths {
    private ProjectPaths() {
    }

    /** 项目根目录：找含 scripts/ 的那一层。先看 jar/classes 所在目录（Spring Boot 的 ApplicationHome 在 fat jar 里也准），
      *  再从当前目录往上找，都没有就用当前目录。 */
    static Path base() {
        var cwd = Path.of("").toAbsolutePath();
        try {
            var dir = new org.springframework.boot.system.ApplicationHome(ProjectPaths.class).getDir()
                    .toPath();
            for (int i = 0; i < 4 && dir != null; i++, dir = dir.getParent())
                if (Files.isDirectory(dir.resolve("scripts")))
                    return dir;
        } catch (Exception ignored) {
        }
        for (var dir = cwd; dir != null; dir = dir.getParent())
            if (Files.isDirectory(dir.resolve("scripts")))
                return dir;
        return cwd;
    }

    /** 相对于项目根目录的资源路径（scripts/ocr.ps1、data/mailbox.txt…），与启动时的工作目录无关。 */
    static Path resource(String... parts) {
        var rel = Path.of(String.join("/", parts));
        var rooted = base().resolve(rel);
        return Files.exists(rooted) ? rooted : Path.of("").toAbsolutePath().resolve(rel);
    }
}
