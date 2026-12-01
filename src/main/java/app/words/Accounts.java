package app.words;

import java.util.*;
import java.security.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.file.*;
import java.time.Instant;
import jakarta.servlet.http.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

@RestController @RequestMapping("/api")
public class Accounts {
 final JdbcTemplate db;
 final SecureRandom random=new SecureRandom();
 final Map<String,Deque<Long>> attempts=new HashMap<>();
 Accounts(JdbcTemplate db){this.db=db;}
 static ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}
 /** 项目根目录：找含 scripts/ 的那一层。先看 jar/classes 所在目录（Spring Boot 的 ApplicationHome 在 fat jar 里也准），
   *  再从当前目录往上找，都没有就用当前目录。 */ 
 static Path base(){
  var cwd=Path.of("").toAbsolutePath();
  try{var dir=new org.springframework.boot.system.ApplicationHome(Accounts.class).getDir().toPath();
   for(int i=0;i<4&&dir!=null;i++,dir=dir.getParent())if(Files.isDirectory(dir.resolve("scripts")))return dir;
  }catch(Exception ignored){}
  for(var dir=cwd;dir!=null;dir=dir.getParent())if(Files.isDirectory(dir.resolve("scripts")))return dir;
  return cwd;
 }
 /** 相对于项目根目录的资源路径（scripts/ocr.ps1、data/mailbox.txt…），与启动时的工作目录无关。 */
 static Path resource(String... parts){
  var rel=Path.of(String.join("/",parts));
  var rooted=base().resolve(rel);
  return Files.exists(rooted)?rooted:Path.of("").toAbsolutePath().resolve(rel);
 }
 static String field(Map<String,String> m,String k,int max){String v=m.getOrDefault(k,"").strip();if(v.isEmpty()||v.length()>max)throw bad("请检查输入内容");return v;}
 String nonce(){byte[] b=new byte[32];random.nextBytes(b);return HexFormat.of().formatHex(b);}
 String hash(String pw,String salt){try{var spec=new PBEKeySpec(pw.toCharArray(),HexFormat.of().parseHex(salt),210000,256);return salt+":"+HexFormat.of().formatHex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());}catch(Exception e){throw new IllegalStateException(e);}}
 String newHash(String pw){if(pw.length()<8||pw.length()>160)throw bad("密码需要 8 至 160 个字符");return hash(pw,nonce());}
 boolean matches(String pw,String stored){return pw.length()<=160&&MessageDigest.isEqual(hash(pw,stored.split(":")[0]).getBytes(),stored.getBytes());}
 synchronized void limit(String ip){long now=System.currentTimeMillis(); attempts.entrySet().removeIf(e->e.getValue().peekLast()<now-600000);var q=attempts.computeIfAbsent(ip,k->new ArrayDeque<>());while(!q.isEmpty()&&q.peek()<now-600000)q.remove();if(q.size()>=35)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"请稍后再试");q.add(now);}
 Map<String,Object> user(HttpServletRequest r){var s=r.getSession(false);if(s!=null&&s.getAttribute("uid")!=null){var rows=db.queryForList("select id,email,admin,rev from account where id=? and enabled=true and verified=true and rev=?",s.getAttribute("uid"),s.getAttribute("rev"));if(!rows.isEmpty())return rows.get(0);}throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");}
 void admin(HttpServletRequest r){if(!Boolean.TRUE.equals(user(r).get("ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
 String token(Long uid,String purpose,int hours){String t=nonce();db.update("insert into token values(?,?,?,DATEADD('HOUR',?,CURRENT_TIMESTAMP))",t,uid,purpose,hours);return t;}
 Long consume(String t,String purpose){var rows=db.queryForList("select uid from token where code=? and purpose=? and expires>CURRENT_TIMESTAMP for update",t,purpose);if(rows.isEmpty())throw bad("凭证无效或已过期");db.update("delete from token where code=?",t);return (Long)rows.get(0).get("UID");}
 void deliver(String email,String t,String action){String body=action+"验证码（一次有效）："+t;
 try{if(System.getenv("WORDS_SMTP_HOST")!=null){var p=new ProcessBuilder("python","-X","utf8",resource("scripts","mail.py").toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();try(var w=p.outputWriter(java.nio.charset.StandardCharsets.UTF_8)){w.write(email+"\n"+body);}if(!p.waitFor(25,java.util.concurrent.TimeUnit.SECONDS)||p.exitValue()!=0){p.destroyForcibly();throw new Exception();}}
 else {var f=resource("data","mailbox.txt");Files.createDirectories(f.getParent());Files.writeString(f,Instant.now()+" "+email+" "+body+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}}catch(Exception e){throw bad("邮件投递失败，请联系站主");}}
 @PostMapping("/register") @Transactional public void register(@RequestBody Map<String,String> m,HttpServletRequest r){limit(r.getRemoteAddr());boolean open=db.queryForObject("select registration from settings where id=1 for update",Boolean.class);if(!open)throw bad("注册已暂停");String email=field(m,"email",254).toLowerCase(Locale.ROOT);if(!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))throw bad("邮箱格式有误");boolean first=db.queryForObject("select count(*) from account",Integer.class)==0;if(!first)consume(m.get("invite"),"invite");db.update("insert into account(email,hash,admin) values(?,?,?)",email,newHash(m.getOrDefault("password","")),first);long id=db.queryForObject("select id from account where email=?",Long.class,email);deliver(email,token(id,"verify",24),"激活账号");}
 @PostMapping("/verify") @Transactional public void verify(@RequestBody Map<String,String> m){db.update("update account set verified=true where id=?",consume(m.get("code"),"verify"));}
 @PostMapping("/recover") @Transactional public void recover(@RequestBody Map<String,String> m,HttpServletRequest r){limit(r.getRemoteAddr());var rows=db.queryForList("select id,email,verified from account where email=? and enabled=true",field(m,"email",254).toLowerCase(Locale.ROOT));if(!rows.isEmpty()){var u=rows.get(0);boolean v=(boolean)u.get("VERIFIED");deliver((String)u.get("EMAIL"),token((Long)u.get("ID"),v?"reset":"verify",1),v?"重置密码":"激活账号");}}
 @PostMapping("/reset") @Transactional public void reset(@RequestBody Map<String,String> m){long id=consume(m.get("code"),"reset");change(id,m.getOrDefault("password",""));}
 void change(long id,String pw){db.update("update account set hash=?,rev=rev+1 where id=?",newHash(pw),id);db.update("delete from token where uid=? and purpose='reset'",id);}
 @PostMapping("/password") @Transactional public void password(@RequestBody Map<String,String> m,HttpServletRequest r){long id=(long)user(r).get("ID");limit(r.getRemoteAddr());if(!matches(m.getOrDefault("old",""),db.queryForObject("select hash from account where id=?",String.class,id)))throw bad("当前密码有误");change(id,m.getOrDefault("password",""));}
 @PostMapping("/login") public void login(@RequestBody Map<String,String> m,HttpServletRequest r){limit(r.getRemoteAddr());var rows=db.queryForList("select * from account where email=? and enabled=true and verified=true",field(m,"email",254).toLowerCase(Locale.ROOT));if(rows.isEmpty()||!matches(m.getOrDefault("password",""),(String)rows.get(0).get("HASH")))throw bad("登录失败，请检查密码、邮箱验证和账号状态");if(r.getSession(false)!=null)r.getSession().invalidate();var s=r.getSession(true);s.setAttribute("uid",rows.get(0).get("ID"));s.setAttribute("rev",rows.get(0).get("REV"));}
 @PostMapping("/logout") public void logout(HttpServletRequest r){if(r.getSession(false)!=null)r.getSession().invalidate();}
 @GetMapping("/me") public Object me(HttpServletRequest r){return user(r);}
 @GetMapping("/setup") public Object setup(){return Map.of("first",db.queryForObject("select count(*) from account",Integer.class)==0,"localMail",System.getenv("WORDS_SMTP_HOST")==null);}
 @PostMapping("/admin/invite") public Object invite(HttpServletRequest r){admin(r);return Map.of("code",token(null,"invite",48));}
 @GetMapping("/admin") public Object users(HttpServletRequest r){admin(r);return Map.of("users",db.queryForList("select id,email,enabled,verified from account order by id"),"open",db.queryForObject("select registration from settings where id=1",Boolean.class));}
 @PostMapping("/admin/registration") public void registration(@RequestBody Map<String,Boolean> m,HttpServletRequest r){admin(r);db.update("update settings set registration=? where id=1",Boolean.TRUE.equals(m.get("open")));}
 @PostMapping("/admin/user/{id}") public void enable(@PathVariable long id,@RequestBody Map<String,Boolean> m,HttpServletRequest r){admin(r);db.update("update account set enabled=?,rev=rev+1 where id=? and admin=false",m.get("enabled"),id);}
}
