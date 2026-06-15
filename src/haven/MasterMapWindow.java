package haven;

import haven.geoloc.MapLayer;
import haven.geoloc.MapTileImage;
import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;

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
 * Master Map window — the in-game cartographer's atlas (UI theme handoff). Built on the Haven
 * {@link Window} so the ornate brown/gold frame, gold title plaque and close button come for free;
 * the five regions (toolbar / index rail / framed atlas viewport / parchment inspector / status
 * strip) are styled with {@link MasterMapTheme} on top of the green vellum body.
 *
 * <p>Layout is one {@link #relayout()} pass that fills the whole client area down to the status
 * strip — no dead vellum band (the previous gap came from {@code recalcsz} mis-measuring the client
 * area; {@link #applyCont} now replicates the {@code Window} constructor's exact sizing). The left
 * index is a navigation rail + single active section. The center renders the committed
 * {@code global_tiles} for the active layer with pan/zoom and a "you-are-here" marker; tiles load
 * off the master-map worker into a texture cache (never blocking a frame), read-only.
 */
public class MasterMapWindow extends Window {
	static final int PAD = 10, GAP = 8;
	static final int TOOLBAR_H = 42, STATUS_H = 26;
	static final int LEFT_W = 285, RIGHT_W = 350, RAIL_W = 34;
	static final int LEFT_MIN_W = 230, LEFT_MAX_W = 380, RIGHT_MIN_W = 300, RIGHT_MAX_W = 460, MAP_MIN_W = 320;
	static final int WIN_MIN_W = 1100, WIN_MIN_H = 650, WIN_DEF_W = 1500, WIN_DEF_H = 1010;
	static final int RESIZER_W = 5, CTRL_H = 28, ROW_H = 24, RAIL_SLOT_H = 38;
	static final int INSP_HEADER_H = 64, INSP_TABS_H = 26, INSP_ACTION_H = 42;

	private static final String[] SECTIONS = {
		"Current Place", "Layers", "Map Marks", "Claims", "Travel", "Sessions", "Conflicts"
	};
	private static final String[] ICONS = {"Now", "Lyr", "Mrk", "Clm", "Trv", "Ses", "Cfl"};

	// persisted UI state
	private int savedLeftW, savedRightW;
	private boolean leftExpanded = true, rightExpanded = true;
	private int activeSection = 0;

	// layout (client space)
	private Coord cont;
	private int sidebarScroll = 0, lastMaxScroll = 0;
	private int bodyY, bodyH, leftX, leftW, rightX, rightW, mapX, mapW;
	private int tbX, tbY, tbW, stX, stY, stW;

	// map view
	private int activeLayer = MapLayer.SURFACE;
	private double viewCx, viewCy, zoom = 1.0;
	private boolean viewInit = false, tilesRequested = false;
	private volatile boolean tilesDirty = false;
	private int tileSize = 100;
	private final Map<Long, BufferedImage> tileImgs = new ConcurrentHashMap<Long, BufferedImage>();
	private final Map<Long, Tex> tileTex = new HashMap<Long, Tex>();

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
		activeSection = clamp(prefInt("mastermap_section", 1), 0, SECTIONS.length - 1);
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
		// Replicate the Window constructor's sizing exactly so asz == the true client area.
		// (recalcsz uses a different formula and under-measures, leaving a green vellum band.)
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

		leftW = leftExpanded ? clamp(savedLeftW, LEFT_MIN_W, LEFT_MAX_W) : RAIL_W;
		rightW = rightExpanded ? clamp(savedRightW, RIGHT_MIN_W, RIGHT_MAX_W) : RAIL_W;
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

	// ---- regions (cdraw origin = client top-left) -------------------------------------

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
		MasterMapTheme.well(g, x, y, 125, CTRL_H);
		MasterMapTheme.text(g, "Global", x + 8, y + 8, MasterMapTheme.TEXT);
		MasterMapTheme.rtext(g, "v", x + 125 - 8, y + CTRL_H / 2, MasterMapTheme.GOLD); x += 125 + 10;
		MasterMapTheme.text(g, "Layer", x, y + 8, MasterMapTheme.TEXT_MUTED); x += 44;
		MasterMapTheme.well(g, x, y, 145, CTRL_H);
		MasterMapTheme.text(g, MapLayer.name(activeLayer), x + 8, y + 8, MasterMapTheme.TEXT);
		MasterMapTheme.rtext(g, "v", x + 145 - 8, y + CTRL_H / 2, MasterMapTheme.GOLD); x += 145 + 10;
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

	private String anchorLabel() {
		try {
			if (ui != null && ui.sessionCtx != null && ui.sessionCtx.geoloc().isAnchored())
				return "Anchored";
		} catch (Throwable t) {
		}
		return "Local-only";
	}

	private java.awt.Color anchorColor() {
		return anchorLabel().equals("Anchored") ? MasterMapTheme.STATUS_OK : MasterMapTheme.STATUS_LOCAL;
	}

	private void drawLeftSidebar(GOut g) {
		MasterMapTheme.frame(g, leftX, bodyY, leftW, bodyH, MasterMapTheme.PANEL);
		// nav rail (always visible)
		g.chcolor(MasterMapTheme.PANEL_DARK);
		g.frect(new Coord(leftX, bodyY), new Coord(RAIL_W, bodyH));
		g.chcolor();
		for (int i = 0; i < SECTIONS.length; i++) {
			int sy = bodyY + 4 + i * RAIL_SLOT_H;
			boolean active = (i == activeSection) && leftExpanded;
			if (active) {
				g.chcolor(MasterMapTheme.WOOD);
				g.frect(new Coord(leftX, sy), new Coord(RAIL_W, RAIL_SLOT_H - 2));
				g.chcolor(MasterMapTheme.GOLD);
				g.frect(new Coord(leftX, sy), new Coord(3, RAIL_SLOT_H - 2));
				g.chcolor();
			}
			MasterMapTheme.ctext(g, ICONS[i], leftX + RAIL_W / 2 + 1, sy + (RAIL_SLOT_H - 2) / 2, active ? MasterMapTheme.TEXT : MasterMapTheme.TEXT_MUTED);
		}
		if (!leftExpanded)
			return;
		int cx = leftX + RAIL_W, cw = leftW - RAIL_W;
		// header
		MasterMapTheme.text(g, "Cartographer's Index", cx + 10, bodyY + 9, MasterMapTheme.GOLD);
		MasterMapTheme.wood(g, cx + cw - 26, bodyY + 6, 20, 20, "<", false);
		MasterMapTheme.divider(g, cx + 8, bodyY + 30, cw - 16);
		// section title + filter
		MasterMapTheme.ctext(g, "- " + SECTIONS[activeSection] + " -", cx + cw / 2, bodyY + 44, MasterMapTheme.GOLD);
		int fy = bodyY + 56;
		MasterMapTheme.well(g, cx + 8, fy, cw - 16, 22);
		MasterMapTheme.text(g, "Filter marks, claims, roads...", cx + 14, fy + 5, MasterMapTheme.TEXT_MUTED);
		// rows (logical clip + scroll clamp)
		int bx = cx + 8, by = fy + 28, bw = cw - 16;
		int bh = bodyY + bodyH - by - 8;
		List<String[]> rows = sectionRows(activeSection);
		int total = rows.size() * ROW_H;
		lastMaxScroll = Math.max(0, total - bh);
		sidebarScroll = clamp(sidebarScroll, 0, lastMaxScroll);
		if (rows.isEmpty()) {
			MasterMapTheme.ctext(g, "No marks recorded yet.", bx + bw / 2, by + 24, MasterMapTheme.TEXT_MUTED);
			MasterMapTheme.ctext(g, "Explore to fill this ledger.", bx + bw / 2, by + 42, MasterMapTheme.TEXT_MUTED);
		}
		for (int r = 0; r < rows.size(); r++) {
			int ry = by + r * ROW_H - sidebarScroll;
			if (ry + ROW_H <= by || ry >= by + bh)
				continue;
			g.chcolor((r % 2 == 0) ? MasterMapTheme.PANEL_ROW : MasterMapTheme.PANEL_ROW2);
			g.frect(new Coord(bx, ry), new Coord(bw, ROW_H - 1));
			g.chcolor();
			String[] row = rows.get(r);
			MasterMapTheme.text(g, row[0], bx + 10, ry + 6, MasterMapTheme.TEXT);
			MasterMapTheme.rtext(g, row[1], bx + bw - 8, ry + ROW_H / 2, MasterMapTheme.TEXT_MUTED);
		}
		if (lastMaxScroll > 0) {
			int thumbH = Math.max(24, (int) ((long) bh * bh / total));
			int thumbY = by + (int) ((long) (bh - thumbH) * sidebarScroll / lastMaxScroll);
			g.chcolor(MasterMapTheme.PANEL_DARK);
			g.frect(new Coord(cx + cw - 5, by), new Coord(3, bh));
			g.chcolor(MasterMapTheme.GOLD_DARK);
			g.frect(new Coord(cx + cw - 5, thumbY), new Coord(3, thumbH));
			g.chcolor();
		}
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(leftX + leftW - RESIZER_W, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private List<String[]> sectionRows(int section) {
		List<String[]> rows = new ArrayList<String[]>();
		String s = SECTIONS[section];
		if (s.equals("Layers")) {
			String[] names = {"Surface", "Cave I", "Cave II", "Cave III", "Cave IV", "Cave V", "Interior", "Non-Surface Unknown"};
			int[] ids = {0, 1, 2, 3, 4, 5, 81, 99};
			for (int i = 0; i < names.length; i++)
				rows.add(new String[] {names[i], (ids[i] == activeLayer) ? "shown" : ""});
		} else if (s.equals("Current Place")) {
			rows.add(new String[] {"Mode", "Global"});
			rows.add(new String[] {"Anchor", anchorLabel()});
			rows.add(new String[] {"Layer", MapLayer.name(activeLayer)});
			rows.add(new String[] {"Committed tiles", String.valueOf(tileTex.size())});
		}
		return rows;
	}

	private void drawCanvas(GOut g) {
		MasterMapTheme.frame(g, mapX, bodyY, mapW, bodyH, MasterMapTheme.PANEL_DARK);
		int wx = mapX + 4, wy = bodyY + 4, ww = mapW - 8, wh = bodyH - 8; // inner map well
		requestTilesOnce();
		if (tilesDirty)
			syncTex();
		if (!viewInit)
			initView();
		Coord pf = playerFerineGrid();
		double tz = tileSize * zoom;
		double cxs = wx + ww / 2.0, cys = wy + wh / 2.0;
		int drawn = 0;
		for (Map.Entry<Long, Tex> e : tileTex.entrySet()) {
			long key = e.getKey();
			int fx = (int) (key >> 32), fy = (int) key;
			int sx = (int) Math.round(cxs + (fx - viewCx) * tz);
			int sy = (int) Math.round(cys + (fy - viewCy) * tz);
			int ts = (int) Math.round(tz);
			if (sx >= wx && sy >= wy && sx + ts <= wx + ww && sy + ts <= wy + wh) { // whole-tile clip
				g.image(e.getValue(), new Coord(sx, sy), new Coord(ts, ts));
				drawn++;
			}
		}
		if (tileTex.isEmpty()) {
			MasterMapTheme.ctext(g, "No mapped tiles for this view.", mapX + mapW / 2, bodyY + bodyH / 2 - 8, MasterMapTheme.TEXT_MUTED);
			MasterMapTheme.ctext(g, "Move through the world or switch to a mapped layer.", mapX + mapW / 2, bodyY + bodyH / 2 + 10, MasterMapTheme.TEXT_MUTED);
		}
		// you-are-here
		if (pf != null) {
			int px = (int) Math.round(cxs + (pf.x + 0.5 - viewCx) * tz);
			int py = (int) Math.round(cys + (pf.y + 0.5 - viewCy) * tz);
			if (px >= wx && px <= wx + ww && py >= wy && py <= wy + wh) {
				g.chcolor(MasterMapTheme.STATUS_OK);
				g.frect(new Coord(px - 4, py - 4), new Coord(8, 8));
				g.chcolor(MasterMapTheme.TEXT_DARK);
				g.rect(new Coord(px - 4, py - 4), new Coord(8, 8));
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
		// badges (top-right)
		int bx = mapX + mapW - 10;
		String[] bd = {MapLayer.name(activeLayer), "Global", anchorLabel()};
		java.awt.Color[] bc = {MasterMapTheme.STATUS_OK, MasterMapTheme.GOLD, anchorColor()};
		for (int i = bd.length - 1; i >= 0; i--) {
			int bw = Text.render(bd[i]).sz().x + 20;
			bx -= bw;
			MasterMapTheme.seal(g, bx, bodyY + 10, bw, 26, bd[i], bc[i]);
			bx -= 6;
		}
		// plaques
		plaque(g, mapX + 10, bodyY + bodyH - 32, 260, 22, "Ferine " + (pf == null ? "--,--" : (pf.x + "," + pf.y)) + " | " + MapLayer.name(activeLayer));
		plaque(g, mapX + mapW - 128, bodyY + bodyH - 32, 118, 22, "Zoom " + (int) Math.round(zoom * 100) + "%");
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
			MasterMapTheme.wood(g, rightX + 6, bodyY + 6, 22, 22, "I", false);
			return;
		}
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		MasterMapTheme.text(g, "No Selection", rightX + 52, bodyY + 12, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Parchment inspector", rightX + 52, bodyY + 30, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.wood(g, rightX + rightW - 26, bodyY + 6, 20, 20, ">", false);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		int sy = bodyY + INSP_HEADER_H + INSP_TABS_H;
		int sh = bodyH - INSP_HEADER_H - INSP_TABS_H - INSP_ACTION_H;
		MasterMapTheme.ctext(g, "Select a tile, mark, claim,", rightX + rightW / 2, sy + sh / 2 - 8, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.ctext(g, "road sign, or segment on the map.", rightX + rightW / 2, sy + sh / 2 + 10, MasterMapTheme.TEXT_MUTED);
		int actY = bodyY + bodyH - INSP_ACTION_H;
		MasterMapTheme.divider(g, rightX + 8, actY, rightW - 16);
		int[] aw = {72, 60, 60, 72};
		String[] al = {"Center", "Pin", "Hide", "Export"};
		int ax = rightX + rightW - 8;
		for (int i = al.length - 1; i >= 0; i--) {
			ax -= aw[i];
			MasterMapTheme.wood(g, ax, actY + 8, aw[i], CTRL_H, al[i], false);
			ax -= 6;
		}
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(rightX, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private void drawStatusBar(GOut g) {
		MasterMapTheme.frame(g, stX, stY, stW, STATUS_H, MasterMapTheme.PANEL);
		int leftZ = (int) (stW * 0.45);
		MasterMapTheme.text(g, "Hover a target...", stX + 8, stY + 6, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "DB idle", stX + leftZ + 8, stY + 6, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.rtext(g, anchorLabel() + " | " + MapLayer.name(activeLayer), stX + stW - 8, stY + STATUS_H / 2, anchorColor());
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
		for (Tex t : tileTex.values()) {
			if (t instanceof TexI)
				((TexI) t).dispose();
		}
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
	}

	private void initView() {
		Coord pf = playerFerineGrid();
		if (pf != null) {
			viewCx = pf.x; viewCy = pf.y;
			viewInit = true;
			return;
		}
		if (!tileTex.isEmpty()) {
			long sx = 0, sy = 0;
			for (long key : tileTex.keySet()) {
				sx += (int) (key >> 32);
				sy += (int) key;
			}
			viewCx = (double) sx / tileTex.size();
			viewCy = (double) sy / tileTex.size();
			viewInit = true;
		}
		// else leave (0,0) and try again next frame
	}

	/** Player's current Ferine grid coord, or null if unknown / unanchored. */
	private Coord playerFerineGrid() {
		try {
			if (ui == null || ui.mainview == null || ui.sess == null || ui.sessionCtx == null)
				return (null);
			GeolocManager geo = ui.sessionCtx.geoloc();
			if (!geo.isAnchored())
				return (null);
			Gob pl = ui.sess.glob.oc.getgob(ui.mainview.playergob);
			if (pl == null)
				return (null);
			Coord pgrid = pl.getc().div(tilesz).div(cmaps);
			return (geo.sessionTileToFerine(pgrid));
		} catch (Throwable t) {
			return (null);
		}
	}

	private void centerOnPlayer() {
		Coord pf = playerFerineGrid();
		if (pf != null) { viewCx = pf.x; viewCy = pf.y; }
	}

	private void fitTiles() {
		if (tileTex.isEmpty())
			return;
		int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE;
		for (long key : tileTex.keySet()) {
			int fx = (int) (key >> 32), fy = (int) key;
			minx = Math.min(minx, fx); maxx = Math.max(maxx, fx);
			miny = Math.min(miny, fy); maxy = Math.max(maxy, fy);
		}
		viewCx = (minx + maxx + 1) / 2.0;
		viewCy = (miny + maxy + 1) / 2.0;
		double spanX = (maxx - minx + 1), spanY = (maxy - miny + 1);
		double zx = (mapW - 16) / (spanX * tileSize), zy = (bodyH - 16) / (spanY * tileSize);
		zoom = clampZoom(Math.min(zx, zy));
	}

	private static double clampZoom(double z) {
		return Math.max(0.1, Math.min(8.0, z));
	}

	// ---- interaction -----------------------------------------------------------------

	public boolean mousedown(Coord mc, int button) {
		if (!folded && button == 1 && mc.x >= sz.x - 14 && mc.y >= sz.y - 14) {
			parent.setfocus(this); raise(); rsm = true; rzoff = mc; ui.grabmouse(this); return (true);
		}
		Coord c = xlate(mc, false);
		if (button == 1) {
			for (int i = 0; i < SECTIONS.length; i++) {
				int sy = bodyY + 4 + i * RAIL_SLOT_H;
				if (hit(c, leftX, sy, RAIL_W, RAIL_SLOT_H - 2)) {
					activeSection = i; leftExpanded = true; sidebarScroll = 0; relayout(); savePrefs(); return (true);
				}
			}
			int cx = leftX + RAIL_W, cw = leftW - RAIL_W;
			if (leftExpanded && hit(c, cx + cw - 26, bodyY + 6, 20, 20)) { toggleLeft(); return (true); }
			if (rightExpanded && hit(c, rightX + rightW - 26, bodyY + 6, 20, 20)) { toggleRight(); return (true); }
			if (!rightExpanded && hit(c, rightX, bodyY, RAIL_W, bodyH)) { toggleRight(); return (true); }
			if (leftExpanded && hit(c, leftX + leftW - RESIZER_W, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 1; dragStartW = savedLeftW; dragStart = c; ui.grabmouse(this); return (true);
			}
			if (rightExpanded && hit(c, rightX, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 2; dragStartW = savedRightW; dragStart = c; ui.grabmouse(this); return (true);
			}
			// map mini controls
			String[] mc2 = {"-", "+", "Fit", "Cur"};
			int mxx = mapX + 10;
			for (String s : mc2) {
				if (hit(c, mxx, bodyY + 10, 28, 26)) { mapButton(s); return (true); }
				mxx += 28 + 4;
			}
			// layer rows
			if (leftExpanded && SECTIONS[activeSection].equals("Layers")) {
				int sel = layerRowAt(c);
				if (sel >= 0) { setActiveLayer(sel); return (true); }
			}
			// pan inside the map
			if (hit(c, mapX, bodyY, mapW, bodyH)) {
				panning = true; panLast = mc; ui.grabmouse(this); return (true);
			}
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
		tilesRequested = false; // re-request for the new layer
		tileImgs.clear();
		refreshTiles();
		tilesRequested = true;
	}

	private int layerRowAt(Coord c) {
		int cx = leftX + RAIL_W, cw = leftW - RAIL_W;
		int by = bodyY + 56 + 28, bw = cw - 16, bx = cx + 8;
		int bh = bodyY + bodyH - by - 8;
		if (!hit(c, bx, by, bw, bh))
			return (-1);
		int[] ids = {0, 1, 2, 3, 4, 5, 81, 99};
		int idx = (c.y - by + sidebarScroll) / ROW_H;
		return (idx >= 0 && idx < ids.length) ? ids[idx] : -1;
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
			if (tz > 0) {
				viewCx -= (mc.x - panLast.x) / tz;
				viewCy -= (mc.y - panLast.y) / tz;
			}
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
		if (leftExpanded && hit(c, leftX + RAIL_W, bodyY, leftW - RAIL_W, bodyH)) {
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
		putInt("mastermap_section", activeSection);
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
