package haven;

import haven.geoloc.MapLayer;
import haven.geoloc.MapTileImage;
import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

import static haven.MCache.cmaps;
import static haven.MCache.tilesz;

/**
 * Master Map window — the in-game cartographer's atlas. Built on the Haven {@link Window} (ornate
 * brown/gold frame, gold title plaque, close button), styled with {@link MasterMapTheme}.
 *
 * <p>Composition pass: the left panel is a single scrollable Cartographer's Index with collapsible
 * sections + dense ledger rows (no abbreviation rail); the center fits the committed
 * {@code global_tiles} to ~72% of the viewport with a framed mapped-extent + faint grid (never a
 * tiny island in a void); the right panel is a compact parchment instruction card with no stray
 * action buttons until something is selected. Layout fills the whole client area down to the status
 * strip ({@link #applyCont} replicates the Window constructor's exact sizing). Read-only: tiles load
 * off the master-map worker into a Tex cache.
 */
public class MasterMapWindow extends Window {
	static final int PAD = 10, GAP = 8;
	static final int TOOLBAR_H = 42, STATUS_H = 26;
	static final int LEFT_W = 300, RIGHT_W = 350;
	static final int LEFT_MIN_W = 250, LEFT_MAX_W = 400, RIGHT_MIN_W = 300, RIGHT_MAX_W = 460, MAP_MIN_W = 320;
	static final int LEFT_COLLAPSED = 28, RIGHT_COLLAPSED = 28;
	static final int WIN_MIN_W = 1100, WIN_MIN_H = 650, WIN_DEF_W = 1500, WIN_DEF_H = 1010;
	static final int RESIZER_W = 5, CTRL_H = 28, ROW_H = 24, SEC_H = 26;
	static final int INSP_HEADER_H = 60;

	private static final String[] SECTIONS = {
		"Current Place", "Current Segment", "Layers", "Map Marks", "Claims", "Travel", "Sessions", "Conflicts"
	};
	private static final String[] LAYER_NAMES = {"Surface", "Cave I", "Cave II", "Cave III", "Cave IV", "Cave V", "Interior", "Non-Surface Unknown"};
	private static final int[] LAYER_IDS = {0, 1, 2, 3, 4, 5, 81, 99};
	private static final Color GRID = new Color(0xC1, 0x9A, 0x3E, 26);

	// persisted UI state
	private int savedLeftW, savedRightW;
	private boolean leftExpanded = true, rightExpanded = true;
	private final boolean[] sectionOpen = new boolean[SECTIONS.length];

	// layout (client space)
	private Coord cont;
	private int sidebarScroll = 0, lastMaxScroll = 0;
	private int bodyY, bodyH, leftX, leftW, rightX, rightW, mapX, mapW;
	private int tbX, tbY, tbW, stX, stY, stW;
	private final List<int[]> layerRowHits = new ArrayList<int[]>();    // [layerId, x, y, w, h]
	private final List<int[]> sectionHits = new ArrayList<int[]>();     // [sectionIdx, x, y, w, h]

	// map view
	private int activeLayer = MapLayer.SURFACE;
	private double viewCx, viewCy, zoom = 0.6;
	private boolean viewInit = false, tilesRequested = false;
	private volatile boolean tilesDirty = false;
	private int tileSize = 100;
	private final Map<Long, BufferedImage> tileImgs = new ConcurrentHashMap<Long, BufferedImage>();
	private final Map<Long, Tex> tileTex = new HashMap<Long, Tex>();
	// live grids straight off the minimap (same flat-colour source the in-game minimap draws),
	// keyed by the backing image identity so we upload each grid texture at most once.
	private final Map<BufferedImage, Tex> liveTex = new java.util.WeakHashMap<BufferedImage, Tex>();
	private int liveDrawn = 0;
	// map viewport clip rect (client space), set at the top of drawCanvas; every canvas
	// primitive is clamped to this so nothing bleeds across the rest of the game (GOut has no
	// GL scissor — frect/line never clip, and image() only clips to the GOut's own sz).
	private int vx, vy, vw, vh;

	// interaction
	private boolean rsm = false, panning = false;
	private Coord rzoff = Coord.z, panLast = Coord.z;
	private int dragResizer = 0, dragStartW = 0;
	private Coord dragStart = Coord.z;

	public MasterMapWindow(Coord c, Widget parent) {
		super(c, new Coord(WIN_DEF_W, WIN_DEF_H), parent, "Master Map");
		savedLeftW = prefInt("mastermap_left_width", LEFT_W);
		savedRightW = prefInt("mastermap_right_width", RIGHT_W);
		leftExpanded = prefBool("mastermap_left_expanded", true);
		rightExpanded = prefBool("mastermap_right_expanded", true);
		for (int i = 0; i < sectionOpen.length; i++)
			sectionOpen[i] = prefBool("mastermap_sec_" + i, i < 3); // first three open by default
		Coord scr = MainFrame.getInnerSize();
		int dw = (scr != null) ? Math.min(WIN_DEF_W, scr.x - 40) : WIN_DEF_W;
		int dh = (scr != null) ? Math.min(WIN_DEF_H, scr.y - 60) : WIN_DEF_H;
		applyCont(new Coord(prefInt("mastermap_window_w", dw), prefInt("mastermap_window_h", dh)));
	}

