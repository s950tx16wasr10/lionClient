package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Renderer-contract test pinning the ONE-CANVAS terrain technique (draw every tile at NATIVE size
 * under a single {@code g.scale} matrix, exactly like the in-game MiniMap) and FAILING the regressed
 * per-tile-scaled-destination approach.
 *
 * <p>The previous regression drew each tile with {@code g.image(tex, pos, new Coord(tilePx, tilePx))}
 * — a per-tile scaled destination rect that resamples every detailed tile independently each frame
 * (terrain shimmer/"swim" while panning). This test asserts that {@link MapTransform} exposes the
 * canvas params the renderer feeds {@code glScale}/{@code glTranslate}, that a tile's native draw
 * position is {@code fx*nativeTileSize - tcX + hszX/2} (NO destination size), and that the per-tile
 * scaled destination size {@code round(nativeTileSize*scale)} is NOT how the canvas places tiles.
 * Pure math, no GL.
 */
public class MapRendererContractTest {
	private static final int TILE = 100;
	private static final int VX = 4, VY = 4, VW = 800, VH = 600;
	private static final double[] ZOOMS = {0.2, 0.5, 1.0, 1.25, 2.0, 4.0};

	private static MapTransform xf(double zoom, double cx, double cy) {
		return (new MapTransform(cx, cy, zoom, TILE, VX, VY, VW, VH));
	}

