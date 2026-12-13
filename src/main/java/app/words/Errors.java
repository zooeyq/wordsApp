package app.words;

import java.util.Locale;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class Errors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode())
                .body(Map.of("message", e.getReason() == null ? "没有权限" : e.getReason()));
    }

    /** 唯一键冲突要看是哪张表：注册撞邮箱、改词表撞重名、加词撞同表同词，提示完全不同。 */
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate(DuplicateKeyException e) {
        String text = String.valueOf(e.getMessage()).toUpperCase(Locale.ROOT);
        String message = text.contains("ACCOUNT") ? "这个邮箱已经注册过了"
                : text.contains("LISTS") ? "你已经有一个同名的词表了"
                        : text.contains("ENTRIES") ? "这个词已经在词表里了" : "这条记录已经存在";
        return ResponseEntity.badRequest().body(Map.of("message", message));
    }
}
