package haven;

import java.awt.Color;
import java.util.Map;

import static haven.MCache.cmaps;

/**
 * Draws the Master Map scene clipped to the viewport the MiniMap way (no glScissor): the tile layer
 * first (stored tiles + live detailed grids, all under one GL translate+scale so the whole surface
 * pans/zooms as one), then delegates the overlays (claims, markers, grid, you-are-here) to
 * {@link MapLayerRenderer}.
 *
 * <p>Image/text blits are clipped geometrically by Tex.crender to the GOut's ul/sz (resolution-
 * independent, correct on Retina). Raw vector primitives (frect/line/rect) are clamped to the inner
 * viewport rect by {@link #clampFrect}/{@link #clampHLine}/{@link #clampVLine}/{@link #clampRect} in
 * pure logical-int math. Tile edges come from world-coordinate math shared between neighbours, so
 * there are no seams.
 */
public final class MapSceneRenderer {
	private final MapLayerRenderer layers = new MapLayerRenderer();
	private int liveDrawnCount = 0;

	int liveDrawn() { return (liveDrawnCount); }

	public void draw(GOut g, MapViewportWidget vp) {
		MapTransform xf = vp.xf();
		MapViewportWidget.Host host = vp.host();
		TileProvider tiles = vp.tiles();
		int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
		boolean browse = host.browsing();
		boolean anch = vp.anchored();
		double tz = xf.tilePx();
		boolean haveTiles = !tiles.isEmpty() || (!browse && vp.liveAvailable());

		// viewport-local GOut for marker blits (image() clips to its own sz as a safety net)
		GOut mg = g.reclip(new Coord(vx, vy), new Coord(vw, vh));

		// faint grid (only when tiles are readable) — lines land exactly on tile edges; routed through
		// the clamp helpers for safety (the loop already breaks at the viewport edge)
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

		// ---- ONE GL translate+scale for the whole tile canvas ----
		int drawn = 0;
		if (host.paletteOn(MasterMapWindow.P_TILES)) {
			double scale = Math.max(0.02, tz / (double) cmaps.x); // logical px -> screen px
			double ctx = xf.viewCx * cmaps.x, cty = xf.viewCy * cmaps.y;
			final Coord tc = new Coord((int) Math.floor(ctx), (int) Math.floor(cty));
			double fracX = ctx - tc.x, fracY = cty - tc.y;
			Coord hsz = new Coord(Math.max(1, (int) Math.round(vw / scale)), Math.max(1, (int) Math.round(vh / scale)));
			final Coord half = hsz.div(2);
			final GOut sg = mg.reclip(mg.ul.mul((1 - scale) / scale), hsz); // minimap clip trick
			sg.gl.glPushMatrix();
			sg.scale(scale);
			sg.gl.glTranslated(-fracX, -fracY, 0);
			final int[] count = {0};
			tiles.forEachStored(new TileProvider.TileSink() {
				public void tile(int fx, int fy, Tex tex) {
					blitTileScaled(sg, tex, fx, fy, tc, half);
					count[0]++;
				}
			});
			drawn += count[0];
			if (!browse)
				drawn += drawLiveGrids(sg, vp, anch, tc, half);
			sg.gl.glPopMatrix();
		}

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

		// overlays (all inside the scissor)
		layers.draw(g, mg, vp);
	}

	/** Live detailed minimap grids around the player into the GL-scaled canvas; returns count. */
	private int drawLiveGrids(GOut sg, MapViewportWidget vp, boolean anch, Coord tc, Coord half) {
		int n = 0;
		try {
			if (!vp.liveAvailable())
				return (0);
			MiniMap m = vp.host().mini();
			GeolocManager geo = vp.geoloc();
			Coord pc = (m != null) ? m.getPlayerGridCoord() : null;
			if (pc == null)
				return (0);
			double tzf = Math.max(1.0, vp.xf().tilePx());
			int rad = Math.min(64, (int) Math.ceil(Math.max(vp.vw(), vp.vh()) / (2.0 * tzf)) + 2);
			for (int dy = -rad; dy <= rad; dy++) {
				for (int dx = -rad; dx <= rad; dx++) {
					Coord cg = pc.add(dx, dy);
					Tex t = TileProvider.liveGridTex(m, cg);
					if (t == null)
						continue;
					Coord w = (anch && geo != null) ? geo.sessionTileToFerine(cg) : cg;
					blitTileScaled(sg, t, w.x, w.y, tc, half);
					n++;
				}
			}
		} catch (Throwable t) {
		}
		liveDrawnCount = n;
		return (n);
	}

	/** Blit one grid Tex at world grid cell (cgx,cgy) inside the GL-scaled canvas (logical = tile units). */
	private static void blitTileScaled(GOut sg, Tex t, int cgx, int cgy, Coord tc, Coord half) {
		if (t == null)
			return;
		sg.image(t, new Coord(cgx * cmaps.x - tc.x + half.x, cgy * cmaps.y - tc.y + half.y), new Coord(cmaps.x, cmaps.y));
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
