package app.words;

import java.util.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.io.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import static app.words.Accounts.*;

@RestController @RequestMapping("/api")
public class Notebook {
 final JdbcTemplate db; final Accounts accounts;
 Notebook(JdbcTemplate db,Accounts accounts){this.db=db;this.accounts=accounts;}
 long uid(HttpServletRequest r){return (long)accounts.user(r).get("ID");}
 void own(long id,long u){if(db.queryForObject("select count(*) from lists where id=? and uid=?",Integer.class,id,u)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"词表不存在");}
 @Bean ApplicationRunner seed(){return args->{try(var in=new BufferedReader(new InputStreamReader(new ClassPathResource("sample.tsv").getInputStream(),java.nio.charset.StandardCharsets.UTF_8))){for(String line:in.lines().toList()){var c=line.split("\\t");if(db.queryForObject("select count(*) from lexicon where word=?",Integer.class,c[0])==0)db.update("insert into lexicon(word,ipa,meaning,source,exchange) values(?,?,?,?,?)",c[0],c[1],c[2],"内置示例",c.length>3?c[3]:"");}}};}
 @GetMapping("/sample") public Object sample(){return db.queryForList("select word,ipa,meaning,source,exchange from lexicon where source='内置示例' order by word limit 12");}
 @GetMapping("/lists") public Object lists(HttpServletRequest r){return db.queryForList("select l.id,l.name,count(e.id) as total from lists l left join entries e on e.lid=l.id where l.uid=? group by l.id,l.name order by l.id desc",uid(r));}
 @GetMapping("/lists/{id}") public Object list(@PathVariable long id,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="100") int size,HttpServletRequest r){own(id,uid(r));
  int total=db.queryForObject("select count(*) from entries where lid=?",Integer.class,id);
  int per=size<=0?Math.max(total,1):Math.min(size,1000);
  int pages=Math.max(1,(total+per-1)/per);
  int cur=Math.max(1,Math.min(page,pages));
  var items=size<=0?db.queryForList("select * from entries where lid=? order by id",id):db.queryForList("select * from entries where lid=? order by id limit ? offset ?",id,per,(cur-1)*per);
  return Map.of("total",total,"page",cur,"size",per,"pages",pages,"items",items);}
 @PostMapping("/lists/{id}/rename") public void rename(@PathVariable long id,@RequestBody Map<String,String> m,HttpServletRequest r){own(id,uid(r));db.update("update lists set name=? where id=?",field(m,"name",100),id);}
 @DeleteMapping("/lists/{id}") public void delete(@PathVariable long id,HttpServletRequest r){own(id,uid(r));db.update("delete from lists where id=?",id);}
 @DeleteMapping("/lists/{id}/entries/{entry}") public void remove(@PathVariable long id,@PathVariable long entry,HttpServletRequest r){own(id,uid(r));db.update("delete from entries where lid=? and id=?",id,entry);}
 record Item(String word,String ipa,String meaning,String source,String exchange){}
 record Batch(Long listId,String name,List<Item> items){}
 static String clean(String s,int max){if(s==null)return "";if(s.length()>max)throw bad("字段过长");return s.strip();}
 @PostMapping("/import") @Transactional public Object save(@RequestBody Batch b,HttpServletRequest r){long u=uid(r);db.queryForObject("select id from account where id=? for update",Long.class,u);if(b.items()==null||b.items().size()>1000)throw bad("每批最多 1000 条");long id;
 if(b.listId()==null){String name=clean(b.name(),100);if(name.isEmpty())throw bad("请输入词表名");db.update("insert into lists(uid,name) select ?,? where not exists(select 1 from lists where uid=? and name=?)",u,name,u,name);id=db.queryForObject("select id from lists where uid=? and name=?",Long.class,u,name);}else{id=b.listId();own(id,u);}
 int added=0,pending=0,skipped=0,dupes=0;var seen=new HashSet<String>();for(Item e:b.items()){String w=clean(e.word(),120),m=clean(e.meaning(),50000);if(w.isBlank()){skipped++;continue;}if(!seen.add(w)){dupes++;continue;}int n=db.update("insert into entries(lid,word,ipa,meaning,source,exchange) select ?,?,?,?,?,? where not exists(select 1 from entries where lid=? and word=?)",id,w,clean(e.ipa(),2000),m,clean(e.source(),200),clean(e.exchange(),2000),id,w);if(n>0){added++;if(m.isEmpty())pending++;}else dupes++;}return Map.of("id",id,"added",added,"duplicates",dupes,"pending",pending,"skipped",skipped);}
 @PutMapping("/lists/{id}/entries/{entry}") public void edit(@PathVariable long id,@PathVariable long entry,@RequestBody Item e,HttpServletRequest r){own(id,uid(r));String w=clean(e.word(),120);if(w.isEmpty())throw bad("请输入单词");db.update("update entries set word=?,ipa=?,meaning=?,exchange=?,source='手动录入' where id=? and lid=?",w,clean(e.ipa(),2000),clean(e.meaning(),50000),clean(e.exchange(),2000),entry,id);}
 @GetMapping("/search") public Object search(@RequestParam String q,HttpServletRequest r){long u=uid(r);long total=db.queryForObject("select count(*) from entries e join lists l on e.lid=l.id where l.uid=? and locate(lower(?),lower(e.word))>0",Long.class,u,q);var items=db.queryForList("select e.*,l.name from entries e join lists l on e.lid=l.id where l.uid=? and locate(lower(?),lower(e.word))>0 order by e.word,l.id limit 300",u,q);return Map.of("total",total,"shown",items.size(),"items",items);}
 @PostMapping("/lookup") public Object lookup(@RequestBody List<String> words,HttpServletRequest r){uid(r);if(words.size()>1000)throw bad("每批最多 1000 条");var keys=new LinkedHashSet<String>();for(String raw:words){String w=clean(raw,120);keys.add(w);if(w.length()>1&&!w.equals(w.toUpperCase(Locale.ROOT)))keys.add(w.toLowerCase(Locale.ROOT));}
  var exact=new HashMap<String,Item>();var loose=new HashMap<String,Item>();var all=new ArrayList<>(keys);
  for(int from=0;from<all.size();from+=400){var part=all.subList(from,Math.min(all.size(),from+400));StringBuilder sql=new StringBuilder("select word,ipa,meaning,source,exchange from lexicon where word in (");for(int i=0;i<part.size();i++)sql.append(i==0?"?":",?");sql.append(")");for(var row:db.queryForList(sql.toString(),part.toArray())){var it=new Item((String)row.get("WORD"),Objects.toString(row.get("IPA"),""),Objects.toString(row.get("MEANING"),""),Objects.toString(row.get("SOURCE"),""),Objects.toString(row.get("EXCHANGE"),""));exact.putIfAbsent(it.word(),it);loose.putIfAbsent(it.word().toLowerCase(Locale.ROOT),it);}}
  var out=new ArrayList<Item>(words.size());for(String raw:words){String w=clean(raw,120);Item hit=exact.get(w);if(hit==null&&w.length()>1&&!w.equals(w.toUpperCase(Locale.ROOT)))hit=loose.get(w.toLowerCase(Locale.ROOT));out.add(hit==null?new Item(w,"","","待补全",""):new Item(w,hit.ipa(),hit.meaning(),hit.source(),hit.exchange()));}return out;}
 @PostMapping("/ocr") public Object ocr(@RequestParam("image") MultipartFile f,HttpServletRequest r)throws Exception{uid(r);if(f.isEmpty()||f.getSize()>12*1024*1024)throw bad("图片应小于 12 MB");Path dir=Files.createTempDirectory("words-ocr"),pic=dir.resolve("input"),out=dir.resolve("output.txt");try{f.transferTo(pic);ProcessBuilder pb=System.getProperty("os.name").startsWith("Windows")?new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-ExecutionPolicy","Bypass","-File",resource("scripts","ocr.ps1").toString(),pic.toString(),out.toString()):new ProcessBuilder("tesseract",pic.toString(),dir.resolve("output").toString(),"-l","eng");Process proc=pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();if(!proc.waitFor(45,TimeUnit.SECONDS)){proc.destroyForcibly();throw bad("识别超时，请裁小图片重试");}if(proc.exitValue()!=0||!Files.exists(out))throw bad("无法识别图片，请确认英文 OCR 组件已安装，或手动输入");return Map.of("text",Files.readString(out));}finally{try(var walk=Files.walk(dir)){walk.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}}
 @GetMapping("/ocr/languages") public Object ocrLanguages(HttpServletRequest r)throws Exception{uid(r);if(!System.getProperty("os.name").startsWith("Windows"))return Map.of("engine","tesseract","english",true);Process proc=new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-ExecutionPolicy","Bypass","-File",resource("scripts","ocr.ps1").toString(),"-Languages").start();String engine="";var langs=new ArrayList<String>();try(var in=new BufferedReader(new InputStreamReader(proc.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))){for(String line:in.lines().toList()){if(line.startsWith("engine="))engine=line.substring(7).trim();else if(line.startsWith("language="))langs.add(line.substring(9).trim());}}proc.waitFor(15,TimeUnit.SECONDS);return Map.of("engine",engine,"english",langs.stream().anyMatch(x->x.startsWith("en")),"languages",langs);}
}