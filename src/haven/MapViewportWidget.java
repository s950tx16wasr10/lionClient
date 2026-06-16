package haven;

import haven.geoloc.MapLayer;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static haven.MCache.cmaps;
import static haven.MCache.tilesz;

/**
 * The Master Map's map area as a REAL clipped viewport widget. Owns:
 * <ul>
 *   <li>the map well/frame chrome,</li>
 *   <li>the GL scissor clip (nothing draws outside the inner rect),</li>
 *   <li>pan/zoom state and the world&lt;-&gt;screen {@link MapTransform},</li>
 *   <li>input: drag = pan, wheel = zoom about the cursor, click = select, hover.</li>
 * </ul>
 *
 * <p>{@link #draw} paints the well background, sets the scissor to the inner rect, draws the scene
 * (tiles + overlays) with NO manual clamping (the scissor clips), disables the scissor, then draws
 * the frame/border ON TOP so panned content sits behind it.
 *
 * <p>The window embeds this widget in its map area and reads the current selection through the
 * getters; the toolbar Fit/Cur/+/- call the public viewport methods.
 */
public class MapViewportWidget extends Widget {
	static final int POI_ICON = MapLayerRenderer.POI_ICON;
	private static final Color GRID = new Color(0xC1, 0x9A, 0x3E, 26);
	private static final int INNER = 4; // well inset

	/** Live world state the viewport reads from the window (geoloc/minimap/gobs, scope, palette). */
	public interface Host {
		GeolocManager geoloc();
		MiniMap mini();
		Glob glob();
		boolean browsing();
		long browseSessionId();
		int activeLayer();
		boolean paletteOn(int idx); // P_TILES..P_LABELS indices from MasterMapWindow
		boolean debugTick();
	}

	private final Host host;
	private final TileProvider tiles;
	private final MapSceneRenderer scene = new MapSceneRenderer();

	// view state (world tile units / multiplier)
	private double viewCx, viewCy, zoom = 0.6;
	private boolean viewInit = false;

	// inner viewport rect (widget-local), recomputed each draw
	private int vx, vy, vw, vh;
	private MapTransform xf;

	// interaction
	private boolean panning = false;
	private Coord panLast = Coord.z;
	// click-vs-drag is decided from frame-to-frame deltas accumulated during the grab (those are
	// frame-consistent), NOT from comparing the absolute mousedown coord to the absolute mouseup
	// coord. The candidate selection is resolved at mousedown (draw-frame coords) and applied on
	// mouseup only if the pointer never accumulated more than CLICK_SLOP of travel.
	private static final int CLICK_SLOP = 5;
	private double dragDist = 0;
	private Runnable pendingClick = null;

	// hit lists / selection (read by the window's inspector)
	private final List<MapLayerRenderer.GobMarker> gobMarkers = new ArrayList<MapLayerRenderer.GobMarker>();
	private final List<int[]> claimHits = new ArrayList<int[]>(); // [id,x,y,w,h,tilesW,tilesH]
	private long hoveredGobId = -1;

	public static final int SEL_NONE = 0, SEL_TILE = 1, SEL_GOB = 3, SEL_CLAIM = 4;
	private int selType = SEL_NONE;
	private int selFx, selFy, selLayer;
	private boolean selBrowse, selHasTile;
	private long selGobId = -1;
	private MapLayerRenderer.GobMarker selGobMarker;
	private boolean selGobAnchored;
	private int selClaimId = -1, selClaimTilesW, selClaimTilesH;

	public MapViewportWidget(Coord c, Coord sz, Host host, TileProvider tiles) {
		super(c, sz, host instanceof Widget ? (Widget) host : null);
		this.host = host;
		this.tiles = tiles;
	}

	// allow construction without auto-linking when the host is the parent window
	public MapViewportWidget(UI ui, Coord c, Coord sz, Host host, TileProvider tiles) {
		super(ui, c, sz);
		this.host = host;
		this.tiles = tiles;
	}

	// ---- public view controls (toolbar) ----------------------------------------------

	public double zoom() { return (zoom); }
	public double viewCx() { return (viewCx); }
	public double viewCy() { return (viewCy); }
	public void setView(double cx, double cy) { viewCx = cx; viewCy = cy; }
	public boolean viewInit() { return (viewInit); }
	public void markViewStale() { viewInit = false; }

