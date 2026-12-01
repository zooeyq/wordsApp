package app.words;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 密码派生与项目根目录解析——不连库，纯逻辑。 */
class AccountsTest {

	final Accounts accounts = new Accounts(null);

	@Test
	void hashIsSaltPlusDigest() {
		String stored = accounts.newHash("correct horse battery");
		assertTrue(stored.matches("[0-9a-f]{64}:[0-9a-f]{64}"), "salt:hash 都是 32 字节十六进制：" + stored);
		assertTrue(accounts.matches("correct horse battery", stored));
	}

	@Test
	void matchesRejectsWrongPassword() {
		String stored = accounts.newHash("correct horse battery");
		assertFalse(accounts.matches("correct horse batteries", stored));
		assertFalse(accounts.matches("", stored));
	}

	@Test
	void saltIsFreshPerCall() {
		assertNotEquals(accounts.newHash("same-password"), accounts.newHash("same-password"), "每次派生都要换盐");
	}

	@Test
	void shortPasswordIsRejected() {
		var error = assertThrows(ResponseStatusException.class, () -> accounts.newHash("short"));
		assertEquals(400, error.getStatusCode().value());
	}

	@Test
	void baseResolvesProjectRoot() {
		Path base = Accounts.base();
		assertTrue(Files.isDirectory(base.resolve("scripts")), "项目根应该能定位到 scripts/：" + base);
		assertTrue(Files.exists(Accounts.resource("src", "main", "resources", "sample.tsv")), "相对项目根能找到资源");
	}
}
