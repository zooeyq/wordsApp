package app.words;

import org.springframework.stereotype.Service;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
class AttemptLimiter {
    private static final long WINDOW_MS = 600_000;
    private static final int MAX_ATTEMPTS = 35;
    private final Map<String, Deque<Long>> attempts = new HashMap<>();

    synchronized void limit(String ip) {
        long now = System.currentTimeMillis();
        attempts.entrySet().removeIf(e -> e.getValue().peekLast() < now - WINDOW_MS);
        var q = attempts.computeIfAbsent(ip, k -> new ArrayDeque<>());
        while (!q.isEmpty() && q.peek() < now - WINDOW_MS)
            q.remove();
        if (q.size() >= MAX_ATTEMPTS)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "请稍后再试");
        q.add(now);
    }
}