	public void zoomIn() { zoom = clampZoom(zoom * 1.25); }
	public void zoomOut() { zoom = clampZoom(zoom / 1.25); }

	public void fit() {
		int[] ext = tiles.extent();
		if (ext == null) {
			centerOnPlayer();
			zoom = clampZoom(0.6);
			return;
		}
		viewCx = (ext[0] + ext[2] + 1) / 2.0;
		viewCy = (ext[1] + ext[3] + 1) / 2.0;
		int ts = tiles.tileSize();
		double spanX = (ext[2] - ext[0] + 1) * ts, spanY = (ext[3] - ext[1] + 1) * ts;
		double zx = (Math.max(1, vw) * 0.72) / spanX, zy = (Math.max(1, vh) * 0.72) / spanY;
		zoom = clampZoom(Math.min(zx, zy));
	}

	public void centerOnPlayer() {
		Coord pw = playerWorldGrid();
		if (pw != null) { viewCx = pw.x + 0.5; viewCy = pw.y + 0.5; }
	}

	public void centerOn(double cx, double cy) { viewCx = cx; viewCy = cy; }

	/** First-open / layer-change default: browse-fit, else center on player, else fit tiles. */
	public void initViewIfNeeded() {
		if (viewInit)
			return;
		if (host.browsing()) {
			// Only fit once the freshly-requested scope's tiles are actually promoted; otherwise
			// tileTex still holds the previous session/layer's tiles and we'd briefly fit to a stale
			// extent before snapping to the new one.
			if (tiles.loaded() && !tiles.isEmpty()) { fit(); viewInit = true; }
			return;
		}
		Coord pw = playerWorldGrid();
		if (pw != null) {
			viewCx = pw.x + 0.5; viewCy = pw.y + 0.5;
			if (zoom <= 0) zoom = 0.6;
			viewInit = true;
			return;
		}
		if (!tiles.isEmpty()) { fit(); viewInit = true; }
	}

	private static double clampZoom(double z) {
		return (Math.max(0.02, Math.min(8.0, z)));
	}

	// ---- selection getters (window inspector) ----------------------------------------

	public int selType() { return (selType); }
	public int selFx() { return (selFx); }
	public int selFy() { return (selFy); }
	public int selLayer() { return (selLayer); }
	public boolean selBrowse() { return (selBrowse); }
	public boolean selHasTile() { return (selHasTile); }
	public MapLayerRenderer.GobMarker selGobMarker() { return (selGobMarker); }
	public boolean selGobAnchored() { return (selGobAnchored); }
	public int selClaimId() { return (selClaimId); }
	public int selClaimTilesW() { return (selClaimTilesW); }
	public int selClaimTilesH() { return (selClaimTilesH); }

	public void clearSelection() {
		selType = SEL_NONE; selGobId = -1; selGobMarker = null; selClaimId = -1;
	}

	/** Center the camera on the current selection (Center button in the inspector). */
	public void centerOnSelection() {
		if (selType == SEL_TILE) { viewCx = selFx + 0.5; viewCy = selFy + 0.5; }
		else if (selType == SEL_GOB && selGobMarker != null) { viewCx = selGobMarker.fwx; viewCy = selGobMarker.fwy; }
	}

	int liveDrawn() { return (scene.liveDrawn()); }

	// ---- accessors used by renderers --------------------------------------------------

	Host host() { return (host); }
	TileProvider tiles() { return (tiles); }
	MapTransform xf() { return (xf); }
	int vx() { return (vx); }
	int vy() { return (vy); }
	int vw() { return (vw); }
	int vh() { return (vh); }
	long hoveredGobId() { return (hoveredGobId); }
	long selGobId() { return (selGobId); }
	List<MapLayerRenderer.GobMarker> gobMarkers() { return (gobMarkers); }
	List<int[]> claimHits() { return (claimHits); }

	/**
	 * Test seam: install the world&lt;-&gt;screen transform and matching viewport rect that
	 * {@link #draw} would otherwise build, so input handling can be exercised without GL.
	 */
	void prepareForTest(MapTransform t) {
		this.xf = t;
		this.vx = t.vx; this.vy = t.vy; this.vw = t.vw; this.vh = t.vh;
	}
	static Color gridColor() { return (GRID); }

