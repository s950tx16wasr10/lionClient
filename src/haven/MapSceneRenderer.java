package haven;

import haven.geoloc.MapProbeLog;

import java.awt.Color;

import static haven.MCache.cmaps;

/**
 * Draws the Master Map TERRAIN exactly like the in-game {@link MiniMap}: ONE {@code g.scale} canvas
 * with every tile drawn at its NATIVE pixel size at a fixed grid position — NOT as per-tile scaled
 * destination rects. The whole tile surface translates/scales as a single canvas, so dragging at high
 * zoom no longer resamples each detailed tile per frame (which made the terrain shimmer/"swim").
 *
 * <p>The pass:
 * <ol>
 *   <li>fill the inner viewport with a neutral map colour FIRST (the MiniMap's {@code bg} equivalent),
 *       so any uncovered edge/gap shows the fill, never black — this is the proper fix for the old
 *       edge "breathing", instead of bringing back per-tile scaling;</li>
 *   <li>build a child {@code GOut} via the MiniMap reclip-trick, push {@code glScale(scale)} then a
 *       sub-tile {@code glTranslate(-frac)}, and blit every stored + live grid texture at NATIVE size
 *       (no destination-size argument) at its fixed grid position;</li>
 *   <li>draw the overlays (grid lines, claims, markers, extent, you-are-here) at screen coords in the
 *       viewport-local {@code GOut}, projected through {@link MapTransform} so they align with the
 *       canvas tiles to within ~1px.</li>
 * </ol>
 *
 * <p>Clipping is the MiniMap way (no glScissor): {@code Tex.crender} clips every image blit to the
 * GOut's ul/sz (logical px, Retina-safe); raw vector primitives go through the {@code clamp*} helpers
 * in pure logical-int math. Overlay tile edges come from {@link MapTransform}'s shared canvas math, so
 * there are no seams.
 */
public final class MapSceneRenderer {
	/** Below this on-screen scale (grid &lt; ~50px) the viewer uses only simple/flat tiles, no detailed
	 * PNG fetches — mirrors the in-game minimap's most-zoomed-out level (its min scale is 0.5). */
	private static final double DETAIL_MIN = 0.5;
	/** Neutral map fill behind the tiles (the MiniMap's tiled {@code bg} equivalent): uncovered edges/gaps
	 * show this muted panel colour, never black. */
	private static final Color MAP_BG = MasterMapTheme.PANEL_DARK;

	private final MapLayerRenderer layers = new MapLayerRenderer();
	private int liveDrawnCount = 0;
	private long lastProbeMs = 0;

	int liveDrawn() { return (liveDrawnCount); }

	/** Throttled (~1s) diagnostic: what the viewer's tiles actually resolve to. Gated by mapprobe. */
	private void probeTiles(MapViewportWidget vp, MapTransform xf, double scale, boolean useDetail, int drawn) {
		if (!MapProbeLog.enabled())
			return;
		long now = System.currentTimeMillis();
		if (now - lastProbeMs < 1000)
			return;
		lastProbeMs = now;
		String live = MiniMap.viewerTexStatsReset();   // detail/simple/streaming/null over the live grids
		String stored = TileProvider.storedTexStatsReset(); // detail/flat over the DB tiles
		MapProbeLog.log("mm-tiles",
			"zoom=" + String.format("%.3f", xf.zoom) + " scale=" + String.format("%.3f", scale)
			+ " gridPx=" + Math.round(scale * cmaps.x) + " useDetail=" + useDetail
			+ " browsing=" + vp.host().browsing() + " drawn=" + drawn
			+ " storedTotal=" + vp.tiles().size() + " stored{" + stored + "}"
			+ " live{" + live + "}");
	}

