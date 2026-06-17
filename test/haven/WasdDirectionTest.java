package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import haven.input.WASDMovementController;

/** Deterministic, headless-safe tests for WASD direction math. */
public class WasdDirectionTest {
	private static final int STEP = 88;

	@Test
	public void noKeysHeldIsNull() {
		assertNull(WASDMovementController.offset(false, false, false, false, STEP));
	}

	@Test
	public void oppositeKeysCancel() {
		assertNull(WASDMovementController.offset(true, true, false, false, STEP));
		assertNull(WASDMovementController.offset(false, false, true, true, STEP));
	}

	@Test
	public void cardinals() {
		assertEquals(new Coord(0, -STEP), WASDMovementController.offset(true, false, false, false, STEP));  // W / north
		assertEquals(new Coord(0, STEP), WASDMovementController.offset(false, true, false, false, STEP));    // S / south
		assertEquals(new Coord(-STEP, 0), WASDMovementController.offset(false, false, true, false, STEP));   // A / west
		assertEquals(new Coord(STEP, 0), WASDMovementController.offset(false, false, false, true, STEP));    // D / east
	}

	@Test
	public void diagonalNotLongerThanCardinal() {
		Coord d = WASDMovementController.offset(true, false, false, true, STEP); // up + right
		assertEquals(62, d.x);
		assertEquals(-62, d.y);
		double len = Math.hypot(d.x, d.y);
		assertTrue("diagonal length ~= cardinal step", Math.abs(len - STEP) <= 2.0);
	}

	@Test
	public void threeKeysResolveToCardinal() {
		// up + down cancel on the y axis, right remains -> east cardinal
		assertEquals(new Coord(STEP, 0), WASDMovementController.offset(true, true, false, true, STEP));
	}
}
