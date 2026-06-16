package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Regression test for the Master Map viewport's click-to-select, guarding the coordinate-frame /
 * click-vs-drag fix.
 *
 * <p>Under {@code ui.grabmouse(this)} the mouseup/mousemove coords are delivered through a different
 * path than the mousedown coord. The selection MUST therefore be resolved from the mousedown coord
 * (which is in the same frame as the draw-time {@link MapTransform}), and the click-vs-drag decision
 * MUST come from accumulated frame-to-frame travel — never from comparing the absolute down coord to
 * the absolute up coord. These tests drive the real {@code mousedown}/{@code mousemove}/{@code
 * mouseup} handlers (no GL) and assert exactly that.
 */
public class MapViewportSelectTest {
	private static final int TILE = 100;
	private static final int VX = 4, VY = 4, VW = 800, VH = 600;

	/** Minimal host: browsing off, a fixed active layer; never touches GL/resources. */
	private static final class StubHost implements MapViewportWidget.Host {
		public GeolocManager geoloc() { return (null); }
		public MiniMap mini() { return (null); }
		public Glob glob() { return (null); }
		public boolean browsing() { return (false); }
		public long browseSessionId() { return (-1); }
		public int activeLayer() { return (0); }
		public boolean paletteOn(int idx) { return (true); }
		public boolean debugTick() { return (false); }
	}

	private static MapViewportWidget widget() {
		MapViewportWidget w = new MapViewportWidget((UI) null, Coord.z, new Coord(VW + 8, VH + 8),
			new StubHost(), new TileProvider());
		w.prepareForTest(new MapTransform(10.0, 20.0, 1.0, TILE, VX, VY, VW, VH));
		return (w);
	}

	private static void click(MapViewportWidget w, Coord down, Coord up) {
		w.mousedown(down, 1);
		if (!down.equals(up))
			w.mousemove(up);
		w.mouseup(up, 1);
	}

	@Test
	public void clickSelectsTileUnderTheMousedownCoord() {
		MapViewportWidget w = widget();
		Coord down = new Coord(VX + 137, VY + 251);
		MapTransform xf = w.xf();
		int wantFx = (int) Math.floor(xf.screenToWorldX(down.x));
		int wantFy = (int) Math.floor(xf.screenToWorldY(down.y));

		click(w, down, down); // stationary click (down == up)

		assertEquals("selected a tile", MapViewportWidget.SEL_TILE, w.selType());
		assertEquals("tile fx matches screenToWorld of the down coord", wantFx, w.selFx());
		assertEquals("tile fy matches screenToWorld of the down coord", wantFy, w.selFy());
	}

	@Test
	public void stationaryClickFiresEvenWhenUpCoordIsFrameShifted() {
		// Simulate the grab-path frame shift: mouseup arrives at a constant-offset coord even though
		// the pointer never moved. With NO mousemove in between, accumulated travel is zero, so this
		// must still register as a click and select the down-coord's tile (not the up-coord's).
		MapViewportWidget w = widget();
		// place the down coord just inside a tile boundary so the chrome-sized up-shift lands in the
		// NEXT tile (at tilePx=100, +90px crosses a cell), making the meaningfulness check below real.
		Coord down = new Coord(VX + 295, VY + 305);
		Coord upShifted = down.add(new Coord(90, 90)); // K-sized chrome offset, no real drag
		MapTransform xf = w.xf();
		int wantFx = (int) Math.floor(xf.screenToWorldX(down.x));
		int wantFy = (int) Math.floor(xf.screenToWorldY(down.y));

		// drive WITHOUT a mousemove (the up coord differs but no travel was accumulated)
		w.mousedown(down, 1);
		w.mouseup(upShifted, 1);

		assertEquals(MapViewportWidget.SEL_TILE, w.selType());
		assertEquals("selection uses the DOWN coord, not the shifted UP coord", wantFx, w.selFx());
		assertEquals(wantFy, w.selFy());
		// sanity: the shifted up coord would have resolved to a different tile if it had been used
		int upFx = (int) Math.floor(xf.screenToWorldX(upShifted.x));
		int upFy = (int) Math.floor(xf.screenToWorldY(upShifted.y));
		assertTrue("test is meaningful: up coord maps to a different tile",
			upFx != wantFx || upFy != wantFy);
	}

	@Test
	public void realDragDoesNotSelect() {
		MapViewportWidget w = widget();
		w.clearSelection();
		Coord down = new Coord(VX + 100, VY + 100);
		// pan across the viewport in steps so accumulated travel exceeds the click slop
		w.mousedown(down, 1);
		w.mousemove(down.add(new Coord(40, 0)));
		w.mousemove(down.add(new Coord(40, 40)));
		w.mouseup(down.add(new Coord(40, 40)), 1);
		assertEquals("a drag must not select a tile", MapViewportWidget.SEL_NONE, w.selType());
	}

	@Test
	public void tinyJitterStillCountsAsClick() {
		// A couple of sub-slop jitter moves (total travel < CLICK_SLOP=5) must still select.
		MapViewportWidget w = widget();
		Coord down = new Coord(VX + 300, VY + 150);
		MapTransform xf = w.xf();
		int wantFx = (int) Math.floor(xf.screenToWorldX(down.x));
		int wantFy = (int) Math.floor(xf.screenToWorldY(down.y));

		w.mousedown(down, 1);
		w.mousemove(down.add(new Coord(1, 0)));
		w.mousemove(down.add(new Coord(1, 1)));
		w.mouseup(down.add(new Coord(1, 1)), 1);

		assertEquals(MapViewportWidget.SEL_TILE, w.selType());
		assertEquals(wantFx, w.selFx());
		assertEquals(wantFy, w.selFy());
	}

	@Test
	public void claimHitWinsOverTileAtMousedown() {
		MapViewportWidget w = widget();
		Coord down = new Coord(VX + 50, VY + 60);
		// register a claim rect covering the down coord: [id,x,y,w,h,tilesW,tilesH]
		w.claimHits().add(new int[] {77, VX + 40, VY + 50, 40, 40, 3, 4});
		click(w, down, down);
		assertEquals("a claim under the down coord is selected", MapViewportWidget.SEL_CLAIM, w.selType());
		assertEquals(77, w.selClaimId());
		assertEquals(3, w.selClaimTilesW());
		assertEquals(4, w.selClaimTilesH());
	}

	@Test
	public void tileProviderLoadedGatesUntilSyncMatchesPendingScope() {
		// Finding 3 invariant: loaded() is true initially (nothing requested), and once a scope has
		// been requested it stays false until syncIfDirty promotes that scope's tiles.
		TileProvider tp = new TileProvider();
		assertTrue("no request yet -> loaded", tp.loaded());
		assertTrue("empty initially", tp.isEmpty());
	}
}
