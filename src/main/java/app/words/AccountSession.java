package app.words;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@Service
class AccountSession {
    private final JdbcTemplate db;

    AccountSession(JdbcTemplate db) {
        this.db = db;
    }

    Map<String, Object> user(HttpServletRequest r) {
        var s = r.getSession(false);
        if (s != null && s.getAttribute("uid") != null) {
            var rows = db.queryForList(
                    "select id,email,admin,rev from account where id=? and enabled=true and verified=true and rev=?",
                    s.getAttribute("uid"), s.getAttribute("rev"));
            if (!rows.isEmpty())
                return rows.get(0);
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
    }

    void requireAdmin(HttpServletRequest r) {
        if (!Boolean.TRUE.equals(user(r).get("ADMIN")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    void start(HttpServletRequest request, AccountService.Login account) {
        logout(request);
        var session = request.getSession(true);
        session.setAttribute("uid", account.id());
        session.setAttribute("rev", account.revision());
    }

    void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null)
            session.invalidate();
    }
}
