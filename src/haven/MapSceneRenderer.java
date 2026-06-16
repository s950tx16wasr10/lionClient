package haven;

import java.awt.Color;
import java.util.Map;

import static haven.MCache.cmaps;

/**
 * Draws the Master Map scene INSIDE the viewport's GL scissor: the tile layer first (stored tiles
 * + live detailed grids, all under one GL translate+scale so the whole surface pans/zooms as one),
 * then delegates the overlays (claims, markers, grid, you-are-here) to {@link MapLayerRenderer}.
 *
 * <p>No manual clamping — the scissor set by {@link MapViewportWidget} clips every primitive.
 * Tile edges come from world-coordinate math shared between neighbours, so there are no seams.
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

		// faint grid (only when tiles are readable) — lines land exactly on tile edges
		if (tz >= 12 && haveTiles && host.paletteOn(MasterMapWindow.P_TILES)) {
			g.chcolor(MapViewportWidget.gridColor());
			int fx0 = (int) Math.floor(xf.screenToWorldX(vx));
			for (int fx = fx0; ; fx++) { int sx = xf.tileEdgeX(fx); if (sx > vx + vw) break; if (sx >= vx) g.line(new Coord(sx, vy), new Coord(sx, vy + vh), 1); }
			int fy0 = (int) Math.floor(xf.screenToWorldY(vy));
			for (int fy = fy0; ; fy++) { int sy = xf.tileEdgeY(fy); if (sy > vy + vh) break; if (sy >= vy) g.line(new Coord(vx, sy), new Coord(vx + vw, sy), 1); }
			g.chcolor();
		}

		// mapped-extent shadow (clipped by the scissor — no screen-sized alpha fill)
		int[] ext = (!browse && !tiles.isEmpty()) ? extentScreen(xf, tiles) : null;
		if (ext != null && host.paletteOn(MasterMapWindow.P_TILES)) {
			g.chcolor(new Color(0, 0, 0, 90));
			g.frect(new Coord(ext[0] + 3, ext[1] + 3), new Coord(ext[2], ext[3]));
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

		// extent frame outline (over the tiles)
		if (ext != null && host.paletteOn(MasterMapWindow.P_TILES)) {
			g.chcolor(MasterMapTheme.GOLD_DARK);
			g.rect(new Coord(ext[0] - 1, ext[1] - 1), new Coord(ext[2] + 2, ext[3] + 2));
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
}