	/** The canvas exposes the exact params the renderer feeds glScale/glTranslate. */
	@Test
	public void canvasParamsAreExposedAndConsistent() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 12.5, 7.5);
			assertEquals("nativeTileSize is the tex pixel width", TILE, t.nativeTileSize());
			// scale == zoom (guarded > 0); tilePx == scale * nativeTileSize (NOT an independent rounding)
			assertEquals("scale == zoom", Math.max(0.02, z), t.scale(), 1e-12);
			assertEquals("tilePx == scale*nativeTileSize", t.scale() * t.nativeTileSize(), t.tilePx(), 1e-9);
			assertTrue("scale must be > 0 so the canvas inverts", t.scale() > 0);
			// hsz is the descaled viewport span the glScaled child GOut covers
			assertEquals("hszX == round(vw/scale)", Math.max(1, (int) Math.round(VW / t.scale())), t.hszX());
			assertEquals("hszY == round(vh/scale)", Math.max(1, (int) Math.round(VH / t.scale())), t.hszY());
			// tc + frac reconstruct the view centre in native px (the smooth-pan split)
			assertEquals("tcX + fracX == viewCx*nativeTileSize", 12.5 * TILE, t.tcX() + t.fracX(), 1e-9);
			assertEquals("tcY + fracY == viewCy*nativeTileSize", 7.5 * TILE, t.tcY() + t.fracY(), 1e-9);
			assertTrue("fracX in [0,1)", t.fracX() >= 0 && t.fracX() < 1);
			assertTrue("fracY in [0,1)", t.fracY() >= 0 && t.fracY() < 1);
		}
	}

	/** A tile is placed by its NATIVE draw position {@code fx*nativeTileSize - tcX + hszX/2}. */
	@Test
	public void tileNativeDrawPositionMatchesCanvasFormula() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 3.0, 9.0);
			int n = t.nativeTileSize();
			for (int fx = -4; fx <= 4; fx++) {
				long want = (long) fx * n - t.tcX() + t.hszX() / 2;
				assertEquals("native draw x for fx=" + fx + " zoom=" + z, want, t.tileDrawX(fx));
			}
			for (int fy = -4; fy <= 4; fy++) {
				long want = (long) fy * n - t.tcY() + t.hszY() / 2;
				assertEquals("native draw y for fy=" + fy + " zoom=" + z, want, t.tileDrawY(fy));
			}
		}
	}

	/**
	 * Adjacent tiles' native draw positions are exactly one nativeTileSize apart at EVERY zoom — there
	 * is no per-tile destination-size resampling. With per-tile scaled dest rects the on-screen step
	 * was {@code round(nativeTileSize*scale)} (which drifts/wobbles with rounding); here the step is a
	 * constant native {@code nativeTileSize} and the single glScale handles the zoom uniformly.
	 */
	@Test
	public void adjacentTilesStepByNativeSizeNotScaledDest() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 5.25, -2.75);
			int n = t.nativeTileSize();
			for (int fx = -3; fx < 3; fx++) {
				long step = t.tileDrawX(fx + 1) - t.tileDrawX(fx);
				assertEquals("native step is exactly nativeTileSize (no scaled dest), zoom=" + z,
				             (long) n, step);
			}
			// guard the regression directly: at most zooms the per-tile scaled dest size differs from
			// the native size, so a renderer that stepped by the scaled dest would NOT match.
			int scaledDest = (int) Math.round(n * t.scale());
			if (z != 1.0)
				assertNotEquals("per-tile scaled dest size must not equal the native step at zoom=" + z,
				                (long) scaledDest, (long) n);
		}
	}

	/**
	 * The OVERLAY mapping ({@code worldToScreen}) lands on the SAME pixel the canvas draws the tile to,
	 * to within ~1px. The canvas draws tile-corner fx at child-GOut logical {@code tileDrawX(fx)}; under
	 * the {@code -frac} translate and {@code scale} matrix (with the minimap reclip-trick offset
	 * {@code vx}) that is device {@code vx + scale*(tileDrawX(fx) - fracX)}. worldToScreenX(fx) must
	 * match that to <= 1px so claims/markers/grid sit on the terrain.
	 */
	@Test
	public void overlayMappingAgreesWithCanvasWithinOnePx() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 6.5, 4.25);
			for (int fx = -3; fx <= 3; fx++) {
				double canvasDeviceX = t.vx + t.scale() * (t.tileDrawX(fx) - t.fracX());
				int overlay = t.worldToScreenX(fx);
				assertTrue("overlay x within 1px of canvas at fx=" + fx + " zoom=" + z + " (overlay="
				           + overlay + " canvas=" + canvasDeviceX + ")",
				           Math.abs(overlay - canvasDeviceX) <= 1.0);
			}
			for (int fy = -3; fy <= 3; fy++) {
				double canvasDeviceY = t.vy + t.scale() * (t.tileDrawY(fy) - t.fracY());
				int overlay = t.worldToScreenY(fy);
				assertTrue("overlay y within 1px of canvas at fy=" + fy + " zoom=" + z,
				           Math.abs(overlay - canvasDeviceY) <= 1.0);
			}
		}
	}

	/**
	 * Parity guard (regression for the integer-vs-float hsz/2 overlay drift): pick a viewport+zoom that
	 * yields an ODD descaled span ({@code hsz = round(vw/scale)}), where the canvas's integer {@code hsz/2}
	 * (used by {@link MapTransform#tileDrawX}) differs from the true half {@code hsz/2.0} by 0.5 native px,
	 * i.e. {@code scale*0.5} on screen — up to ~4px at the max zoom. Before the fix the overlay centre used
	 * the float half and drifted off the tiles; this asserts hsz really is odd (so the case is exercised)
	 * and that overlays still land within ~1px of where the canvas draws the tiles on BOTH axes.
	 */
	@Test
	public void overlayMappingAgreesWhenDescaledSpanIsOdd() {
		// vw=vh=308 at zoom 8 -> round(308/8)=round(38.5)=39 (ODD) on both axes; float-half drift would be 4px.
		final int oddVW = 308, oddVH = 308;
		final double oddZoom = 8.0;
		MapTransform t = new MapTransform(6.5, 4.25, oddZoom, TILE, VX, VY, oddVW, oddVH);
		assertTrue("test must exercise an ODD hszX (else it does not guard the parity bug), got " + t.hszX(),
		           (t.hszX() & 1) == 1);
		assertTrue("test must exercise an ODD hszY, got " + t.hszY(), (t.hszY() & 1) == 1);
		for (int fx = -3; fx <= 3; fx++) {
			double canvasDeviceX = t.vx + t.scale() * (t.tileDrawX(fx) - t.fracX());
			int overlay = t.worldToScreenX(fx);
			assertTrue("odd-span overlay x within 1px of canvas at fx=" + fx + " (overlay=" + overlay
			           + " canvas=" + canvasDeviceX + ")", Math.abs(overlay - canvasDeviceX) <= 1.0);
		}
		for (int fy = -3; fy <= 3; fy++) {
			double canvasDeviceY = t.vy + t.scale() * (t.tileDrawY(fy) - t.fracY());
			int overlay = t.worldToScreenY(fy);
			assertTrue("odd-span overlay y within 1px of canvas at fy=" + fy + " (overlay=" + overlay
			           + " canvas=" + canvasDeviceY + ")", Math.abs(overlay - canvasDeviceY) <= 1.0);
		}
	}

	/**
	 * The view centre maps to the canvas centre {@code vx + scale*(hszX/2)} with INTEGER {@code hszX/2}
	 * (NOT necessarily vx+vw/2, and NOT the true half hszX/2.0). The canvas draws tile corners with the
	 * same integer {@code hszX/2} via {@link MapTransform#tileDrawX}, so the overlay centre must use the
	 * SAME integer half or it drifts by {@code scale*0.5px} whenever hsz is odd.
	 */
	@Test
	public void viewCentreIsTheCanvasCentre() {
		for (double z : ZOOMS) {
			MapTransform t = xf(z, 1.5, 8.5);
			assertEquals("centerX == vx + scale*(hszX/2) [integer half]", t.vx + t.scale() * (t.hszX() / 2), t.centerX(), 1e-9);
			assertEquals("centerY == vy + scale*(hszY/2) [integer half]", t.vy + t.scale() * (t.hszY() / 2), t.centerY(), 1e-9);
			// the view centre world coord projects to that canvas centre
			assertEquals("worldToScreenX(viewCx) == round(centerX)", (int) Math.round(t.centerX()), t.worldToScreenX(t.viewCx));
			assertEquals("worldToScreenY(viewCy) == round(centerY)", (int) Math.round(t.centerY()), t.worldToScreenY(t.viewCy));
		}
	}
}