	// ---- layout ----------------------------------------------------------------------

	private static int clamp(int v, int lo, int hi) {
		return (v < lo) ? lo : (v > hi ? hi : v);
	}

	private void applyCont(Coord content) {
		cont = new Coord(Math.max(WIN_MIN_W, content.x), Math.max(WIN_MIN_H, content.y));
		this.sz = new Coord(cont).add(tlo).add(rbo).add(wbox.bisz()).add(mrgn.mul(2));
		this.wsz = sz.sub(tlo).sub(rbo);
		this.asz = new Coord(wsz.x - wbox.bl.sz().x - wbox.br.sz().x - mrgn.x,
		                     wsz.y - wbox.bt.sz().y - wbox.bb.sz().y - mrgn.y);
		placecbtn();
		relayout();
	}

	private void relayout() {
		tbX = PAD; tbY = PAD; tbW = asz.x - 2 * PAD;
		bodyY = PAD + TOOLBAR_H + GAP;
		bodyH = asz.y - 2 * PAD - 2 * GAP - TOOLBAR_H - STATUS_H;
		stX = PAD; stW = asz.x - 2 * PAD; stY = bodyY + bodyH + GAP;
		leftW = leftExpanded ? clamp(savedLeftW, LEFT_MIN_W, LEFT_MAX_W) : LEFT_COLLAPSED;
		rightW = rightExpanded ? clamp(savedRightW, RIGHT_MIN_W, RIGHT_MAX_W) : RIGHT_COLLAPSED;
		int bodyW = asz.x - 2 * PAD;
		while (bodyW - leftW - rightW - 2 * GAP < MAP_MIN_W) {
			if (rightExpanded && rightW > RIGHT_MIN_W) rightW--;
			else if (leftExpanded && leftW > LEFT_MIN_W) leftW--;
			else break;
		}
		leftX = PAD;
		rightX = PAD + bodyW - rightW;
		mapX = leftX + leftW + GAP;
		mapW = rightX - GAP - mapX;
	}

	// ---- helpers ----------------------------------------------------------------------

	private GeolocManager geoloc() {
		try {
			return (ui != null && ui.sessionCtx != null) ? ui.sessionCtx.geoloc() : null;
		} catch (Throwable t) {
			return (null);
		}
	}

	private boolean anchored() {
		GeolocManager g = geoloc();
		return g != null && g.isAnchored();
	}

	private String anchorLabel() {
		return anchored() ? "Anchored" : "Local-only";
	}

	private Color anchorColor() {
		return anchored() ? MasterMapTheme.STATUS_OK : MasterMapTheme.STATUS_LOCAL;
	}

