package app.words;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.server.ResponseStatusException;
@RestControllerAdvice class Errors {
 @ExceptionHandler(ResponseStatusException.class) ResponseEntity<?> status(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getReason()==null?"没有权限":e.getReason()));}
 @ExceptionHandler(DuplicateKeyException.class) ResponseEntity<?> duplicate(){return ResponseEntity.badRequest().body(Map.of("message","名称或邮箱已被使用"));}
}