	public void draw(GOut g, MapViewportWidget vp) {
		MapTransform xf = vp.xf();
		MapViewportWidget.Host host = vp.host();
		TileProvider tiles = vp.tiles();
		int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
		boolean browse = host.browsing();
		boolean anch = vp.anchored();
		double tz = xf.tilePx();
		boolean haveTiles = !tiles.isEmpty() || (!browse && vp.liveAvailable());

		// viewport-local GOut for the canvas + marker blits (image() clips to its own sz via crender)
		GOut mg = g.reclip(new Coord(vx, vy), new Coord(vw, vh));

		// ---- 1) neutral map fill FIRST (the MiniMap 'bg'): any uncovered edge/gap shows this, never
		// black. This is the proper fix for the old per-tile-scaled "breathing" edge -- the canvas draws
		// tiles native and may not reach the very edge, so the fill backs it. ----
		if (host.paletteOn(MasterMapWindow.P_TILES)) {
			mg.chcolor(MAP_BG);
			mg.frect(Coord.z, new Coord(vw, vh));
			mg.chcolor();
		}

		// faint grid (only when tiles are readable) — lines land on tile edges via the shared canvas math
		if (tz >= 12 && haveTiles && host.paletteOn(MasterMapWindow.P_TILES)) {
			g.chcolor(MapViewportWidget.gridColor());
			int fx0 = (int) Math.floor(xf.screenToWorldX(vx));
			for (int fx = fx0; ; fx++) { int sx = xf.tileEdgeX(fx); if (sx > vx + vw) break; if (sx >= vx) clampVLine(g, vp, vy, vy + vh, sx); }
			int fy0 = (int) Math.floor(xf.screenToWorldY(vy));
			for (int fy = fy0; ; fy++) { int sy = xf.tileEdgeY(fy); if (sy > vy + vh) break; if (sy >= vy) clampHLine(g, vp, vx, vx + vw, sy); }
			g.chcolor();
		}

		// mapped-extent shadow (clamped to the viewport — no screen-sized alpha fill)
		int[] ext = (!browse && !tiles.isEmpty()) ? extentScreen(xf, tiles) : null;
		if (ext != null && host.paletteOn(MasterMapWindow.P_TILES)) {
			g.chcolor(new Color(0, 0, 0, 90));
			clampFrect(g, vp, ext[0] + 3, ext[1] + 3, ext[2], ext[3]);
			g.chcolor();
		}

		// ---- 2) terrain under ONE g.scale canvas: every tile drawn at NATIVE size at a fixed grid
		// position; drag = glTranslate, zoom = glScale. No per-tile scaled destination rect, so detailed
		// tiles are no longer independently resampled each frame (no shimmer), and the surface pans/zooms
		// as one. ----
		int drawn = 0;
		final double scale = xf.scale();                 // == zoom (guarded > 0)
		final int nativeTileSize = xf.nativeTileSize();  // tex pixel width; tiles drawn at this size
		// Detailed terrain is only worth fetching when a grid is shown big enough to read it; below
		// DETAIL_MIN the viewer uses only the instantly-available simple/flat tiles (no detailed-PNG storm).
		boolean useDetail = scale >= DETAIL_MIN;
		if (host.paletteOn(MasterMapWindow.P_TILES) && scale > 0) {
			// MiniMap reclip-trick: maps the glScaled child GOut's logical clip onto the viewport rect.
			final GOut sg = mg.reclip(mg.ul.mul((1 - scale) / scale),
			                          new Coord(xf.hszX(), xf.hszY()));
			sg.gl.glPushMatrix();
			sg.scale(scale);                              // ONE scale matrix for the whole canvas
			sg.gl.glTranslated(-xf.fracX(), -xf.fracY(), 0); // smooth sub-pixel pan at high zoom
			final int[] count = {0};
			tiles.forEachStored(useDetail, new TileProvider.TileSink() {
				public void tile(int fx, int fy, Tex tex) {
					if (blitNative(sg, xf, tex, fx, fy)) count[0]++;
				}
			});
			drawn += count[0];
			if (!browse)
				drawn += drawLiveGrids(sg, vp, anch, useDetail);
			sg.gl.glPopMatrix();
		}

		probeTiles(vp, xf, scale, useDetail, drawn);

		// extent frame outline (over the tiles), each side clamped to the viewport
		if (ext != null && host.paletteOn(MasterMapWindow.P_TILES)) {
			g.chcolor(MasterMapTheme.GOLD_DARK);
			clampRect(g, vp, ext[0] - 1, ext[1] - 1, ext[2] + 2, ext[3] + 2);
			g.chcolor();
		}

		// empty-state messaging
		if (host.paletteOn(MasterMapWindow.P_TILES) && drawn == 0) {
			MasterMapTheme.ctext(g, browse ? "This session has no tiles on this layer." : "No mapped tiles for this view.",
			                     vx + vw / 2, vy + vh / 2 - 8, MasterMapTheme.TEXT_MUTED);
			if (!browse)
				MasterMapTheme.ctext(g, anch ? "Move through the world or switch to a mapped layer."
				                             : "Walk around to map your surroundings.", vx + vw / 2, vy + vh / 2 + 10, MasterMapTheme.TEXT_MUTED);
		}

		// overlays (claims/markers/player) — screen coords, aligned to the canvas via MapTransform
		layers.draw(g, mg, vp);
	}

