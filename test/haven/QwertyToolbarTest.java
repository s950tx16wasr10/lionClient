package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.awt.event.KeyEvent;

import org.junit.Test;

import haven.input.QwertyKeymap;

/** Pure tests for QWERTY toolbar key mapping and WASD conflict resolution. */
public class QwertyToolbarTest {
	@Test
	public void topRowMapsToSlots() {
		assertEquals(0, QwertyKeymap.slot(KeyEvent.VK_Q));
		assertEquals(1, QwertyKeymap.slot(KeyEvent.VK_W));
		assertEquals(5, QwertyKeymap.slot(KeyEvent.VK_Y));
		assertEquals(9, QwertyKeymap.slot(KeyEvent.VK_P));
	}

	@Test
	public void nonTopRowKeysAreUnmapped() {
		assertEquals(-1, QwertyKeymap.slot(KeyEvent.VK_A)); // home row, not in this toolbar
		assertEquals(-1, QwertyKeymap.slot(KeyEvent.VK_S));
		assertEquals(-1, QwertyKeymap.slot(KeyEvent.VK_D));
		assertEquals(-1, QwertyKeymap.slot(KeyEvent.VK_1));
	}

	@Test
	public void plainKeysFireWhenWasdOff() {
		assertTrue(QwertyKeymap.fires(false, true, false, false, false, false));
		assertTrue(QwertyKeymap.fires(false, true, true, false, false, false)); // shift ok
	}

	@Test
	public void modifierHotkeysNeverFireToolbar() {
		assertFalse(QwertyKeymap.fires(false, true, false, true, false, false)); // alt (speed hotkey)
		assertFalse(QwertyKeymap.fires(false, true, false, false, true, false)); // ctrl
		assertFalse(QwertyKeymap.fires(false, true, false, false, false, true)); // meta
	}

	@Test
	public void wasdRequiresShiftSoWStillWalks() {
		assertFalse(QwertyKeymap.fires(true, true, false, false, false, false)); // plain -> no
		assertTrue(QwertyKeymap.fires(true, true, true, false, false, false));   // shift -> fire
	}

	@Test
	public void wasdWithoutRequireModFiresPlain() {
		assertTrue(QwertyKeymap.fires(true, false, false, false, false, false));
	}
}
