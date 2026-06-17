package haven.chat;

import static org.junit.Assert.assertEquals;

import java.time.LocalTime;

import org.junit.Test;

/** Pure tests for chat-log filename sanitization and line formatting. */
public class ChatLoggerTest {
	@Test
	public void sanitizeKeepsSafeChars() {
		assertEquals("Area_Chat", ChatLogger.sanitize("Area Chat"));
		assertEquals("party-1_2", ChatLogger.sanitize("party-1 2"));
		assertEquals("Abc_123", ChatLogger.sanitize("Abc_123"));
	}

	@Test
	public void sanitizeBlocksPathTraversal() {
		assertEquals("___etc_passwd", ChatLogger.sanitize("../etc/passwd"));
		assertEquals("a_b", ChatLogger.sanitize("a/b"));
		assertEquals("a_b", ChatLogger.sanitize("a\\b"));
	}

	@Test
	public void sanitizeReplacesUnicodeAndSymbols() {
		assertEquals("B_b_l", ChatLogger.sanitize("Båbël")); // Båbël -> B_b_l
	}

	@Test
	public void sanitizeHandlesEmptyAndNull() {
		assertEquals("unknown", ChatLogger.sanitize(null));
		assertEquals("unknown", ChatLogger.sanitize(""));
	}

	@Test
	public void formatLineIsTimestamped() {
		assertEquals("[14:03:07] hello", ChatLogger.formatLine(LocalTime.of(14, 3, 7), "hello"));
		assertEquals("[00:00:00] ", ChatLogger.formatLine(LocalTime.of(0, 0, 0), ""));
	}
}
