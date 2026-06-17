package haven.alerts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure tests for alert classification and once-per-gob suppression. */
public class AlertsTest {
	@Test
	public void classifyBeastsAndForage() {
		assertEquals(AlertType.TROLL, AlertClassifier.classify("gfx/kritter/troll/troll"));
		assertEquals(AlertType.BEAR, AlertClassifier.classify("gfx/kritter/bear/bear"));
		assertEquals(AlertType.RAM, AlertClassifier.classify("gfx/kritter/bram/bram"));
		assertEquals(AlertType.BLUEBELL, AlertClassifier.classify("gfx/terobjs/herbs/chimingbluebell"));
		assertEquals(AlertType.FLOTSAM, AlertClassifier.classify("gfx/terobjs/flotsam"));
		assertEquals(AlertType.PEARL, AlertClassifier.classify("gfx/terobjs/pearl"));
	}

	@Test
	public void classifyUnknownIsNull() {
		assertNull(AlertClassifier.classify("gfx/terobjs/tree/oak"));
		assertNull(AlertClassifier.classify(null));
	}

	@Test
	public void seenSuppressesRepeatPerGobAndType() {
		AlertSeen s = new AlertSeen();
		assertTrue(s.firstTime(100, AlertType.BEAR));
		assertFalse(s.firstTime(100, AlertType.BEAR)); // repeat suppressed
		assertTrue(s.firstTime(100, AlertType.TROLL)); // different type fires
		assertTrue(s.firstTime(200, AlertType.BEAR));  // different gob fires
	}

	@Test
	public void forgetLetsADespawnedGobReAlert() {
		AlertSeen s = new AlertSeen();
		s.firstTime(50, AlertType.BEAR);
		s.firstTime(50, AlertType.TROLL);
		s.forget(50); // gob despawned, sound-memo off
		assertTrue(s.firstTime(50, AlertType.BEAR)); // fires again on return
		assertTrue(s.firstTime(50, AlertType.TROLL));
	}

	@Test
	public void clearLetsAlertsFireAgain() {
		AlertSeen s = new AlertSeen();
		s.firstTime(1, AlertType.PEARL);
		s.clear();
		assertEquals(0, s.size());
		assertTrue(s.firstTime(1, AlertType.PEARL));
	}
}
