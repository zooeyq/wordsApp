package app.words;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import static app.words.Input.*;

@Service
class AccountService {
    private final JdbcTemplate db;
    private final PasswordHasher passwords;
    private final MailService mail;

    AccountService(JdbcTemplate db, PasswordHasher passwords, MailService mail) {
        this.db = db;
        this.passwords = passwords;
        this.mail = mail;
    }

    private String token(Long uid, String purpose, int hours) {
        String code = passwords.nonce();
        db.update("insert into token values(?,?,?,DATEADD('HOUR',?,CURRENT_TIMESTAMP))", code, uid,
                purpose, hours);
        return code;
    }

    private Long consume(String code, String purpose) {
        var rows = db.queryForList(
                "select uid from token where code=? and purpose=? and expires>CURRENT_TIMESTAMP for update",
                code, purpose);
        if (rows.isEmpty())
            throw bad("凭证无效或已过期");
        db.update("delete from token where code=?", code);
        return (Long) rows.get(0).get("UID");
    }

    @Transactional
    public void register(Map<String, String> data) {
        boolean open = db.queryForObject("select registration from settings where id=1 for update",
                Boolean.class);
        if (!open)
            throw bad("注册已暂停");
        String email = field(data, "email", 254).toLowerCase(Locale.ROOT);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
            throw bad("邮箱格式有误");
        boolean first = db.queryForObject("select count(*) from account", Integer.class) == 0;
        if (!first)
            consume(data.get("invite"), "invite");
        db.update("insert into account(email,hash,admin) values(?,?,?)", email,
                passwords.newHash(data.getOrDefault("password", "")), first);
        long id = db.queryForObject("select id from account where email=?", Long.class, email);
        mail.deliver(email, token(id, "verify", 24), "激活账号");
    }

    @Transactional
    public void verify(Map<String, String> data) {
        db.update("update account set verified=true where id=?", consume(data.get("code"), "verify"));
    }

    @Transactional
    public void recover(Map<String, String> data) {
        var rows = db.queryForList(
                "select id,email,verified from account where email=? and enabled=true",
                field(data, "email", 254).toLowerCase(Locale.ROOT));
        if (!rows.isEmpty()) {
            var account = rows.get(0);
            boolean verified = (boolean) account.get("VERIFIED");
            mail.deliver((String) account.get("EMAIL"),
                    token((Long) account.get("ID"), verified ? "reset" : "verify", 1),
                    verified ? "重置密码" : "激活账号");
        }
    }

    @Transactional
    public void reset(Map<String, String> data) {
        long id = consume(data.get("code"), "reset");
        change(id, data.getOrDefault("password", ""));
    }

    @Transactional
    public void password(Map<String, String> data, long id) {

        if (!passwords.matches(data.getOrDefault("old", ""),
                db.queryForObject("select hash from account where id=?", String.class, id)))
            throw bad("当前密码有误");
        change(id, data.getOrDefault("password", ""));
    }

    record Login(long id, int revision) {
    }

    public Login login(Map<String, String> data) {
        var rows = db.queryForList(
                "select id,rev,hash from account where email=? and enabled=true and verified=true",
                field(data, "email", 254).toLowerCase(Locale.ROOT));
        if (rows.isEmpty() || !passwords.matches(data.getOrDefault("password", ""),
                (String) rows.get(0).get("HASH")))
            throw bad("登录失败，请检查密码、邮箱验证和账号状态");
        var account = rows.get(0);
        return new Login((Long) account.get("ID"), (Integer) account.get("REV"));
    }

    public Map<String, Object> setup() {
        return Map.of("first", db.queryForObject("select count(*) from account", Integer.class) == 0,
                "localMail", mail.localMail());
    }

    public Map<String, Object> invite() {
        return Map.of("code", token(null, "invite", 48));
    }

    public Map<String, Object> users() {
        return Map.of("users",
                db.queryForList("select id,email,enabled,verified from account order by id"), "open",
                db.queryForObject("select registration from settings where id=1", Boolean.class));
    }

    public void registration(Map<String, Boolean> data) {
        db.update("update settings set registration=? where id=1",
                Boolean.TRUE.equals(data.get("open")));
    }

    public void enable(long id, Map<String, Boolean> data) {
        db.update("update account set enabled=?,rev=rev+1 where id=? and admin=false",
                data.get("enabled"), id);
    }

    private void change(long id, String pw) {
        db.update("update account set hash=?,rev=rev+1 where id=?", passwords.newHash(pw), id);
        db.update("delete from token where uid=? and purpose='reset'", id);
    }
}
