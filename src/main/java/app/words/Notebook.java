package app.words;

import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class Notebook {
    private final AccountSession sessions;
    private final WordListService wordLists;
    private final LexiconService lexicon;
    private final OcrService ocrService;

    Notebook(AccountSession sessions, WordListService wordLists, LexiconService lexicon,
            OcrService ocrService) {
        this.sessions = sessions;
        this.wordLists = wordLists;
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
