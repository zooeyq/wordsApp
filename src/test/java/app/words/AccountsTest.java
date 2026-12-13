package app.words;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 密码派生与项目根目录解析——不连库，纯逻辑。 */
class AccountsTest {

	final PasswordHasher passwords = new PasswordHasher();

	@Test
	void hashIsSaltPlusDigest() {
		String stored = passwords.newHash("correct horse battery");
		assertTrue(stored.matches("[0-9a-f]{64}:[0-9a-f]{64}"), "salt:hash 都是 32 字节十六进制：" + stored);
		assertTrue(passwords.matches("correct horse battery", stored));
	}

	@Test
	void matchesRejectsWrongPassword() {
		String stored = passwords.newHash("correct horse battery");
		assertFalse(passwords.matches("correct horse batteries", stored));
		assertFalse(passwords.matches("", stored));
	}

	@Test
	void saltIsFreshPerCall() {
		assertNotEquals(passwords.newHash("same-password"), passwords.newHash("same-password"), "每次派生都要换盐");
	}

	@Test
	void shortPasswordIsRejected() {
		var error = assertThrows(ResponseStatusException.class, () -> passwords.newHash("short"));
		assertEquals(400, error.getStatusCode().value());
	}

	@Test
	void baseResolvesProjectRoot() {
		Path base = ProjectPaths.base();
		assertTrue(Files.isDirectory(base.resolve("scripts")), "项目根应该能定位到 scripts/：" + base);
		assertTrue(Files.exists(ProjectPaths.resource("src", "main", "resources", "sample.tsv")), "相对项目根能找到资源");
	}
}
