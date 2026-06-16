package haven;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import static haven.MCache.cmaps;
import static haven.MCache.tilesz;

/**
 * Overlay layers for the Master Map viewport, clipped to the inner rect the MiniMap way (no glScissor):
 * claim extents (one merged rectangle per claim id, selectable), Auto-POI / claim-object / travel
 * markers (from live gobs, framed gob icons), and the you-are-here marker. The grid lines live in
 * {@link MapSceneRenderer} (they belong to the tile pass). All coordinates are widget-local; marker
 * icons are blitted through {@code aimage} (crender-clipped to the viewport GOut), and every raw vector
 * primitive (claim fill/outline, marker frame, you-are-here box) is routed through
 * {@link MapSceneRenderer#clampFrect}/{@link MapSceneRenderer#clampRect} so nothing bleeds out.
 */
public final class MapLayerRenderer {
	public static final int POI_ICON = 28;
	private static final Map<String, Tex> POI_ICONS = new HashMap<String, Tex>();
	private static final Map<String, Tex> GOB_ICONS = new HashMap<String, Tex>();

	/** A live-gob marker placed in the view frame; stored so input can hit-test and the inspector read it. */
	public static final class GobMarker {
		public final long gobId;
		public final haven.geoloc.AutoPoiCatalog.Entry e;
		public final String resname;
		public final int wgx, wgy, sx, sy;
		public final double fwx, fwy;
		GobMarker(long gobId, haven.geoloc.AutoPoiCatalog.Entry e, String resname, double fwx, double fwy, int sx, int sy) {
			this.gobId = gobId; this.e = e; this.resname = resname; this.fwx = fwx; this.fwy = fwy;
			this.wgx = (int) Math.floor(fwx); this.wgy = (int) Math.floor(fwy); this.sx = sx; this.sy = sy;
		}
	}

	public void draw(GOut g, GOut mg, MapViewportWidget vp) {
		drawClaimExtents(g, vp);
		drawPoiOverlay(g, mg, vp);
		drawPlayer(g, vp);
	}

	// ---- claim extents ----------------------------------------------------------------

