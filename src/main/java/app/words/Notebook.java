package app.words;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class Notebook {
    private final AccountSession sessions;
    private final WordListService wordLists;
    private final ListTransferService transfers;
    private final LexiconService lexicon;
    private final OcrService ocrService;

    Notebook(AccountSession sessions, WordListService wordLists, ListTransferService transfers,
            LexiconService lexicon, OcrService ocrService) {
        this.sessions = sessions;
        this.wordLists = wordLists;
        this.transfers = transfers;
        this.lexicon = lexicon;
        this.ocrService = ocrService;
    }

    private long uid(HttpServletRequest request) {
        return (long) sessions.user(request).get("ID");
    }

    @GetMapping("/lists")
    public List<Map<String, Object>> lists(HttpServletRequest request) {
        return wordLists.lists(uid(request));
    }

    @GetMapping("/lists/{id}")
    public Map<String, Object> list(@PathVariable long id, @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "100") int size, HttpServletRequest request) {
        return wordLists.list(id, page, size, uid(request));
    }

    @PostMapping("/lists/{id}/rename")
    public void rename(@PathVariable long id, @RequestBody Map<String, String> m,
            HttpServletRequest request) {
        wordLists.rename(id, m, uid(request));
    }

    @DeleteMapping("/lists/{id}")
    public void delete(@PathVariable long id, HttpServletRequest request) {
        wordLists.delete(id, uid(request));
    }

    @DeleteMapping("/lists/{id}/entries/{entry}")
    public void remove(@PathVariable long id, @PathVariable long entry, HttpServletRequest request) {
        wordLists.remove(id, entry, uid(request));
    }

    @PutMapping("/lists/{id}/entries/{entry}/simple")
    public void setSimple(@PathVariable long id, @PathVariable long entry,
            @RequestBody Map<String, Object> body, HttpServletRequest request) {
        long userId = uid(request);
        if (!(body.get("simple") instanceof Boolean simple))
            throw Input.bad("simple 必须为布尔值");
        wordLists.setSimple(id, entry, simple, userId);
    }

    @PutMapping("/lists/{id}/entries/{entry}")
    public void edit(@PathVariable long id, @PathVariable long entry, @RequestBody WordItem e,
            HttpServletRequest request) {
        wordLists.edit(id, entry, e, uid(request));
    }

    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q, HttpServletRequest request) {
        return wordLists.search(q, uid(request));
    }

    @PostMapping("/import")
    public Map<String, Object> save(@RequestBody WordListService.Batch batch,
            HttpServletRequest request) {
        return wordLists.save(batch, uid(request));
    }

    @GetMapping("/lists/export")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String ids,
            HttpServletRequest request) {
        long userId = uid(request);
        Map<String, Object> data = transfers.export(ids, userId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/json;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(transfers.exportFilename()).build()
                                .toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(transfers.toJsonBytes(data));
    }

    @PostMapping(value = "/lists/import/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> previewImport(HttpServletRequest request) {
        long userId = uid(request);
        return transfers.preview(readBody(request), userId);
    }

    @PostMapping(value = "/lists/import", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> importFile(HttpServletRequest request) {
        long userId = uid(request);
        return transfers.importFile(readBody(request), userId);
    }

    private String readBody(HttpServletRequest request) {
        try {
            byte[] raw = request.getInputStream().readAllBytes();
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString();
            // 兼容 Windows 记事本等保存时带上的 UTF-8 BOM
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            throw Input.bad("文件编码必须为 UTF-8");
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "读取文件失败，请重试");
        }
    }

    @GetMapping("/sample")
    public List<Map<String, Object>> sample() {
        return lexicon.sample();
    }

    @PostMapping("/lookup")
    public List<WordItem> lookup(@RequestBody List<String> words, HttpServletRequest request) {
        uid(request);
        return lexicon.lookup(words);
    }

    @PostMapping("/ocr")
    public Map<String, String> ocr(@RequestParam("image") MultipartFile image,
            HttpServletRequest request) throws Exception {
        uid(request);
        return ocrService.recognize(image);
    }

    @GetMapping("/ocr/languages")
    public Map<String, Object> ocrLanguages(HttpServletRequest request) throws Exception {
        uid(request);
        return ocrService.languages();
    }
}
