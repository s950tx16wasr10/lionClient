package haven.scripts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure tests for the dual-format (Groovy + union jbot) script metadata parser. */
public class ScriptMetadataTest {
	@Test
	public void parsesGroovyHeader() {
		ScriptMetadata m = ScriptMetadata.parse("x.groovy",
				"// @name Mine Checker\n// @description Checks supports\n// @hotkey F3\nprintln 'hi'");
		assertEquals("Mine Checker", m.name);
		assertEquals("Checks supports", m.description);
		assertEquals("F3", m.hotkey);
		assertFalse(m.hidden);
	}

	@Test
	public void parsesUnionJbotHeader() {
		ScriptMetadata m = ScriptMetadata.parse("Farmer.jbot",
				"//#!name = Farmer\n//#!tooltip = Auto farm\n//#!hotkey = F\n//#!dontshow\nvar x = 1;");
		assertEquals("Farmer", m.name);
		assertEquals("Auto farm", m.description);
		assertEquals("F", m.hotkey);
		assertTrue(m.hidden);
	}

	@Test
	public void defaultsNameToFilename() {
		ScriptMetadata m = ScriptMetadata.parse("carrots.groovy", "println 'no header'");
		assertEquals("carrots", m.name);
		assertNull(m.description);
	}

	@Test
	public void stopsAtFirstCodeLine() {
		ScriptMetadata m = ScriptMetadata.parse("x.groovy", "// @name Real\ncode()\n// @hotkey F9");
		assertEquals("Real", m.name);
		assertNull(m.hotkey); // the @hotkey after the code line is not part of the header
	}
}
