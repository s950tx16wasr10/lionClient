package haven;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import haven.input.TileMath;

/** Pure tests for assign-to-tile snapping math (tile size 11). */
public class TileMathTest {
	@Test
	public void snapsWithinTileToCentre() {
		assertEquals(new Coord(5, 5), TileMath.snap(new Coord(0, 0), 11));
		assertEquals(new Coord(5, 5), TileMath.snap(new Coord(10, 3), 11));
	}

	@Test
	public void snapsAcrossTileBoundaries() {
		assertEquals(new Coord(16, 16), TileMath.snap(new Coord(11, 11), 11));
		assertEquals(new Coord(16, 5), TileMath.snap(new Coord(21, 0), 11));
	}

	@Test
	public void negativeCoordsSnapDown() {
		assertEquals(new Coord(-6, -6), TileMath.snap(new Coord(-1, -1), 11));
		assertEquals(new Coord(-6, -6), TileMath.snap(new Coord(-11, -11), 11));
		assertEquals(new Coord(-17, -17), TileMath.snap(new Coord(-12, -12), 11));
	}
}
