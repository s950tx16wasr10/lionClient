package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Render-math test for the Master Map viewport: adjacent grid cells, drawn with the SAME
 * world-coordinate edge math the renderer uses ({@link MapTransform#tileEdgeX}/{@code tileEdgeY}),
 * must share exact integer boundaries at every zoom — no seams, no overlaps. Pure math, no GL.
 */
public class MapTransformNoGapTest {
	private static final double[] ZOOMS = {0.2, 0.5, 1.0, 1.25, 2.0};
	private static final int TILE = 100;
	private static final int VX = 4, VY = 4, VW = 800, VH = 600;

	private static MapTransform xf(double zoom, double cx, double cy) {
		return (new MapTransform(cx, cy, zoom, TILE, VX, VY, VW, VH));
	}

	@Test
	public void horizontalEdgesAbutNoGap() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 12.5, 7.5);
			for (int x = -5; x < 5; x++) {
				int rightOfX = t.tileEdgeX(x + 1);   // tile x's right boundary
				int leftOfNext = t.tileEdgeX(x + 1); // tile x+1's left boundary (same world edge)
				assertEquals("zoom=" + z + " x=" + x + " right(x) must equal left(x+1)", rightOfX, leftOfNext);
				// and via tileRect: r[x].x1 == r[x+1].x0
				RectI a = t.tileRect(x, 0), b = t.tileRect(x + 1, 0);
				assertEquals("zoom=" + z + " x=" + x + " seam", a.x1(), b.x0());
			}
		}
	}

	@Test
	public void verticalEdgesAbutNoGap() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 3.0, 9.0);
			for (int y = -5; y < 5; y++) {
				RectI a = t.tileRect(0, y), b = t.tileRect(0, y + 1);
				assertEquals("zoom=" + z + " y=" + y + " bottom(y) must equal top(y+1)", a.y1(), b.y0());
			}
		}
	}

	@Test
	public void noOverlapEitherDirection() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 0.25, -0.75); // fractional center -> sub-tile pan
			for (int x = -4; x < 4; x++) {
				RectI a = t.tileRect(x, 0), b = t.tileRect(x + 1, 0);
				assertTrue("no overlap x zoom=" + z, b.x0() >= a.x1());
				assertEquals("no gap x zoom=" + z, a.x1(), b.x0());
			}
		}
	}

	@Test
	public void rowWidthsSumWithoutDrift() {
		// The summed widths of N adjacent cells equal the single edge span across all of them,
		// so independently-rounded per-tile widths can never accumulate a gap.
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 5.5, 5.5);
			int first = t.tileEdgeX(0), last = t.tileEdgeX(10);
			int summed = 0;
			for (int x = 0; x < 10; x++)
				summed += t.tileRect(x, 0).w;
			assertEquals("zoom=" + z + " summed widths == total span", last - first, summed);
		}
	}
}
