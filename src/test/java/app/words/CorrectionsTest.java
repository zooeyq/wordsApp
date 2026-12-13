package app.words;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 校订表启动时既要改词库，也要把导入时复制进词表的旧释义刷新掉，但不能覆盖用户手写的释义。 */
@SpringBootTest
@Transactional
class CorrectionsTest {

	@Autowired
	JdbcTemplate db;

	@Autowired
	LexiconInitializer initializer;

	@Test
	void correctedGlossReplacesIncompleteEcdictOnes() {
		assertTrue(db.queryForObject("select meaning from lexicon where word='loophole'", String.class).contains("漏洞"),
				"loophole 的释义应补上「漏洞」");
		assertEquals("校订", db.queryForObject("select source from lexicon where word='loophole'", String.class));
	}

	@Test
	void importedEntriesAreRefreshedButHandEditedOnesAreNot() throws Exception {
		db.update("insert into lists(uid,name) values(null,'corrections-test')");
		long lid = db.queryForObject("select id from lists where name='corrections-test'", Long.class);
		db.update("insert into entries(lid,word,meaning,source) values(?,?,'n. 枪眼；小窗','ECDICT')", lid, "Loophole");
		db.update("insert into entries(lid,word,meaning,source) values(?,?,'我自己写的','手动录入')", lid, "LOOPHOLE");

		initializer.correct();

		assertEquals("校订", db.queryForObject("select source from entries where lid=? and word='Loophole'", String.class, lid));
		assertTrue(db.queryForObject("select meaning from entries where lid=? and word='Loophole'", String.class, lid).contains("漏洞"));
		assertEquals("我自己写的", db.queryForObject("select meaning from entries where lid=? and word='LOOPHOLE'", String.class, lid));
	}
}
