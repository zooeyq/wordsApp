package app.words;

import java.util.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.io.*;
import org.springframework.web.multipart.MultipartFile;
import static app.words.Input.*;
import static app.words.ProjectPaths.resource;
import org.springframework.stereotype.Service;

@Service
class OcrService {
    private static final int MAX_IMAGE_BYTES = 12 * 1024 * 1024;

    Map<String, String> recognize(MultipartFile f) throws Exception {
        if (f.isEmpty() || f.getSize() > MAX_IMAGE_BYTES)
            throw bad("图片应小于 12 MB");
        Path dir = Files.createTempDirectory("words-ocr"), pic = dir.resolve("input"),
                out = dir.resolve("output.txt");
        try {
            f.transferTo(pic);
            ProcessBuilder pb = System.getProperty("os.name").startsWith("Windows")
                    ? new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                            "-ExecutionPolicy", "Bypass", "-File",
                            resource("scripts", "ocr.ps1").toString(), pic.toString(), out.toString())
                    : new ProcessBuilder("tesseract", pic.toString(), dir.resolve("output").toString(),
                            "-l", "eng");
            Process proc = pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!proc.waitFor(45, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                throw bad("识别超时，请裁小图片重试");
            }
            if (proc.exitValue() != 0 || !Files.exists(out))
                throw bad("无法识别图片，请确认英文 OCR 组件已安装，或手动输入");
            return Map.of("text", Files.readString(out));
        } finally {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                    }
                });
            }
        }
    }

    Map<String, Object> languages() throws Exception {
        if (!System.getProperty("os.name").startsWith("Windows"))
            return Map.of("engine", "tesseract", "english", true);
        Process proc = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-ExecutionPolicy", "Bypass", "-File", resource("scripts", "ocr.ps1").toString(),
                "-Languages").start();
        String engine = "";
        var langs = new ArrayList<String>();
        try (var in = new BufferedReader(
                new InputStreamReader(proc.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            for (String line : in.lines().toList()) {
                if (line.startsWith("engine="))
                    engine = line.substring(7).trim();
                else if (line.startsWith("language="))
                    langs.add(line.substring(9).trim());
            }
        }
        proc.waitFor(15, TimeUnit.SECONDS);
        return Map.of("engine", engine, "english", langs.stream().anyMatch(x -> x.startsWith("en")),
                "languages", langs);
    }
}