	// ---- draw -------------------------------------------------------------------------

	public void draw(GOut g) {
		// well chrome (frame fills the whole widget; inner rect is the live map area)
		MasterMapTheme.frame(g, 0, 0, sz.x, sz.y, MasterMapTheme.PANEL_DARK);
		vx = INNER; vy = INNER; vw = sz.x - 2 * INNER; vh = sz.y - 2 * INNER;
		if (vw <= 0 || vh <= 0)
			return;

		tiles.syncIfDirty();
		initViewIfNeeded();
		xf = new MapTransform(viewCx, viewCy, zoom, Math.max(16, tiles.tileSize()), vx, vy, vw, vh);

		// ---- GL scissor: clip the scene to the inner viewport rect ----
		// glScissor (like glViewport) operates in PHYSICAL framebuffer pixels and is NOT affected by
		// the logical glOrtho projection the UI draws under. On a HiDPI/Retina backing the framebuffer
		// is a multiple of the logical AWT size (typically 2x), so g.ul/vx/vy/vw/vh (all logical) must
		// be scaled to physical px or the scissor lands at the wrong, shrunken sub-region. Read the
		// live GL viewport (physical) and derive the logical->physical scale from it. On a 1x display
		// the scale is 1.0 so behaviour is unchanged. Origin is BOTTOM-LEFT.
		final int[] glvp = new int[4];
		g.gl.glGetIntegerv(com.jogamp.opengl.GL.GL_VIEWPORT, glvp, 0);
		final int rootW = Math.max(1, g.root().sz.x), rootH = Math.max(1, g.root().sz.y);
		final double sxk = glvp[2] / (double) rootW, syk = glvp[3] / (double) rootH;
		final int sgx = (int) Math.round((g.ul.x + vx) * sxk);
		final int sgy = (int) Math.round(glvp[3] - (g.ul.y + vy + vh) * syk);
		final int sgw = Math.max(0, (int) Math.round(vw * sxk));
		final int sgh = Math.max(0, (int) Math.round(vh * syk));
		boolean scissored = false;
		try {
			g.gl.glEnable(com.jogamp.opengl.GL.GL_SCISSOR_TEST);
			g.gl.glScissor(sgx, sgy, sgw, sgh);
			scissored = true;
			scene.draw(g, this);
		} finally {
			if (scissored)
				g.gl.glDisable(com.jogamp.opengl.GL.GL_SCISSOR_TEST);
		}

		// frame/border on top so panned content reads as "behind the window"
		g.chcolor(MasterMapTheme.GOLD_DARK);
		g.rect(new Coord(vx - 1, vy - 1), new Coord(vw + 2, vh + 2));
		g.chcolor();
	}

	// ---- world helpers (shared with renderers) ----------------------------------------

	GeolocManager geoloc() { return (host.geoloc()); }
	boolean anchored() { GeolocManager geo = geoloc(); return (geo != null && geo.isAnchored()); }

	/** Player's grid in the active view frame: Ferine when anchored, raw session grid otherwise. */
	Coord playerWorldGrid() {
		try {
			MiniMap mini = host.mini();
			Coord pc = (mini != null) ? mini.getPlayerGridCoord() : null;
			if (pc == null) {
				Glob glob = host.glob();
				if (glob == null || ui == null || ui.mainview == null)
					return (null);
				Gob pl = glob.oc.getgob(ui.mainview.playergob);
				if (pl == null)
					return (null);
				pc = pl.getc().div(tilesz).div(cmaps);
			}
			GeolocManager geo = geoloc();
			if (geo != null && geo.isAnchored())
				return (geo.sessionTileToFerine(pc));
			return (pc);
		} catch (Throwable t) {
			return (null);
		}
	}

	/** True if the player's current layer matches the viewed layer (so live grids are valid). */
	boolean liveAvailable() {
		try {
			MiniMap mini = host.mini();
			if (mini == null)
				return (false);
			GeolocManager geo = geoloc();
			int pl = (geo != null) ? geo.currentLayer() : MapLayer.SURFACE;
			return ((pl == host.activeLayer()) && (mini.getPlayerGridCoord() != null));
		} catch (Throwable t) {
			return (false);
		}
	}

