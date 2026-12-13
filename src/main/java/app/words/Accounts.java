package app.words;

import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class Accounts {
    private final AccountService service;
    private final AccountSession sessions;
    private final AttemptLimiter attempts;

    Accounts(AccountService service, AccountSession sessions, AttemptLimiter attempts) {
        this.service = service;
        this.sessions = sessions;
        this.attempts = attempts;
    }

    @PostMapping("/register")
    public void register(@RequestBody Map<String, String> data, HttpServletRequest request) {
        attempts.limit(request.getRemoteAddr());
        service.register(data);
    }

    @PostMapping("/verify")
    public void verify(@RequestBody Map<String, String> data) {
        service.verify(data);
    }

    @PostMapping("/recover")
    public void recover(@RequestBody Map<String, String> data, HttpServletRequest request) {
        attempts.limit(request.getRemoteAddr());
        service.recover(data);
    }

    @PostMapping("/reset")
    public void reset(@RequestBody Map<String, String> data) {
        service.reset(data);
    }

    @PostMapping("/password")
    public void password(@RequestBody Map<String, String> data, HttpServletRequest request) {
        long userId = (long) sessions.user(request).get("ID");
        attempts.limit(request.getRemoteAddr());
        service.password(data, userId);
    }

    @PostMapping("/login")
    public void login(@RequestBody Map<String, String> data, HttpServletRequest request) {
        attempts.limit(request.getRemoteAddr());
        sessions.start(request, service.login(data));
    }

    @PostMapping("/logout")
    public void logout(HttpServletRequest request) {
        sessions.logout(request);
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        return sessions.user(request);
    }

    @GetMapping("/setup")
    public Map<String, Object> setup() {
        return service.setup();
    }

    @PostMapping("/admin/invite")
    public Map<String, Object> invite(HttpServletRequest request) {
        sessions.requireAdmin(request);
        return service.invite();
    }

    @GetMapping("/admin")
    public Map<String, Object> users(HttpServletRequest request) {
        sessions.requireAdmin(request);
        return service.users();
    }

    @PostMapping("/admin/registration")
    public void registration(@RequestBody Map<String, Boolean> data, HttpServletRequest request) {
        sessions.requireAdmin(request);
        service.registration(data);
    }

    @PostMapping("/admin/user/{id}")
    public void enable(@PathVariable long id, @RequestBody Map<String, Boolean> data,
            HttpServletRequest request) {
        sessions.requireAdmin(request);
        service.enable(id, data);
    }

}
