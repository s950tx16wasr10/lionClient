package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Clip/transform test for the Master Map viewport: screenToWorld(worldToScreen(p)) round-trips,
 * a tile far outside the viewport is reported as clippable (skip-able), and {@link RectI}'s
 * intersect/contains behave. Pure math, no GL.
 */
public class MapTransformClipTest {
	private static final int TILE = 100;
	private static final int VX = 4, VY = 4, VW = 800, VH = 600;

	private static MapTransform xf(double zoom, double cx, double cy) {
		return (new MapTransform(cx, cy, zoom, TILE, VX, VY, VW, VH));
	}

	@Test
	public void roundTripScreenWorldScreen() {
		double[] zooms = {0.2, 0.5, 1.0, 1.25, 2.0};
		for (double z : zooms) {
			MapTransform t = xf(z, 10.0, 20.0);
			for (double wx = -3.5; wx <= 3.5; wx += 1.0) {
				for (double wy = -3.5; wy <= 3.5; wy += 1.0) {
					double ww = 10.0 + wx, wh = 20.0 + wy;
					double sx = t.centerX() + (ww - t.viewCx) * t.tilePx();
					double sy = t.centerY() + (wh - t.viewCy) * t.tilePx();
					double bx = t.screenToWorldX(sx), by = t.screenToWorldY(sy);
					assertEquals("world x round-trips at zoom=" + z, ww, bx, 1e-9);
					assertEquals("world y round-trips at zoom=" + z, wh, by, 1e-9);
				}
			}
		}
	}

	@Test
	public void screenWorldScreenIntegerRoundTrip() {
		MapTransform t = xf(1.0, 0.0, 0.0); // tilePx = 100 -> integer-exact
		for (int sx = VX; sx < VX + VW; sx += 37) {
			double wx = t.screenToWorldX(sx);
			int back = t.worldToScreenX(wx);
			assertEquals("screen x reconstructs", sx, back);
		}
	}

	@Test
	public void cellInsideIsNotClipped() {
		MapTransform t = xf(1.0, 4.0, 3.0); // center world (4,3) at viewport center
		// cell containing the center is inside the viewport
		assertFalse("center cell visible", t.cellOutside(4, 3));
	}

	@Test
	public void cellFarOutsideIsClipped() {
		MapTransform t = xf(1.0, 0.0, 0.0);
		// viewport spans ~ +/- 4 tiles around origin at zoom 1 (800/100/2). A cell at x=100 is far out.
		assertTrue("far cell to the right is skippable", t.cellOutside(100, 0));
		assertTrue("far cell below is skippable", t.cellOutside(0, 100));
		assertTrue("far cell up-left is skippable", t.cellOutside(-100, -100));
	}

	@Test
	public void rectIntersectAndContains() {
		RectI a = new RectI(0, 0, 100, 100);
		RectI b = new RectI(50, 50, 100, 100);
		RectI i = a.intersect(b);
		assertEquals(50, i.x);
		assertEquals(50, i.y);
		assertEquals(50, i.w);
		assertEquals(50, i.h);
		assertTrue(a.contains(new Coord(10, 10)));
		assertFalse(a.contains(new Coord(100, 100))); // exclusive upper edge
		RectI disjoint = new RectI(0, 0, 10, 10).intersect(new RectI(50, 50, 10, 10));
		assertTrue("disjoint -> empty", disjoint.isEmpty());
	}

	@Test
	public void viewportClipsToInnerRect() {
		MapTransform t = xf(0.5, 0.0, 0.0);
		RectI vp = t.viewport();
		assertEquals(VX, vp.x);
		assertEquals(VY, vp.y);
		assertEquals(VW, vp.w);
		assertEquals(VH, vp.h);
		// a tile rect fully outside intersected with the viewport is empty
		RectI far = t.tileRect(500, 500);
		assertTrue(vp.intersect(far).isEmpty());
	}
}
