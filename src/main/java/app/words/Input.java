package app.words;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class Input {
    private Input() {
    }

    static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    static String field(Map<String, String> m, String k, int max) {
        String v = java.util.Objects.toString(m.get(k), "").strip();
        if (v.isEmpty() || v.length() > max)
            throw bad("请检查输入内容");
        return v;
    }
}