	private void ledgerRow(GOut g, int x, int y, int w, String label, String value) {
		MasterMapTheme.text(g, label, x + 10, y + 6, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.rtext(g, (value == null || value.isEmpty()) ? "-" : value, x + w - 10, y + ROW_H / 2, MasterMapTheme.TEXT);
	}

	// ---- viewport-clamped canvas primitives -----------------------------------------
	// GOut has no scissor, so every map draw must be clamped to [vx,vy,vw,vh] by hand or it
	// paints over the whole game (the cause of the "surface layer darkens the game" bug).

	private void cfill(GOut g, int x, int y, int w, int h) {
		int x0 = Math.max(x, vx), y0 = Math.max(y, vy);
		int x1 = Math.min(x + w, vx + vw), y1 = Math.min(y + h, vy + vh);
		if (x1 > x0 && y1 > y0)
			g.frect(new Coord(x0, y0), new Coord(x1 - x0, y1 - y0));
	}

	private void chline(GOut g, int x, int y, int w) {
		if (y < vy || y > vy + vh)
			return;
		int x0 = Math.max(x, vx), x1 = Math.min(x + w, vx + vw);
		if (x1 > x0)
			g.line(new Coord(x0, y), new Coord(x1, y), 1);
	}

	private void cvline(GOut g, int x, int y, int h) {
		if (x < vx || x > vx + vw)
			return;
		int y0 = Math.max(y, vy), y1 = Math.min(y + h, vy + vh);
		if (y1 > y0)
			g.line(new Coord(x, y0), new Coord(x, y1), 1);
	}

	private void cbox(GOut g, int x, int y, int w, int h) {
		chline(g, x, y, w);
		chline(g, x, y + h, w);
		cvline(g, x, y, h);
		cvline(g, x + w, y, h);
	}

	/** Blit one grid texture scaled to {@code ts}px at client (sx,sy), clipped to the viewport. */
	private void ctile(GOut mg, Tex t, int sx, int sy, int ts) {
		if (t == null || ts <= 0)
			return;
		if (sx + ts <= vx || sy + ts <= vy || sx >= vx + vw || sy >= vy + vh)
			return;
		// mg is reclipped to the viewport (origin = vx,vy; sz = vw,vh), so crender auto-clips
		// the scaled blit to the viewport edges — no bleed, partial tiles handled by GL.
		mg.image(t, new Coord(sx - vx, sy - vy), new Coord(ts, ts));
	}

	// ---- regions ----------------------------------------------------------------------

	public void cdraw(GOut g) {
		drawToolbar(g);
		drawLeftSidebar(g);
		drawCanvas(g);
		drawInspector(g);
		drawStatusBar(g);
		drawResizeGrip(g);
	}

	private void drawToolbar(GOut g) {
		MasterMapTheme.frame(g, tbX, tbY, tbW, TOOLBAR_H, MasterMapTheme.PANEL);
		int y = tbY + (TOOLBAR_H - CTRL_H) / 2;
		int x = tbX + 8;
		MasterMapTheme.text(g, "Mode", x, y + 8, MasterMapTheme.TEXT_MUTED); x += 44;
		dropdown(g, x, y, 125, "Global"); x += 125 + 10;
		MasterMapTheme.text(g, "Layer", x, y + 8, MasterMapTheme.TEXT_MUTED); x += 44;
		dropdown(g, x, y, 145, MapLayer.name(activeLayer)); x += 145 + 10;
		MasterMapTheme.seal(g, x, y, 170, CTRL_H, anchorLabel(), anchorColor()); x += 170 + 10;
		int leftEnd = x;
		int[] rw = {76, 76, 96, 82, 34};
		String[] rl = {"Center", "Pin", "Anchor", "Export", "Set"};
		int rx = tbX + tbW - 8;
		for (int i = rl.length - 1; i >= 0; i--) {
			rx -= rw[i];
			MasterMapTheme.wood(g, rx, y, rw[i], CTRL_H, rl[i], false);
			rx -= 8;
		}
		int searchW = rx - leftEnd;
		if (searchW >= 200) {
			MasterMapTheme.well(g, leftEnd, y, searchW, CTRL_H);
			MasterMapTheme.text(g, "Search marks, claims, roads...", leftEnd + 8, y + 8, MasterMapTheme.TEXT_MUTED);
		}
	}

	private void dropdown(GOut g, int x, int y, int w, String text) {
		MasterMapTheme.well(g, x, y, w, CTRL_H);
		MasterMapTheme.text(g, text, x + 8, y + 8, MasterMapTheme.TEXT);
		MasterMapTheme.rtext(g, "v", x + w - 8, y + CTRL_H / 2, MasterMapTheme.GOLD);
	}

	private void drawLeftSidebar(GOut g) {
		MasterMapTheme.frame(g, leftX, bodyY, leftW, bodyH, MasterMapTheme.PANEL);
		layerRowHits.clear();
		sectionHits.clear();
		if (!leftExpanded) {
			// collapsed: a slim vellum spine with an expand handle
			MasterMapTheme.wood(g, leftX + 3, bodyY + 6, 22, 22, ">", false);
			return;
		}
		// header
		MasterMapTheme.text(g, "Cartographer's Index", leftX + 10, bodyY + 9, MasterMapTheme.GOLD);
		MasterMapTheme.wood(g, leftX + leftW - 26, bodyY + 6, 20, 20, "<", false);
		MasterMapTheme.divider(g, leftX + 8, bodyY + 30, leftW - 16);
		// filter
		int fy = bodyY + 36;
		MasterMapTheme.well(g, leftX + 8, fy, leftW - 16, 22);
		MasterMapTheme.text(g, "Filter marks, claims, roads...", leftX + 14, fy + 5, MasterMapTheme.TEXT_MUTED);
		// scroll body: collapsible sections (logical clip + clamp)
		int bx = leftX, by = fy + 28, bw = leftW;
		int bh = bodyY + bodyH - by - 6;
		int total = contentHeight();
		lastMaxScroll = Math.max(0, total - bh);
		sidebarScroll = clamp(sidebarScroll, 0, lastMaxScroll);
		int y = by - sidebarScroll;
		for (int s = 0; s < SECTIONS.length; s++) {
			// section header (gold text + divider, not a box)
			if (y + SEC_H > by && y < by + bh) {
				MasterMapTheme.text(g, sectionOpen[s] ? "v" : ">", bx + 10, y + 7, MasterMapTheme.GOLD);
				MasterMapTheme.text(g, SECTIONS[s], bx + 26, y + 7, MasterMapTheme.GOLD);
				MasterMapTheme.divider(g, bx + 10, y + SEC_H - 2, bw - 20);
			}
			sectionHits.add(new int[] {s, bx, Math.max(by, y), bw, SEC_H});
			y += SEC_H;
			if (sectionOpen[s]) {
				List<String[]> rows = sectionRows(s);
				boolean isLayers = SECTIONS[s].equals("Layers");
				if (rows.isEmpty() && y + ROW_H > by && y < by + bh)
					MasterMapTheme.text(g, "  No records yet.", bx + 12, y + 6, MasterMapTheme.TEXT_MUTED);
				for (int r = 0; r < rows.size(); r++) {
					if (y + ROW_H > by && y < by + bh) {
						g.chcolor((r % 2 == 0) ? MasterMapTheme.PANEL_ROW : MasterMapTheme.PANEL_ROW2);
						g.frect(new Coord(bx + 6, y), new Coord(bw - 12, ROW_H - 1));
						g.chcolor();
						String[] row = rows.get(r);
						if (isLayers) {
							int lid = LAYER_IDS[r];
							boolean shown = (lid == activeLayer);
							MasterMapTheme.text(g, shown ? "[x]" : "[ ]", bx + 12, y + 6, shown ? MasterMapTheme.GOLD : MasterMapTheme.TEXT_MUTED);
							Color nameCol = (lid == 99) ? MasterMapTheme.STATUS_LOCAL : MasterMapTheme.TEXT;
							MasterMapTheme.text(g, row[0], bx + 36, y + 6, nameCol);
							MasterMapTheme.rtext(g, row[1], bx + bw - 12, y + ROW_H / 2, MasterMapTheme.TEXT_MUTED);
							layerRowHits.add(new int[] {lid, bx + 6, y, bw - 12, ROW_H});
						} else {
							ledgerRow(g, bx + 6, y, bw - 12, row[0], row[1]);
						}
					}
					y += ROW_H;
				}
			}
			y += 4;
		}
		if (lastMaxScroll > 0) {
			int thumbH = Math.max(24, (int) ((long) bh * bh / total));
			int thumbY = by + (int) ((long) (bh - thumbH) * sidebarScroll / lastMaxScroll);
			g.chcolor(MasterMapTheme.PANEL_DARK);
			g.frect(new Coord(leftX + leftW - 5, by), new Coord(3, bh));
			g.chcolor(MasterMapTheme.GOLD_DARK);
			g.frect(new Coord(leftX + leftW - 5, thumbY), new Coord(3, thumbH));
			g.chcolor();
		}
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(leftX + leftW - RESIZER_W, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private int contentHeight() {
		int h = 0;
		for (int s = 0; s < SECTIONS.length; s++) {
			h += SEC_H;
			if (sectionOpen[s]) {
				int n = sectionRows(s).size();
				h += (n == 0 ? ROW_H : n * ROW_H);
			}
			h += 4;
		}
		return h;
	}

	private List<String[]> sectionRows(int section) {
		List<String[]> rows = new ArrayList<String[]>();
		String s = SECTIONS[section];
		GeolocManager geo = geoloc();
		if (s.equals("Current Place")) {
			Coord pf = playerFerineGrid();
			rows.add(new String[] {"Mode", "Global"});
			rows.add(new String[] {"Anchor", anchored() ? "geoloc.dat" : "Local-only"});
			rows.add(new String[] {"Layer", (geo != null) ? MapLayer.name(geo.currentLayer()) : MapLayer.name(activeLayer)});
			rows.add(new String[] {"Ferine", pf == null ? "" : (pf.x + ", " + pf.y)});
			rows.add(new String[] {"Committed tiles", String.valueOf(tileTex.size())});
			rows.add(new String[] {"Auto-POIs", ""});
			rows.add(new String[] {"Claims", ""});
			rows.add(new String[] {"Travel nodes", ""});
		} else if (s.equals("Current Segment")) {
			String chr = "";
			try { chr = (ui != null && ui.sess != null) ? ui.sess.charname : ""; } catch (Throwable t) { }
			rows.add(new String[] {"Character", chr});
			rows.add(new String[] {"Session", (geo != null && geo.currentMapSessionId() >= 0) ? String.valueOf(geo.currentMapSessionId()) : ""});
			rows.add(new String[] {"Segment", (geo != null && geo.currentSegmentIndex() > 0) ? String.valueOf(geo.currentSegmentIndex()) : ""});
			rows.add(new String[] {"Scope", anchored() ? "Global" : "Local-only"});
		} else if (s.equals("Layers")) {
			for (int i = 0; i < LAYER_NAMES.length; i++)
				rows.add(new String[] {LAYER_NAMES[i], (LAYER_IDS[i] == activeLayer) ? String.valueOf(layerTileCount()) : ""});
		}
		return rows;
	}

	private int layerTileCount() {
		return tileTex.size();
	}

	// ---- canvas -----------------------------------------------------------------------

	private void drawCanvas(GOut g) {
		MasterMapTheme.frame(g, mapX, bodyY, mapW, bodyH, MasterMapTheme.PANEL_DARK);
		vx = mapX + 4; vy = bodyY + 4; vw = mapW - 8; vh = bodyH - 8;
		requestTilesOnce();
		if (tilesDirty)
			syncTex();
		if (!viewInit)
			initView();
		boolean anch = anchored();
		double tz = tileSize * zoom;
		double cxs = vx + vw / 2.0, cys = vy + vh / 2.0;
		int ts = (int) Math.round(tz);
		GOut mg = g.reclip(new Coord(vx, vy), new Coord(vw, vh)); // image() blits clip to this sz
		boolean haveTiles = (anch && !tileTex.isEmpty()) || liveAvailable();
		// faint grid (only when tiles are large enough to read)
		if (tz >= 12 && haveTiles) {
			g.chcolor(GRID);
			int fx0 = (int) Math.floor(viewCx - (vw / 2.0) / tz);
			for (int fx = fx0; ; fx++) {
				int sx = (int) Math.round(cxs + (fx - viewCx) * tz);
				if (sx > vx + vw) break;
				cvline(g, sx, vy, vh);
			}
			int fy0 = (int) Math.floor(viewCy - (vh / 2.0) / tz);
			for (int fy = fy0; ; fy++) {
				int sy = (int) Math.round(cys + (fy - viewCy) * tz);
				if (sy > vy + vh) break;
				chline(g, vx, sy, vw);
			}
			g.chcolor();
		}
		// committed-global extent frame (anchored only): shadow behind tiles
		int[] ext = (anch && !tileTex.isEmpty()) ? extentScreen(cxs, cys, tz) : null;
		if (ext != null) {
			g.chcolor(new Color(0, 0, 0, 90));
			cfill(g, ext[0] + 3, ext[1] + 3, ext[2], ext[3]);
			g.chcolor();
		}
		int drawn = 0;
		// committed global tiles (Ferine frame) — only meaningful when anchored
		if (anch) {
			for (Map.Entry<Long, Tex> e : tileTex.entrySet()) {
				long key = e.getKey();
				int fx = (int) (key >> 32), fy = (int) key;
				int sx = (int) Math.round(cxs + (fx - viewCx) * tz);
				int sy = (int) Math.round(cys + (fy - viewCy) * tz);
				ctile(mg, e.getValue(), sx, sy, ts);
				drawn++;
			}
		}
		// live grids straight off the minimap (current surroundings; identical to the in-game minimap)
		drawn += drawLiveGrids(mg, cxs, cys, tz, ts, anch);
		if (ext != null) {
			g.chcolor(MasterMapTheme.GOLD_DARK);
			cbox(g, ext[0] - 1, ext[1] - 1, ext[2] + 2, ext[3] + 2);
			g.chcolor();
		}
		if (drawn == 0) {
			MasterMapTheme.ctext(g, "No mapped tiles for this view.", mapX + mapW / 2, bodyY + bodyH / 2 - 8, MasterMapTheme.TEXT_MUTED);
			MasterMapTheme.ctext(g, anch ? "Move through the world or switch to a mapped layer."
			                             : "Walk around to map your surroundings.", mapX + mapW / 2, bodyY + bodyH / 2 + 10, MasterMapTheme.TEXT_MUTED);
		}
		// you-are-here
		Coord pw = playerWorldGrid();
		if (pw != null) {
			int px = (int) Math.round(cxs + (pw.x + 0.5 - viewCx) * tz);
			int py = (int) Math.round(cys + (pw.y + 0.5 - viewCy) * tz);
			if (px >= vx && px <= vx + vw && py >= vy && py <= vy + vh) {
				g.chcolor(MasterMapTheme.STATUS_OK);
				cfill(g, px - 4, py - 4, 8, 8);
				g.chcolor(MasterMapTheme.TEXT_DARK);
				cbox(g, px - 4, py - 4, 8, 8);
				g.chcolor();
			}
		}
		// mini controls (top-left)
		String[] mc = {"-", "+", "Fit", "Cur"};
		int mxx = mapX + 10;
		for (String s : mc) {
			MasterMapTheme.wood(g, mxx, bodyY + 10, 28, 26, s, false);
			mxx += 28 + 4;
		}
		// single viewport-context chip (top-right) — state lives in toolbar/status
		String lname = MapLayer.name(activeLayer);
		int bw = Text.render(lname).sz().x + 20;
		MasterMapTheme.seal(g, mapX + mapW - 10 - bw, bodyY + 10, bw, 26, lname, activeLayer == 99 ? MasterMapTheme.STATUS_LOCAL : MasterMapTheme.STATUS_OK);
		// plaques
		plaque(g, mapX + 10, bodyY + bodyH - 32, 280, 22,
		       (anch ? "Ferine " : "Local ") + (pw == null ? "--, --" : (pw.x + ", " + pw.y)) + "  |  " + lname);
		plaque(g, mapX + mapW - 128, bodyY + bodyH - 32, 118, 22, "Zoom " + (int) Math.round(zoom * 100) + "%");
	}

	/** True if the player's current layer matches the viewed layer (so live grids are valid). */
	private boolean liveAvailable() {
		try {
			if (ui == null || ui.slen == null || ui.slen.mini == null)
				return (false);
			GeolocManager geo = geoloc();
			int pl = (geo != null) ? geo.currentLayer() : MapLayer.SURFACE;
			return (pl == activeLayer) && (ui.slen.mini.getPlayerGridCoord() != null);
		} catch (Throwable t) {
			return (false);
		}
	}

	/** Draw the live minimap grids around the player; returns the count drawn. */
	private int drawLiveGrids(GOut mg, double cxs, double cys, double tz, int ts, boolean anch) {
		int n = 0;
		try {
			if (!liveAvailable())
				return (0);
			MiniMap m = ui.slen.mini;
			GeolocManager geo = geoloc();
			Coord pc = m.getPlayerGridCoord();
			if (pc == null)
				return (0);
			if (liveTex.size() > 512) {
				for (Tex t : liveTex.values())
					if (t instanceof TexI) ((TexI) t).dispose();
				liveTex.clear();
			}
			int rad = Math.min(48, (int) Math.ceil(Math.max(vw, vh) / (2.0 * tz)) + 2);
			for (int dy = -rad; dy <= rad; dy++) {
				for (int dx = -rad; dx <= rad; dx++) {
					Coord cg = pc.add(dx, dy);
					BufferedImage img = m.getGridTile(cg);
					if (img == null)
						continue;
					Tex t = liveTex.get(img);
					if (t == null) { t = new TexI(img); liveTex.put(img, t); }
					Coord w = (anch && geo != null) ? geo.sessionTileToFerine(cg) : cg;
					int sx = (int) Math.round(cxs + (w.x - viewCx) * tz);
					int sy = (int) Math.round(cys + (w.y - viewCy) * tz);
					ctile(mg, t, sx, sy, ts);
					n++;
				}
			}
		} catch (Throwable t) {
		}
		liveDrawn = n;
		return (n);
	}

	private int[] extentScreen(double cxs, double cys, double tz) {
		if (tileTex.isEmpty())
			return (null);
		int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE;
		for (long key : tileTex.keySet()) {
			int fx = (int) (key >> 32), fy = (int) key;
			minx = Math.min(minx, fx); maxx = Math.max(maxx, fx);
			miny = Math.min(miny, fy); maxy = Math.max(maxy, fy);
		}
		int x = (int) Math.round(cxs + (minx - viewCx) * tz);
		int y = (int) Math.round(cys + (miny - viewCy) * tz);
		int w = (int) Math.round((maxx - minx + 1) * tz);
		int h = (int) Math.round((maxy - miny + 1) * tz);
		return (new int[] {x, y, w, h});
	}

	private void plaque(GOut g, int x, int y, int w, int h, String text) {
		MasterMapTheme.well(g, x, y, w, h);
		g.chcolor(MasterMapTheme.GOLD_DARK);
		g.rect(new Coord(x, y), new Coord(w, h));
		MasterMapTheme.text(g, text, x + 8, y + 5, MasterMapTheme.TEXT);
		g.chcolor();
	}

	private void drawInspector(GOut g) {
		MasterMapTheme.frame(g, rightX, bodyY, rightW, bodyH, MasterMapTheme.PANEL);
		if (!rightExpanded) {
			MasterMapTheme.wood(g, rightX + 3, bodyY + 6, 22, 22, "<", false);
			return;
		}
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		MasterMapTheme.text(g, "No Selection", rightX + 52, bodyY + 12, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Parchment inspector", rightX + 52, bodyY + 30, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.wood(g, rightX + rightW - 26, bodyY + 6, 20, 20, ">", false);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		// compact instruction card near the top (no dead centre, no stray action buttons)
		int cy = bodyY + INSP_HEADER_H + 10;
		MasterMapTheme.text(g, "Select something on the map:", rightX + 12, cy, MasterMapTheme.TEXT);
		String[] items = {"Tile", "Mark", "Claim", "Road sign", "Segment"};
		for (int i = 0; i < items.length; i++)
			MasterMapTheme.text(g, "  -  " + items[i], rightX + 16, cy + 20 + i * 18, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, cy + 20 + items.length * 18 + 8, rightW - 16);
		MasterMapTheme.text(g, "Tip", rightX + 12, cy + 20 + items.length * 18 + 16, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Shift-click a marker to inspect", rightX + 16, cy + 20 + items.length * 18 + 34, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "the tile underneath.", rightX + 16, cy + 20 + items.length * 18 + 50, MasterMapTheme.TEXT_MUTED);
		// resizer handle (no action bar while nothing is selected)
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(rightX, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private void drawStatusBar(GOut g) {
		MasterMapTheme.frame(g, stX, stY, stW, STATUS_H, MasterMapTheme.PANEL);
		int leftZ = (int) (stW * 0.45);
		MasterMapTheme.text(g, "Hover a target...", stX + 8, stY + 6, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "DB idle", stX + leftZ + 8, stY + 6, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.rtext(g, anchorLabel() + "  |  " + MapLayer.name(activeLayer), stX + stW - 8, stY + STATUS_H / 2, anchorColor());
	}

	private void drawResizeGrip(GOut g) {
		g.chcolor(MasterMapTheme.GOLD_DARK);
		int x = asz.x - 4, y = asz.y - 4;
		for (int i = 0; i < 3; i++)
			g.line(new Coord(x - i * 4, y), new Coord(x, y - i * 4), 1);
		g.chcolor();
	}

	// ---- map tiles --------------------------------------------------------------------

	private void requestTilesOnce() {
		if (tilesRequested)
			return;
		tilesRequested = true;
		refreshTiles();
	}

	private void refreshTiles() {
		final int layer = activeLayer;
		try {
			if (!MasterMap.instance().available())
				return;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					int R = 1 << 20;
					List<MapTileImage> tiles = store.loadGlobalTilesInRange(layer, -R, -R, R, R);
					tileImgs.clear();
					for (MapTileImage t : tiles) {
						try {
							BufferedImage img = ImageIO.read(new ByteArrayInputStream(t.png));
							if (img != null)
								tileImgs.put(((long) t.ferineX << 32) | (t.ferineY & 0xFFFFFFFFL), img);
						} catch (Throwable ignore) {
						}
					}
					tilesDirty = true;
				}
			});
		} catch (Throwable t) {
		}
	}

	private void syncTex() {
		tilesDirty = false;
		for (Tex t : tileTex.values())
			if (t instanceof TexI)
				((TexI) t).dispose();
		tileTex.clear();
		boolean sizeSet = false;
		for (Map.Entry<Long, BufferedImage> e : tileImgs.entrySet()) {
			BufferedImage img = e.getValue();
			tileTex.put(e.getKey(), new TexI(img));
			if (!sizeSet) {
				tileSize = Math.max(16, img.getWidth());
				sizeSet = true;
			}
		}
		// keep the user's current view; tile refreshes must not yank the camera
	}

	/** First-open default view: centre on the player (works anchored or not); else fit committed tiles. */
	private void initView() {
		Coord pw = playerWorldGrid();
		if (pw != null) {
			viewCx = pw.x + 0.5; viewCy = pw.y + 0.5;
			if (zoom <= 0) zoom = 0.6;
			viewInit = true;
			return;
		}
		if (!tileTex.isEmpty()) {
			fitTiles();
			viewInit = true;
		}
		// otherwise leave the default and retry next frame once a player/tiles appear
	}

	/** The player's grid in the active view frame: Ferine when anchored, raw session grid otherwise. */
	private Coord playerWorldGrid() {
		try {
			Coord pc = (ui != null && ui.slen != null && ui.slen.mini != null) ? ui.slen.mini.getPlayerGridCoord() : null;
			if (pc == null) {
				if (ui == null || ui.mainview == null || ui.sess == null)
					return (null);
				Gob pl = ui.sess.glob.oc.getgob(ui.mainview.playergob);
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

	/** The player's Ferine grid, or null when unanchored (for the read-only ledger display). */
	private Coord playerFerineGrid() {
		GeolocManager geo = geoloc();
		if (geo == null || !geo.isAnchored())
			return (null);
		return (playerWorldGrid());
	}

	private void centerOnPlayer() {
		Coord pw = playerWorldGrid();
		if (pw != null) { viewCx = pw.x + 0.5; viewCy = pw.y + 0.5; }
	}

	/** Fit committed tiles to ~72% of the viewport; with none, centre on the player at a readable zoom. */
	private void fitTiles() {
		if (tileTex.isEmpty()) {
			centerOnPlayer();
			zoom = clampZoom(0.6);
			return;
		}
		int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE;
		for (long key : tileTex.keySet()) {
			int fx = (int) (key >> 32), fy = (int) key;
			minx = Math.min(minx, fx); maxx = Math.max(maxx, fx);
			miny = Math.min(miny, fy); maxy = Math.max(maxy, fy);
		}
		viewCx = (minx + maxx + 1) / 2.0;
		viewCy = (miny + maxy + 1) / 2.0;
		double spanX = (maxx - minx + 1) * tileSize, spanY = (maxy - miny + 1) * tileSize;
		double zx = (mapW * 0.72) / spanX, zy = (bodyH * 0.72) / spanY;
		zoom = clampZoom(Math.min(zx, zy));
	}

	private static double clampZoom(double z) {
		return Math.max(0.02, Math.min(8.0, z));
	}

	// ---- interaction -----------------------------------------------------------------

	public boolean mousedown(Coord mc, int button) {
		if (!folded && button == 1 && mc.x >= sz.x - 14 && mc.y >= sz.y - 14) {
			parent.setfocus(this); raise(); rsm = true; rzoff = mc; ui.grabmouse(this); return (true);
		}
		Coord c = xlate(mc, false);
		if (button == 1) {
			if (!leftExpanded && hit(c, leftX, bodyY, LEFT_COLLAPSED, bodyH)) { toggleLeft(); return (true); }
			if (leftExpanded && hit(c, leftX + leftW - 26, bodyY + 6, 20, 20)) { toggleLeft(); return (true); }
			if (rightExpanded && hit(c, rightX + rightW - 26, bodyY + 6, 20, 20)) { toggleRight(); return (true); }
			if (!rightExpanded && hit(c, rightX, bodyY, RIGHT_COLLAPSED, bodyH)) { toggleRight(); return (true); }
			if (leftExpanded && hit(c, leftX + leftW - RESIZER_W, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 1; dragStartW = savedLeftW; dragStart = c; ui.grabmouse(this); return (true);
			}
			if (rightExpanded && hit(c, rightX, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 2; dragStartW = savedRightW; dragStart = c; ui.grabmouse(this); return (true);
			}
			String[] mc2 = {"-", "+", "Fit", "Cur"};
			int mxx = mapX + 10;
			for (String s : mc2) {
				if (hit(c, mxx, bodyY + 10, 28, 26)) { mapButton(s); return (true); }
				mxx += 28 + 4;
			}
			for (int[] h : layerRowHits)
				if (hit(c, h[1], h[2], h[3], h[4])) { setActiveLayer(h[0]); return (true); }
			for (int[] h : sectionHits)
				if (hit(c, h[1], h[2], h[3], h[4])) { sectionOpen[h[0]] = !sectionOpen[h[0]]; putBool("mastermap_sec_" + h[0], sectionOpen[h[0]]); return (true); }
			if (hit(c, mapX, bodyY, mapW, bodyH)) { panning = true; panLast = mc; ui.grabmouse(this); return (true); }
		}
		return (super.mousedown(mc, button));
	}

	private void mapButton(String s) {
		if (s.equals("-")) zoom = clampZoom(zoom / 1.25);
		else if (s.equals("+")) zoom = clampZoom(zoom * 1.25);
		else if (s.equals("Fit")) fitTiles();
		else if (s.equals("Cur")) centerOnPlayer();
	}

	private void setActiveLayer(int layer) {
		if (layer == activeLayer)
			return;
		activeLayer = layer;
		viewInit = false;
		tileImgs.clear();
		tilesRequested = true;
		refreshTiles();
	}

	private static boolean hit(Coord c, int x, int y, int w, int h) {
		return c.x >= x && c.x < x + w && c.y >= y && c.y < y + h;
	}

	public void mousemove(Coord mc) {
		if (rsm) { applyCont(cont.add(mc.sub(rzoff))); rzoff = mc; return; }
		if (dragResizer != 0) {
			Coord c = xlate(mc, false);
			int delta = c.x - dragStart.x;
			if (dragResizer == 1) savedLeftW = clamp(dragStartW + delta, LEFT_MIN_W, LEFT_MAX_W);
			else savedRightW = clamp(dragStartW - delta, RIGHT_MIN_W, RIGHT_MAX_W);
			relayout();
			return;
		}
		if (panning) {
			double tz = tileSize * zoom;
			if (tz > 0) { viewCx -= (mc.x - panLast.x) / tz; viewCy -= (mc.y - panLast.y) / tz; }
			panLast = mc;
			return;
		}
		super.mousemove(mc);
	}

	public boolean mouseup(Coord mc, int button) {
		if (rsm) { rsm = false; ui.grabmouse(null); savePrefs(); return (true); }
		if (dragResizer != 0) { dragResizer = 0; ui.grabmouse(null); savePrefs(); return (true); }
		if (panning) { panning = false; ui.grabmouse(null); return (true); }
		return (super.mouseup(mc, button));
	}

	public boolean mousewheel(Coord mc, int amount) {
		Coord c = xlate(mc, false);
		if (hit(c, mapX, bodyY, mapW, bodyH)) {
			zoom = clampZoom(zoom * (amount < 0 ? 1.15 : 1 / 1.15));
			return (true);
		}
		if (leftExpanded && hit(c, leftX, bodyY, leftW, bodyH)) {
			sidebarScroll = clamp(sidebarScroll + amount * ROW_H, 0, lastMaxScroll);
			return (true);
		}
		return (super.mousewheel(mc, amount));
	}

	private void toggleLeft() { leftExpanded = !leftExpanded; relayout(); savePrefs(); }
	private void toggleRight() { rightExpanded = !rightExpanded; relayout(); savePrefs(); }

	private void savePrefs() {
		putInt("mastermap_left_width", savedLeftW);
		putInt("mastermap_right_width", savedRightW);
		putBool("mastermap_left_expanded", leftExpanded);
		putBool("mastermap_right_expanded", rightExpanded);
		putInt("mastermap_window_w", cont.x);
		putInt("mastermap_window_h", cont.y);
	}

	private static int prefInt(String k, int def) {
		try { return Integer.parseInt(Utils.getpref(k, String.valueOf(def))); } catch (Exception e) { return def; }
	}
	private static boolean prefBool(String k, boolean def) {
		return Boolean.parseBoolean(Utils.getpref(k, String.valueOf(def)));
	}
	private static void putInt(String k, int v) { Utils.setpref(k, String.valueOf(v)); }
	private static void putBool(String k, boolean v) { Utils.setpref(k, String.valueOf(v)); }
}