	// ---- input ------------------------------------------------------------------------

	public boolean mousedown(Coord c, int button) {
		if (button != 1)
			return (super.mousedown(c, button));
		// click an on-map marker -> select it
		for (MapLayerRenderer.GobMarker m : gobMarkers)
			if (in(c, m.sx - POI_ICON / 2, m.sy - POI_ICON / 2, POI_ICON, POI_ICON)) { selectGobMarker(m); return (true); }
		// otherwise begin a pan (which becomes a click-select on mouseup if it didn't drag).
		// Resolve the candidate selection HERE, where `c` is in the same (draw) frame as `xf`. The
		// grab-path mouseup coord must not be trusted for hit-testing or the click/drag decision.
		panning = true; panLast = c; dragDist = 0;
		final Coord down = c;
		pendingClick = new Runnable() {
			public void run() {
				if (!selectClaimAt(down))
					selectTile(down);
			}
		};
		if (ui != null)
			ui.grabmouse(this);
		return (true);
	}

	public void mousemove(Coord c) {
		if (panning) {
			double tz = tiles.tileSize() * zoom;
			if (tz > 0) { viewCx -= (c.x - panLast.x) / tz; viewCy -= (c.y - panLast.y) / tz; }
			// accumulate travel from consecutive-frame deltas; the constant frame offset (if any)
			// cancels in a delta, so this is correct regardless of the grab vs draw frame.
			dragDist += Math.abs(c.x - panLast.x) + Math.abs(c.y - panLast.y);
			panLast = c;
			return;
		}
		hoveredGobId = -1;
		for (MapLayerRenderer.GobMarker m : gobMarkers)
			if (in(c, m.sx - POI_ICON / 2, m.sy - POI_ICON / 2, POI_ICON, POI_ICON)) { hoveredGobId = m.gobId; break; }
		super.mousemove(c);
	}

	public boolean mouseup(Coord c, int button) {
		if (panning) {
			panning = false;
			if (ui != null)
				ui.grabmouse(null);
			Runnable click = pendingClick; pendingClick = null;
			if (click != null && dragDist < CLICK_SLOP)
				click.run();
			return (true);
		}
		return (super.mouseup(c, button));
	}

	public boolean mousewheel(Coord c, int amount) {
		// zoom about the cursor: keep the world point under the cursor fixed
		double tz = tiles.tileSize() * zoom;
		double wx = viewCx, wy = viewCy;
		if (tz > 0 && xf != null) {
			wx = viewCx + (c.x - (vx + vw / 2.0)) / tz;
			wy = viewCy + (c.y - (vy + vh / 2.0)) / tz;
		}
		double nz = clampZoom(zoom * (amount < 0 ? 1.15 : 1 / 1.15));
		double ntz = tiles.tileSize() * nz;
		if (ntz > 0) {
			viewCx = wx - (c.x - (vx + vw / 2.0)) / ntz;
			viewCy = wy - (c.y - (vy + vh / 2.0)) / ntz;
		}
		zoom = nz;
		return (true);
	}

	private static boolean in(Coord c, int x, int y, int w, int h) {
		return (c.x >= x && c.x < x + w && c.y >= y && c.y < y + h);
	}

	private void selectGobMarker(MapLayerRenderer.GobMarker m) {
		selType = SEL_GOB; selGobId = m.gobId; selGobMarker = m; selGobAnchored = anchored();
		selClaimId = -1;
	}

	private boolean selectClaimAt(Coord c) {
		for (int[] h : claimHits) {
			if (in(c, h[1], h[2], h[3], h[4])) {
				selType = SEL_CLAIM; selClaimId = h[0]; selClaimTilesW = h[5]; selClaimTilesH = h[6];
				selGobMarker = null;
				return (true);
			}
		}
		return (false);
	}

	private void selectTile(Coord c) {
		if (xf == null)
			return;
		selFx = (int) Math.floor(xf.screenToWorldX(c.x));
		selFy = (int) Math.floor(xf.screenToWorldY(c.y));
		selLayer = host.activeLayer();
		selBrowse = host.browsing();
		selHasTile = tiles.contains(selFx, selFy);
		selType = SEL_TILE; selClaimId = -1; selGobMarker = null;
	}
}