	private void drawClaimExtents(GOut g, MapViewportWidget vp) {
		java.util.List<int[]> claimHits = vp.claimHits();
		claimHits.clear();
		MapViewportWidget.Host host = vp.host();
		if (host.browsing() || !host.paletteOn(MasterMapWindow.P_CLAIMS))
			return;
		try {
			Glob glob = host.glob();
			if (glob == null || glob.map == null)
				return;
			MCache mc = glob.map;
			GeolocManager geo = vp.geoloc();
			boolean anch = (geo != null) && geo.isAnchored();
			MapTransform xf = vp.xf();
			int[] mnx = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
			int[] mny = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
			int[] mxx = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
			int[] mxy = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
			boolean[] has = new boolean[4];
			synchronized (mc.grids) {
				for (Map.Entry<Coord, MCache.Grid> en : mc.grids.entrySet()) {
					Coord base = en.getKey().mul(cmaps);
					MCache.Overlay[] ols;
					try { ols = en.getValue().ols.toArray(new MCache.Overlay[0]); } catch (Throwable t) { continue; }
					for (MCache.Overlay ol : ols) {
						int id = olid(ol.mask);
						if (id < 0 || id > 3)
							continue;
						has[id] = true;
						mnx[id] = Math.min(mnx[id], base.x + ol.c1.x);
						mny[id] = Math.min(mny[id], base.y + ol.c1.y);
						mxx[id] = Math.max(mxx[id], base.x + ol.c2.x);
						mxy[id] = Math.max(mxy[id], base.y + ol.c2.y);
					}
				}
			}
			for (int id = 0; id < 4; id++) {
				if (!has[id])
					continue;
				double[] tl = worldFromGlobalTile(mnx[id], mny[id], anch, geo);
				double[] br = worldFromGlobalTile(mxx[id] + 1, mxy[id] + 1, anch, geo);
				int sx0 = xf.worldToScreenX(tl[0]), sy0 = xf.worldToScreenY(tl[1]);
				int sx1 = xf.worldToScreenX(br[0]), sy1 = xf.worldToScreenY(br[1]);
				if (sx1 <= sx0 || sy1 <= sy0)
					continue;
				Color c = (id >= 2) ? new Color(0xC2, 0x4B, 0x3F) : new Color(0xC1, 0x9A, 0x3E);
				boolean sel = (vp.selClaimId() == id);
				g.chcolor(new Color(c.getRed(), c.getGreen(), c.getBlue(), sel ? 120 : 90));
				MapSceneRenderer.clampFrect(g, vp, sx0, sy0, sx1 - sx0, sy1 - sy0);
				g.chcolor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 235));
				MapSceneRenderer.clampRect(g, vp, sx0, sy0, sx1 - sx0, sy1 - sy0);
				if (sel) MapSceneRenderer.clampRect(g, vp, sx0 - 1, sy0 - 1, sx1 - sx0 + 2, sy1 - sy0 + 2);
				g.chcolor();
				claimHits.add(new int[] {id, sx0, sy0, sx1 - sx0, sy1 - sy0, mxx[id] - mnx[id] + 1, mxy[id] - mny[id] + 1});
			}
		} catch (Throwable t) {
		}
	}

	private static int olid(int mask) {
		for (int i = 0; i < 31; i++)
			if ((mask & (1 << i)) != 0)
				return (i);
		return (-1);
	}

	private static double[] worldFromGlobalTile(int gtx, int gty, boolean anch, GeolocManager geo) {
		int grx = Math.floorDiv(gtx, cmaps.x), gry = Math.floorDiv(gty, cmaps.y);
		int frx = gtx - grx * cmaps.x, fry = gty - gry * cmaps.y;
		Coord fg = (anch && geo != null) ? geo.sessionTileToFerine(new Coord(grx, gry)) : new Coord(grx, gry);
		return (new double[] {fg.x + frx / (double) cmaps.x, fg.y + fry / (double) cmaps.y});
	}

	// ---- Auto-POI / claim / travel markers (from live gobs) --------------------------

	private boolean classVisible(MapViewportWidget.Host host, String subsystem) {
		if (haven.geoloc.AutoPoiCatalog.CLAIM_OBJECT.equals(subsystem)) return (host.paletteOn(MasterMapWindow.P_CLAIMS));
		if (haven.geoloc.AutoPoiCatalog.TRAVEL_NODE.equals(subsystem)) return (host.paletteOn(MasterMapWindow.P_TRAVEL));
		return (host.paletteOn(MasterMapWindow.P_AUTOPOI));
	}

	private void drawPoiOverlay(GOut g, GOut mg, MapViewportWidget vp) {
		java.util.List<GobMarker> gobMarkers = vp.gobMarkers();
		gobMarkers.clear();
		MapViewportWidget.Host host = vp.host();
		if (host.browsing() || !(host.paletteOn(MasterMapWindow.P_AUTOPOI) || host.paletteOn(MasterMapWindow.P_CLAIMS) || host.paletteOn(MasterMapWindow.P_TRAVEL)))
			return;
		try {
			Glob glob = host.glob();
			if (glob == null)
				return;
			GeolocManager geo = vp.geoloc();
			boolean anch = (geo != null) && geo.isAnchored();
			MapTransform xf = vp.xf();
			int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
			double per = tilesz.x * (double) cmaps.x; // map-units per grid
			synchronized (glob.oc) {
				for (Gob gob : glob.oc) {
					Coord rc;
					try { rc = gob.getc(); } catch (Throwable t) { continue; }
					if (rc == null || rc.equals(Coord.z))
						continue;
					String resname;
					try { resname = gob.resname(); } catch (Throwable t) { continue; }
					if (resname == null || resname.isEmpty())
						continue;
					haven.geoloc.AutoPoiCatalog.Entry e = haven.geoloc.AutoPoiCatalog.matchAutoDetect(resname, gob.resnames());
					if (e == null || !classVisible(host, e.subsystem))
						continue;
					double gx = rc.x / per, gy = rc.y / per;
					double wx, wy;
					if (anch) {
						Coord cg = new Coord((int) Math.floor(gx), (int) Math.floor(gy));
						Coord fg = geo.sessionTileToFerine(cg);
						wx = fg.x + (gx - cg.x); wy = fg.y + (gy - cg.y);
					} else {
						wx = gx; wy = gy;
					}
					int sx = xf.worldToScreenX(wx), sy = xf.worldToScreenY(wy);
					if (sx < vx - POI_ICON || sy < vy - POI_ICON || sx > vx + vw + POI_ICON || sy > vy + vh + POI_ICON)
						continue;
					boolean sel = (vp.selType() == MapViewportWidget.SEL_GOB && vp.selGobId() == gob.id);
					boolean hov = (gob.id == vp.hoveredGobId());
					if (sel || hov) {
						g.chcolor(sel ? MasterMapTheme.STATUS_OK : MasterMapTheme.GOLD_TEXT);
						MapSceneRenderer.clampRect(g, vp, sx - POI_ICON / 2 - 2, sy - POI_ICON / 2 - 2, POI_ICON + 4, POI_ICON + 4);
						g.chcolor();
					}
					mg.aimage(gobIconTex(gob, resname, e.catalogId, e.subsystem), new Coord(sx - vx, sy - vy), new Coord(POI_ICON, POI_ICON), 0.5, 0.5);
					gobMarkers.add(new GobMarker(gob.id, e, resname, wx, wy, sx, sy));
				}
			}
		} catch (Throwable t) {
		}
	}

	private void drawPlayer(GOut g, MapViewportWidget vp) {
		if (vp.host().browsing())
			return;
		Coord pw = vp.playerWorldGrid();
		if (pw == null)
			return;
		MapTransform xf = vp.xf();
		int px = xf.worldToScreenX(pw.x + 0.5), py = xf.worldToScreenY(pw.y + 0.5);
		int vx = vp.vx(), vy = vp.vy(), vw = vp.vw(), vh = vp.vh();
		if (px < vx || px > vx + vw || py < vy || py > vy + vh)
			return;
		g.chcolor(MasterMapTheme.STATUS_OK);
		MapSceneRenderer.clampFrect(g, vp, px - 4, py - 4, 8, 8);
		g.chcolor(MasterMapTheme.TEXT_DARK);
		MapSceneRenderer.clampRect(g, vp, px - 4, py - 4, 8, 8);
		g.chcolor();
	}

	// ---- marker icons -----------------------------------------------------------------

	/** The same framed gob icon used on the map, by resname (so the inspector can reuse it). */
	public static Tex gobIconByResname(String resname) {
		if (resname == null)
			return (null);
		synchronized (GOB_ICONS) {
			return (GOB_ICONS.get(resname));
		}
	}

	public static Tex iconTexForCatalog(String catalogId, String subsystem) {
		String key = (catalogId != null && !catalogId.isEmpty()) ? catalogId : "pin";
		synchronized (POI_ICONS) {
			Tex t = POI_ICONS.get(key);
			if (t == null) { t = loadPoiIcon(key, subsystem); POI_ICONS.put(key, t); }
			return (t);
		}
	}

	private static Tex gobIconTex(Gob gob, String resname, String catalogId, String subsystem) {
		synchronized (GOB_ICONS) {
			Tex t = GOB_ICONS.get(resname);
			if (t == null) { t = buildGobIcon(gob, catalogId, subsystem); GOB_ICONS.put(resname, t); }
			return (t);
		}
	}

	private static Tex loadPoiIcon(String key, String subsystem) {
		try {
			java.io.InputStream in = MapLayerRenderer.class.getResourceAsStream("/res/gfx/hud/mmap/poi/" + key + ".png");
			if (in != null) {
				try {
					BufferedImage img = ImageIO.read(in);
					if (img != null)
						return (new TexI(img));
				} finally {
					in.close();
				}
			}
		} catch (Throwable ignore) {
		}
		return (new TexI(makeFallbackMarker(subsystem)));
	}

	private static BufferedImage makeFallbackMarker(String subsystem) {
		Color fill, ring;
		if (haven.geoloc.AutoPoiCatalog.TRAVEL_NODE.equals(subsystem)) { fill = new Color(0x5A, 0x9B, 0xD6); ring = new Color(0x1B, 0x30, 0x49); }
		else if (haven.geoloc.AutoPoiCatalog.CLAIM_OBJECT.equals(subsystem)) { fill = new Color(0xC2, 0x4B, 0x3F); ring = new Color(0x3A, 0x10, 0x0C); }
		else { fill = MasterMapTheme.GOLD; ring = MasterMapTheme.BROWN; }
		BufferedImage img = new BufferedImage(POI_ICON, POI_ICON, BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D gg = img.createGraphics();
		gg.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		gg.setColor(ring); gg.fillOval(0, 0, POI_ICON - 1, POI_ICON - 1);
		gg.setColor(fill); gg.fillOval(2, 2, POI_ICON - 5, POI_ICON - 5);
		gg.setColor(new Color(0x20, 0x18, 0x10, 150)); gg.fillOval(7, 7, POI_ICON - 14, POI_ICON - 14);
		gg.dispose();
		return (img);
	}

	private static void paintFrame(java.awt.Graphics2D gg, String subsystem) {
		Color fill, ring;
		if (haven.geoloc.AutoPoiCatalog.TRAVEL_NODE.equals(subsystem)) { fill = new Color(0x5A, 0x9B, 0xD6); ring = new Color(0x1B, 0x30, 0x49); }
		else if (haven.geoloc.AutoPoiCatalog.CLAIM_OBJECT.equals(subsystem)) { fill = new Color(0xC2, 0x4B, 0x3F); ring = new Color(0x3A, 0x10, 0x0C); }
		else { fill = MasterMapTheme.GOLD; ring = MasterMapTheme.BROWN; }
		gg.setColor(ring); gg.fillOval(0, 0, POI_ICON - 1, POI_ICON - 1);
		gg.setColor(fill); gg.fillOval(2, 2, POI_ICON - 5, POI_ICON - 5);
		gg.setColor(new Color(0x1A, 0x14, 0x0C, 170)); gg.fillOval(3, 3, POI_ICON - 7, POI_ICON - 7);
	}

	private static Tex buildGobIcon(Gob gob, String catalogId, String subsystem) {
		try {
			Resource res = gob.getres();
			Resource.Image li = (res != null) ? res.layer(Resource.imgc) : null;
			BufferedImage src = (li != null) ? li.img : null;
			if (src == null)
				return (iconTexForCatalog(catalogId, subsystem));
			BufferedImage out = new BufferedImage(POI_ICON, POI_ICON, BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D gg = out.createGraphics();
			gg.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			gg.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			paintFrame(gg, subsystem);
			Coord isz = Utils.imgsz(src);
			double s = (POI_ICON - 8.0) / Math.max(1, Math.max(isz.x, isz.y));
			int iw = Math.max(1, (int) Math.round(isz.x * s)), ih = Math.max(1, (int) Math.round(isz.y * s));
			gg.drawImage(src, (POI_ICON - iw) / 2, (POI_ICON - ih) / 2, iw, ih, null);
			gg.dispose();
			return (new TexI(out));
		} catch (Throwable t) {
			return (iconTexForCatalog(catalogId, subsystem));
		}
	}
}