	/** Live minimap grids around the player, each blitted NATIVE into the canvas; returns count. */
	private int drawLiveGrids(GOut sg, MapViewportWidget vp, boolean anch, boolean useDetail) {
		int n = 0;
		try {
			if (!vp.liveAvailable())
				return (0);
			MiniMap m = vp.host().mini();
			GeolocManager geo = vp.geoloc();
			Coord pc = (m != null) ? m.getPlayerGridCoord() : null;
			if (pc == null)
				return (0);
			MapTransform xf = vp.xf();
			double tzf = Math.max(1.0, xf.tilePx());
			int rad = Math.min(64, (int) Math.ceil(Math.max(vp.vw(), vp.vh()) / (2.0 * tzf)) + 2);
			for (int dy = -rad; dy <= rad; dy++) {
				for (int dx = -rad; dx <= rad; dx++) {
					Coord cg = pc.add(dx, dy);
					Tex t = TileProvider.liveGridTex(m, cg, useDetail);
					if (t == null)
						continue;
					Coord w = (anch && geo != null) ? geo.sessionTileToFerine(cg) : cg;
					if (blitNative(sg, xf, t, w.x, w.y))
						n++;
				}
			}
		} catch (Throwable t) {
		}
		liveDrawnCount = n;
		return (n);
	}

	/**
	 * Blit one grid Tex at its fixed grid position inside the {@code glScale}d canvas, at the tex's
	 * NATIVE pixel size (no destination-size argument — that is exactly what the MiniMap does and is the
	 * whole point: detailed tiles are never independently resampled). {@code sg} is the child GOut under
	 * the scale+translate matrix; {@code crender} clips an oversized edge tile to the viewport. The draw
	 * position is the shared canvas math {@code fx*nativeTileSize - tcX + hszX/2}. Skips null/out-of-view.
	 */
	private static boolean blitNative(GOut sg, MapTransform xf, Tex t, int fx, int fy) {
		if (t == null)
			return (false);
		if (xf.cellOutside(fx, fy))
			return (false);
		sg.image(t, new Coord((int) xf.tileDrawX(fx), (int) xf.tileDrawY(fy)));
		return (true);
	}

	/** Screen rect (x,y,w,h) of the stored-tile bounding box, with seam-free edges. */
	private static int[] extentScreen(MapTransform xf, TileProvider tiles) {
		int[] ext = tiles.extent();
		if (ext == null)
			return (null);
		int x = xf.tileEdgeX(ext[0]), y = xf.tileEdgeY(ext[1]);
		return (new int[] {x, y, xf.tileEdgeX(ext[2] + 1) - x, xf.tileEdgeY(ext[3] + 1) - y});
	}

	// ---- logical-int clip helpers (the MiniMap-style vector clip) ----------------------
	// crender clips every image/text blit to the GOut's ul/sz, but raw vector primitives
	// (frect/line/rect/fellipse) are NOT clipped by anything. These intersect each vector with the
	// inner viewport rect [vx,vy,vw,vh] in pure logical integer math (resolution-independent, correct
	// on Retina) so nothing bleeds outside the well now that the glScissor is gone. The viewport rect
	// covers x in [vx, vx+vw], y in [vy, vy+vh].

	/** Fill the part of (x,y,w,h) that lies inside the inner viewport rect; draws nothing if empty. */
	static void clampFrect(GOut g, MapViewportWidget vp, int x, int y, int w, int h) {
		int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
		int x0 = Math.max(x, vx), y0 = Math.max(y, vy);
		int x1 = Math.min(x + w, vx + vw), y1 = Math.min(y + h, vy + vh);
		if (x1 > x0 && y1 > y0)
			g.frect(new Coord(x0, y0), new Coord(x1 - x0, y1 - y0));
	}

	/** Draw a 1px horizontal segment at y from x0..x1, clamped to the viewport (nothing if y outside). */
	static void clampHLine(GOut g, MapViewportWidget vp, int x0, int x1, int y) {
		int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
		if (y < vy || y > vy + vh)
			return;
		int a = Math.max(Math.min(x0, x1), vx), b = Math.min(Math.max(x0, x1), vx + vw);
		if (b >= a)
			g.line(new Coord(a, y), new Coord(b, y), 1);
	}

	/** Draw a 1px vertical segment at x from y0..y1, clamped to the viewport (nothing if x outside). */
	static void clampVLine(GOut g, MapViewportWidget vp, int y0, int y1, int x) {
		int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
		if (x < vx || x > vx + vw)
			return;
		int a = Math.max(Math.min(y0, y1), vy), b = Math.min(Math.max(y0, y1), vy + vh);
		if (b >= a)
			g.line(new Coord(x, a), new Coord(x, b), 1);
	}

	/** Draw a 1px outline of (x,y,w,h) with each side clamped to the viewport (matches GOut.rect bounds). */
	static void clampRect(GOut g, MapViewportWidget vp, int x, int y, int w, int h) {
		int top = y, bot = y + h - 1, left = x, right = x + w - 1;
		clampHLine(g, vp, left, right, top);
		clampHLine(g, vp, left, right, bot);
		clampVLine(g, vp, top, bot, left);
		clampVLine(g, vp, top, bot, right);
	}
}
