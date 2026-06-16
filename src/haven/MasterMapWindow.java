package haven;

import haven.geoloc.MapLayer;
import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;
import haven.geoloc.SessionSummary;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static haven.MCache.cmaps;

/**
 * Master Map window — the in-game cartographer's atlas. Built on the Haven {@link Window} (ornate
 * brown/gold frame, gold title plaque, close button), styled with {@link MasterMapTheme}.
 *
 * <p>The window owns the chrome only: toolbar, mode rail, left index, layer palette, inspector,
 * status bar, and the on-map control overlay (zoom/Fit/Cur, palette strip, plaques). The map area
 * itself is a real clipped child widget — {@link MapViewportWidget} — embedded in the map region
 * and sized in {@link #relayout()}. The viewport owns the GL scissor, the world&lt;-&gt;screen
 * transform, pan/zoom and selection; the inspector reads its selection through getters and the
 * toolbar calls its view methods.
 */
public class MasterMapWindow extends Window implements MapViewportWidget.Host {
	static final int PAD = 10, GAP = 8;
	static final int TOOLBAR_H = 42, STATUS_H = 26;
	static final int LEFT_W = 300, RIGHT_W = 350;
	static final int LEFT_MIN_W = 250, LEFT_MAX_W = 400, RIGHT_MIN_W = 300, RIGHT_MAX_W = 460, MAP_MIN_W = 320;
	static final int LEFT_COLLAPSED = 28, RIGHT_COLLAPSED = 28;
	static final int WIN_MIN_W = 1100, WIN_MIN_H = 650, WIN_DEF_W = 1500, WIN_DEF_H = 1010;
	static final int RESIZER_W = 5, CTRL_H = 28, ROW_H = 24;
	static final int INSP_HEADER_H = 60;

	private static final String[] MODES = {"Overview", "Layers", "Marks", "Claims", "Travel", "Sessions", "Conflicts"};
	static final int M_OVERVIEW = 0, M_LAYERS = 1, M_MARKS = 2, M_CLAIMS = 3, M_TRAVEL = 4, M_SESSIONS = 5, M_CONFLICTS = 6;
	private static final String[] LAYER_NAMES = {"Surface", "Cave I", "Cave II", "Cave III", "Cave IV", "Cave V", "Interior", "Non-Surface Unknown"};
	private static final int[] LAYER_IDS = {0, 1, 2, 3, 4, 5, 81, 99};
	private static final String[] DEFAULT_GROUPS = {"Mines", "Caves", "Travel", "Claims", "Resources", "Private", "User Pins"};
	private static final String[] MARK_TAGS = {"private", "export-off", "unresolved", "needs-review", "cave", "surface"};
	private static final String[] PALETTE = {"Tiles", "Auto-POIs", "Claims", "Travel", "Pins", "Issues", "Labels"};
	static final int P_TILES = 0, P_AUTOPOI = 1, P_CLAIMS = 2, P_TRAVEL = 3, P_PINS = 4, P_ISSUES = 5, P_LABELS = 6;

	// persisted UI state
	private int savedLeftW, savedRightW;
	private boolean leftExpanded = true, rightExpanded = true;
	private int activeMode = M_OVERVIEW;

	// layout (client space)
	private Coord cont;
	private int sidebarScroll = 0, lastMaxScroll = 0;
	private int bodyY, bodyH, leftX, leftW, rightX, rightW, mapX, mapW;
	private int tbX, tbY, tbW, stX, stY, stW;
	private final List<int[]> layerRowHits = new ArrayList<int[]>();
	private final List<int[]> modeHits = new ArrayList<int[]>();
	private final List<long[]> sessionRowHits = new ArrayList<long[]>();

	// map view + tiles (the viewport widget owns the transform/scissor/input)
	private int activeLayer = MapLayer.SURFACE;
	private final TileProvider tiles = new TileProvider();
	private MapViewportWidget viewport;
	private String tilesKey = ""; // "G:<layer>" | "L<sid>:<layer>" | "S<sid>:<layer>"
	private int markRefreshTick = 0, dbgTick = 0;
	private final boolean[] paletteOn = {true, true, true, true, true, true, false};
	private final List<int[]> paletteHits = new ArrayList<int[]>();

	// session browsing
	static final class SessionRow {
		final long id; final String title, sub; final int tiles;
		SessionRow(long id, String title, String sub, int tiles) { this.id = id; this.title = title; this.sub = sub; this.tiles = tiles; }
	}
	private volatile List<SessionRow> sessions = new ArrayList<SessionRow>();
	private volatile boolean sessionsLoaded = false, sessionsRequested = false;
	private long browseSessionId = -1;

	// Marks mode (POI browser)
	private volatile List<haven.geoloc.PoiSummary> marks = new ArrayList<haven.geoloc.PoiSummary>();
	private volatile boolean marksLoaded = false, marksRequested = false;
	private final java.util.Set<String> groupFilter = new java.util.HashSet<String>();
	private final java.util.Set<String> tagFilter = new java.util.HashSet<String>();
	private haven.geoloc.PoiSummary selPoi;
	private static final class FiltHit { final String kind, slug; final int x, y, w, h;
		FiltHit(String k, String s, int x, int y, int w, int h) { kind = k; slug = s; this.x = x; this.y = y; this.w = w; this.h = h; } }
	private final List<FiltHit> filtHits = new ArrayList<FiltHit>();
	private final List<long[]> markRowHits = new ArrayList<long[]>();

	// selection (right-hand inspector) — selType 2 = POI (window-owned); tile/gob/claim come from the viewport
	private int selType = 0;
	private final List<int[]> inspHits = new ArrayList<int[]>();

	// interaction (window chrome only)
	private boolean rsm = false;
	private Coord rzoff = Coord.z;
	private int dragResizer = 0, dragStartW = 0;
	private Coord dragStart = Coord.z;

	public MasterMapWindow(Coord c, Widget parent) {
		super(c, new Coord(WIN_DEF_W, WIN_DEF_H), parent, "Master Map");
		savedLeftW = prefInt("mastermap_left_width", LEFT_W);
		savedRightW = prefInt("mastermap_right_width", RIGHT_W);
		leftExpanded = prefBool("mastermap_left_expanded", true);
		rightExpanded = prefBool("mastermap_right_expanded", true);
		activeMode = clamp(prefInt("mastermap_mode", M_OVERVIEW), 0, MODES.length - 1);
		for (int i = 0; i < paletteOn.length; i++)
			paletteOn[i] = prefBool("mastermap_pal_" + i, paletteOn[i]);
		// embed the clipped map viewport as a real child (positioned/sized in relayout()).
		viewport = new MapViewportWidget(ui, new Coord(0, 0), new Coord(MAP_MIN_W, 200), this, tiles);
		viewport.parent = this;
		viewport.link();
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
		if (viewport != null) {
			viewport.c = new Coord(mapX, bodyY);
			viewport.sz = new Coord(Math.max(1, mapW), Math.max(1, bodyH));
		}
	}

	// ---- MapViewportWidget.Host ------------------------------------------------------

	public GeolocManager geoloc() {
		try {
			return (ui != null && ui.sessionCtx != null) ? ui.sessionCtx.geoloc() : null;
		} catch (Throwable t) {
			return (null);
		}
	}
	public MiniMap mini() {
		try { return (ui != null && ui.slen != null) ? ui.slen.mini : null; } catch (Throwable t) { return (null); }
	}
	public Glob glob() {
		try { return (ui != null && ui.sess != null) ? ui.sess.glob : null; } catch (Throwable t) { return (null); }
	}
	public boolean browsing() {
		return (activeMode == M_SESSIONS && browseSessionId >= 0);
	}
	public long browseSessionId() { return (browseSessionId); }
	public int activeLayer() { return (activeLayer); }
	public boolean paletteOn(int idx) { return (idx >= 0 && idx < paletteOn.length && paletteOn[idx]); }
	public boolean debugTick() { return (dbgTick % 180 == 0); }

	// ---- helpers ----------------------------------------------------------------------

	private boolean anchored() {
		GeolocManager g = geoloc();
		return (g != null && g.isAnchored());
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

	// ---- regions ----------------------------------------------------------------------

	public void cdraw(GOut g) {
		requestMarksOnce();
		if (++markRefreshTick > 300) { markRefreshTick = 0; marksRequested = false; }
		dbgTick++;
		requestTilesIfStale();
		drawToolbar(g);
		drawLeftSidebar(g);
		drawCanvasFrame(g);
		drawInspector(g);
		drawStatusBar(g);
		drawResizeGrip(g);
	}

	/**
	 * Draw window chrome, then the embedded viewport (a real child), then the on-map control overlay
	 * ON TOP of the panned map. {@code super.draw} renders cdraw + the child viewport; the overlay
	 * (zoom/Fit/Cur, palette, plaques, layer chip) is drawn afterwards so it floats above the map.
	 */
	public void draw(GOut og) {
		super.draw(og);
		drawMapOverlay(og.reclip(xlate(Coord.z, true), sz));
	}

	private void drawToolbar(GOut g) {
		MasterMapTheme.frame(g, tbX, tbY, tbW, TOOLBAR_H, MasterMapTheme.PANEL);
		int y = tbY + (TOOLBAR_H - CTRL_H) / 2;
		int x = tbX + 8;
		MasterMapTheme.text(g, "Scope", x, y + 8, MasterMapTheme.TEXT_MUTED); x += 48;
		dropdown(g, x, y, 120, anchored() ? "Global" : "Local"); x += 120 + 10;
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

	private List<String[]> modeRows(int mode) {
		List<String[]> r = new ArrayList<String[]>();
		GeolocManager geo = geoloc();
		if (mode == M_OVERVIEW) {
			Coord pf = playerFerineGrid();
			String chr = "";
			try { chr = (ui != null && ui.sess != null) ? ui.sess.charname : ""; } catch (Throwable t) { }
			r.add(new String[] {"H", "Current Place"});
			r.add(new String[] {"KV", "Anchor", anchored() ? "geoloc.dat" : "Local-only"});
			r.add(new String[] {"KV", "Layer", (geo != null) ? MapLayer.name(geo.currentLayer()) : MapLayer.name(activeLayer)});
			r.add(new String[] {"KV", "Global", pf == null ? "" : (pf.x + ", " + pf.y)});
			r.add(new String[] {"KV", "Committed tiles", String.valueOf(tiles.size())});
			r.add(new String[] {"H", "Current Segment"});
			r.add(new String[] {"KV", "Character", chr});
			r.add(new String[] {"KV", "Session", (geo != null && geo.currentMapSessionId() >= 0) ? String.valueOf(geo.currentMapSessionId()) : ""});
			r.add(new String[] {"KV", "Segment", (geo != null && geo.currentSegmentIndex() > 0) ? String.valueOf(geo.currentSegmentIndex()) : ""});
			r.add(new String[] {"KV", "Scope", anchored() ? "Global" : "Local-only"});
			r.add(new String[] {"H", "Quick Counts"});
			r.add(new String[] {"KV", "Live grids", String.valueOf(viewport != null ? viewport.liveDrawn() : 0)});
			r.add(new String[] {"KV", "Sessions", sessionsLoaded ? String.valueOf(sessions.size()) : "-"});
			r.add(new String[] {"H", "Warnings"});
			if (!anchored()) r.add(new String[] {"NOTE", "Local-only: not anchored yet."});
			if (geo != null && geo.currentLayer() == 99) r.add(new String[] {"NOTE", "Non-Surface Unknown (never committed)."});
			if (anchored() && (geo == null || geo.currentLayer() != 99)) r.add(new String[] {"NOTE", "No warnings."});
		} else if (mode == M_LAYERS) {
			r.add(new String[] {"H", "Layers"});
			for (int i = 0; i < LAYER_NAMES.length; i++)
				r.add(new String[] {"LYR", LAYER_NAMES[i], String.valueOf(LAYER_IDS[i]), (LAYER_IDS[i] == activeLayer) ? String.valueOf(tiles.size()) : ""});
		} else if (mode == M_MARKS) {
			r.add(new String[] {"HINT", "Filter by Groups / Tags below"});
			r.add(new String[] {"H", "Groups"});
			for (String gname : DEFAULT_GROUPS) r.add(new String[] {"FILT", gname, "G", slugOf(gname)});
			r.add(new String[] {"H", "Tags"});
			for (String t : MARK_TAGS) r.add(new String[] {"FILT", t, "T", t});
			r.add(new String[] {"H", "Results"});
			if (!marksLoaded) {
				r.add(new String[] {"NOTE", "Loading marks..."});
			} else {
				int shown = 0;
				for (haven.geoloc.PoiSummary p : marks) {
					if (!markMatches(p))
						continue;
					String sub = (p.groupName != null ? p.groupName : "Ungrouped") + "  |  " + MapLayer.name(p.layerId)
						+ (p.exportable ? "" : "  |  export off");
					r.add(new String[] {"RES", p.label, sub, String.valueOf(p.id)});
					shown++;
				}
				if (shown == 0)
					r.add(new String[] {"NOTE", marks.isEmpty() ? "No marks recorded yet." : "No marks match the filters."});
			}
		} else if (mode == M_CLAIMS) {
			r.add(new String[] {"H", "Relationship"});
			for (String t : new String[] {"Own", "Foreign", "Unknown"}) r.add(new String[] {"FILT", t});
			r.add(new String[] {"H", "Type"});
			for (String t : new String[] {"Personal", "Village", "Unknown"}) r.add(new String[] {"FILT", t});
			r.add(new String[] {"H", "Results"});
			r.add(new String[] {"NOTE", "No claims recorded yet."});
		} else if (mode == M_TRAVEL) {
			r.add(new String[] {"H", "Node type"});
			for (String t : new String[] {"Crossroads", "Roadsign", "Milestone"}) r.add(new String[] {"FILT", t});
			r.add(new String[] {"H", "Edge state"});
			for (String t : new String[] {"Resolved", "Label-only", "Unresolved"}) r.add(new String[] {"FILT", t});
			r.add(new String[] {"H", "Results"});
			r.add(new String[] {"NOTE", "No travel nodes recorded yet."});
		} else if (mode == M_SESSIONS) {
			r.add(new String[] {"H", "Local Sessions"});
			if (!sessionsLoaded) {
				r.add(new String[] {"NOTE", "Loading sessions..."});
			} else if (sessions.isEmpty()) {
				r.add(new String[] {"NOTE", "No local sessions recorded."});
			} else {
				for (SessionRow s : sessions)
					r.add(new String[] {"SESS", s.title, s.sub, String.valueOf(s.id)});
			}
		} else if (mode == M_CONFLICTS) {
			r.add(new String[] {"H", "Tile Conflicts"});
			r.add(new String[] {"NOTE", "No conflicts recorded yet."});
		}
		return (r);
	}

	private void setMode(int m) {
		if (m == activeMode)
			return;
		activeMode = clamp(m, 0, MODES.length - 1);
		sidebarScroll = 0;
		putInt("mastermap_mode", activeMode);
		if (activeMode == M_SESSIONS)
			requestSessionsOnce();
		else if (activeMode == M_MARKS)
			requestMarksOnce();
	}

	private void drawLeftSidebar(GOut g) {
		if (activeMode == M_SESSIONS)
			requestSessionsOnce();
		else if (activeMode == M_MARKS)
			requestMarksOnce();
		MasterMapTheme.frame(g, leftX, bodyY, leftW, bodyH, MasterMapTheme.PANEL);
		layerRowHits.clear();
		modeHits.clear();
		sessionRowHits.clear();
		filtHits.clear();
		markRowHits.clear();
		if (!leftExpanded) {
			MasterMapTheme.wood(g, leftX + 3, bodyY + 6, 22, 22, ">", false);
			return;
		}
		MasterMapTheme.text(g, MODES[activeMode], leftX + 10, bodyY + 9, MasterMapTheme.GOLD);
		MasterMapTheme.wood(g, leftX + leftW - 26, bodyY + 6, 20, 20, "<", false);
		MasterMapTheme.divider(g, leftX + 8, bodyY + 30, leftW - 16);
		int ry = bodyY + 36;
		for (int i = 0; i < MODES.length; i++) {
			boolean active = (i == activeMode);
			int rh = 24;
			if (active)
				MasterMapTheme.wood(g, leftX + 8, ry, leftW - 16, rh, "", false);
			MasterMapTheme.text(g, MODES[i], leftX + 18, ry + 5, active ? MasterMapTheme.GOLD_TEXT : MasterMapTheme.TEXT);
			String badge = modeBadge(i);
			if (badge != null)
				MasterMapTheme.rtext(g, badge, leftX + leftW - 18, ry + rh / 2, active ? MasterMapTheme.GOLD_TEXT : MasterMapTheme.TEXT_MUTED);
			modeHits.add(new int[] {i, leftX + 8, ry, leftW - 16, rh});
			ry += rh + 2;
		}
		MasterMapTheme.divider(g, leftX + 8, ry + 3, leftW - 16);
		drawModeContent(g, leftX, ry + 10, leftW, bodyY + bodyH - (ry + 10) - 6);
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(leftX + leftW - RESIZER_W, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private static final String[] PALETTE_SHORT = {"Tiles", "POIs", "Claims", "Travel", "Pins", "Issues", "Labels"};

	/** Minimal on-map "Show on Map" palette: a compact toggle strip tucked in the canvas corner. */
	private void drawMapPalette(GOut g) {
		paletteHits.clear();
		int rh = 16, pw = 70, x = mapX + 10, y = bodyY + 44; // under the zoom controls
		int ph = PALETTE.length * rh + 6;
		g.chcolor(new Color(0x15, 0x1B, 0x1D, 205));
		g.frect(new Coord(x - 4, y - 4), new Coord(pw, ph));
		g.chcolor(MasterMapTheme.GOLD_DARK);
		g.rect(new Coord(x - 4, y - 4), new Coord(pw, ph));
		g.chcolor();
		for (int i = 0; i < PALETTE.length; i++) {
			int ry = y + i * rh;
			g.chcolor(paletteOn[i] ? MasterMapTheme.GOLD : MasterMapTheme.PANEL_DARK);
			g.frect(new Coord(x, ry + 3), new Coord(9, 9));
			g.chcolor(MasterMapTheme.GOLD_DARK);
			g.rect(new Coord(x, ry + 3), new Coord(9, 9));
			g.chcolor();
			MasterMapTheme.text(g, PALETTE_SHORT[i], x + 15, ry + 1, paletteOn[i] ? MasterMapTheme.TEXT : MasterMapTheme.TEXT_MUTED);
			paletteHits.add(new int[] {i, x - 4, ry, pw, rh});
		}
	}

	private String modeBadge(int mode) {
		if (mode == M_LAYERS && !tiles.isEmpty())
			return (String.valueOf(tiles.size()));
		if (mode == M_SESSIONS && sessionsLoaded && !sessions.isEmpty())
			return (String.valueOf(sessions.size()));
		return (null);
	}

	private static int kindH(String kind) {
		if (kind.equals("H")) return (24);
		if (kind.equals("NOTE") || kind.equals("HINT")) return (20);
		if (kind.equals("SEARCH")) return (28);
		if (kind.equals("FILT")) return (22);
		if (kind.equals("SESS") || kind.equals("RES")) return (40);
		return (ROW_H);
	}

	private int modeContentHeight(int mode) {
		int h = 8;
		for (String[] row : modeRows(mode))
			h += kindH(row[0]);
		return (h);
	}

	private void drawModeContent(GOut g, int x, int y0, int w, int h) {
		List<String[]> rows = modeRows(activeMode);
		int total = modeContentHeight(activeMode);
		lastMaxScroll = Math.max(0, total - h);
		sidebarScroll = clamp(sidebarScroll, 0, lastMaxScroll);
		int y = y0 - sidebarScroll;
		for (String[] row : rows) {
			String kind = row[0];
			int rh = kindH(kind);
			if (y + rh > y0 && y < y0 + h)
				drawModeRow(g, kind, row, x, y, w, rh, y0, h);
			y += rh;
		}
		if (lastMaxScroll > 0) {
			int thumbH = Math.max(24, (int) ((long) h * h / total));
			int thumbY = y0 + (int) ((long) (h - thumbH) * sidebarScroll / lastMaxScroll);
			g.chcolor(MasterMapTheme.PANEL_DARK);
			g.frect(new Coord(leftX + leftW - 5, y0), new Coord(3, h));
			g.chcolor(MasterMapTheme.GOLD_DARK);
			g.frect(new Coord(leftX + leftW - 5, thumbY), new Coord(3, thumbH));
			g.chcolor();
		}
	}

	private void drawModeRow(GOut g, String kind, String[] row, int x, int y, int w, int rh, int y0, int h) {
		if (kind.equals("H")) {
			MasterMapTheme.text(g, row[1], x + 10, y + 5, MasterMapTheme.GOLD);
			MasterMapTheme.divider(g, x + 10, y + rh - 3, w - 20);
		} else if (kind.equals("KV")) {
			ledgerRow(g, x + 6, y, w - 12, row[1], row[2]);
		} else if (kind.equals("NOTE")) {
			MasterMapTheme.text(g, row[1], x + 12, y + 3, MasterMapTheme.TEXT_MUTED);
		} else if (kind.equals("HINT")) {
			MasterMapTheme.text(g, row[1], x + 10, y + 3, MasterMapTheme.GOLD_DARK);
		} else if (kind.equals("SEARCH")) {
			MasterMapTheme.well(g, x + 8, y, w - 16, 24);
			MasterMapTheme.text(g, row[1], x + 14, y + 5, MasterMapTheme.TEXT_MUTED);
		} else if (kind.equals("FILT")) {
			boolean on = row.length >= 4 && (("G".equals(row[2]) && groupFilter.contains(row[3]))
				|| ("T".equals(row[2]) && tagFilter.contains(row[3])));
			MasterMapTheme.text(g, on ? "[x]" : "[ ]", x + 12, y + 3, on ? MasterMapTheme.GOLD : MasterMapTheme.TEXT_MUTED);
			MasterMapTheme.text(g, row[1], x + 38, y + 3, on ? MasterMapTheme.GOLD_TEXT : MasterMapTheme.TEXT);
			if (row.length >= 4)
				filtHits.add(new FiltHit(row[2], row[3], x + 6, Math.max(y0, y), w - 12, rh));
		} else if (kind.equals("RES")) {
			long pid = Long.parseLong(row[3]);
			boolean sel = (selType == 2 && selPoi != null && selPoi.id == pid);
			g.chcolor(sel ? MasterMapTheme.PANEL_ROW : MasterMapTheme.PANEL_ROW2);
			g.frect(new Coord(x + 6, y), new Coord(w - 12, rh - 2));
			g.chcolor();
			MasterMapTheme.text(g, row[1], x + 12, y + 4, sel ? MasterMapTheme.GOLD_TEXT : MasterMapTheme.TEXT);
			MasterMapTheme.text(g, row[2], x + 12, y + 21, MasterMapTheme.TEXT_MUTED);
			markRowHits.add(new long[] {pid, x + 6, Math.max(y0, y), w - 12, rh});
		} else if (kind.equals("LYR")) {
			int lid = Integer.parseInt(row[2]);
			boolean shown = (lid == activeLayer);
			g.chcolor(shown ? MasterMapTheme.PANEL_ROW : MasterMapTheme.PANEL_ROW2);
			g.frect(new Coord(x + 6, y), new Coord(w - 12, rh - 1));
			g.chcolor();
			MasterMapTheme.text(g, shown ? "[x]" : "[ ]", x + 12, y + 6, shown ? MasterMapTheme.GOLD : MasterMapTheme.TEXT_MUTED);
			MasterMapTheme.text(g, row[1], x + 38, y + 6, (lid == 99) ? MasterMapTheme.STATUS_LOCAL : MasterMapTheme.TEXT);
			MasterMapTheme.rtext(g, row[3], x + w - 12, y + rh / 2, MasterMapTheme.TEXT_MUTED);
			layerRowHits.add(new int[] {lid, x + 6, Math.max(y0, y), w - 12, rh});
		} else if (kind.equals("SESS")) {
			long sid = Long.parseLong(row[3]);
			boolean sel = (sid == browseSessionId);
			g.chcolor(sel ? MasterMapTheme.PANEL_ROW : MasterMapTheme.PANEL_ROW2);
			g.frect(new Coord(x + 6, y), new Coord(w - 12, rh - 2));
			g.chcolor();
			MasterMapTheme.text(g, row[1], x + 12, y + 4, sel ? MasterMapTheme.GOLD_TEXT : MasterMapTheme.TEXT);
			MasterMapTheme.text(g, row[2], x + 12, y + 21, MasterMapTheme.TEXT_MUTED);
			sessionRowHits.add(new long[] {sid, x + 6, Math.max(y0, y), w - 12, rh});
		}
	}

	// ---- canvas frame + on-map overlay -----------------------------------------------

	/** Outer frame label of the map region; the live map is the embedded viewport child. */
	private void drawCanvasFrame(GOut g) {
		// (the viewport child paints its own well/frame; nothing to draw under it here)
	}

	/** On-map control overlay, drawn AFTER the viewport child so it floats above the map. */
	private void drawMapOverlay(GOut g) {
		boolean browse = browsing();
		Coord pw = browse ? null : viewport.playerWorldGrid();
		String lname = MapLayer.name(activeLayer);
		// mini controls (top-left)
		String[] mc = {"-", "+", "Fit", "Cur"};
		int mxx = mapX + 10;
		for (String s : mc) {
			MasterMapTheme.wood(g, mxx, bodyY + 10, 28, 26, s, false);
			mxx += 28 + 4;
		}
		drawMapPalette(g);
		// viewport-context chip (top-right)
		int bw = Text.render(lname).sz().x + 20;
		MasterMapTheme.seal(g, mapX + mapW - 10 - bw, bodyY + 10, bw, 26, lname, activeLayer == 99 ? MasterMapTheme.STATUS_LOCAL : MasterMapTheme.STATUS_OK);
		// plaques
		String posPlaque = browse
			? ("Session #" + browseSessionId + "  |  " + lname)
			: ((anchored() ? "Global " : "Local ") + (pw == null ? "--, --" : (pw.x + ", " + pw.y)) + "  |  " + lname);
		plaque(g, mapX + 10, bodyY + bodyH - 32, 280, 22, posPlaque);
		plaque(g, mapX + mapW - 128, bodyY + bodyH - 32, 118, 22, "Zoom " + (int) Math.round(viewport.zoom() * 100) + "%");
	}

	private void plaque(GOut g, int x, int y, int w, int h, String text) {
		MasterMapTheme.well(g, x, y, w, h);
		g.chcolor(MasterMapTheme.GOLD_DARK);
		g.rect(new Coord(x, y), new Coord(w, h));
		MasterMapTheme.text(g, text, x + 8, y + 5, MasterMapTheme.TEXT);
		g.chcolor();
	}

	// ---- inspector --------------------------------------------------------------------

	private void drawInspector(GOut g) {
		MasterMapTheme.frame(g, rightX, bodyY, rightW, bodyH, MasterMapTheme.PANEL);
		inspHits.clear();
		// reconcile selection: viewport selections (tile/gob/claim) win; POI is window-owned (selType 2)
		int vsel = viewport.selType();
		if (vsel != MapViewportWidget.SEL_NONE)
			selType = vsel; // 1 tile, 3 gob, 4 claim — match the legacy codes
		if (!rightExpanded) {
			MasterMapTheme.wood(g, rightX + 3, bodyY + 6, 22, 22, "<", false);
			return;
		}
		MasterMapTheme.wood(g, rightX + rightW - 26, bodyY + 6, 20, 20, ">", false);
		if (selType == 1)
			drawTileInspector(g);
		else if (selType == 2)
			drawPoiInspector(g);
		else if (selType == 3)
			drawGobInspector(g);
		else if (selType == 4)
			drawClaimInspector(g);
		else
			drawEmptyInspector(g);
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(rightX, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private void drawEmptyInspector(GOut g) {
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		MasterMapTheme.text(g, "No Selection", rightX + 52, bodyY + 12, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Parchment inspector", rightX + 52, bodyY + 30, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		int cy = bodyY + INSP_HEADER_H + 10;
		MasterMapTheme.text(g, "Click a tile on the map to inspect it.", rightX + 12, cy, MasterMapTheme.TEXT);
		String[] items = {"Tile", "Mark", "Claim", "Road sign", "Segment"};
		for (int i = 0; i < items.length; i++)
			MasterMapTheme.text(g, "  -  " + items[i], rightX + 16, cy + 22 + i * 18, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, cy + 22 + items.length * 18 + 8, rightW - 16);
		MasterMapTheme.text(g, "Tip", rightX + 12, cy + 22 + items.length * 18 + 16, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Drag to pan, click to inspect the tile", rightX + 16, cy + 22 + items.length * 18 + 34, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "underneath the cursor.", rightX + 16, cy + 22 + items.length * 18 + 50, MasterMapTheme.TEXT_MUTED);
	}

	private void drawTileInspector(GOut g) {
		int selFx = viewport.selFx(), selFy = viewport.selFy(), selLayer = viewport.selLayer();
		boolean selBrowse = viewport.selBrowse(), selHasTile = viewport.selHasTile();
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		g.chcolor(selHasTile ? MasterMapTheme.STATUS_OK : MasterMapTheme.STATUS_LOCAL);
		g.frect(new Coord(rightX + 16, bodyY + 18), new Coord(22, 22));
		g.chcolor();
		MasterMapTheme.text(g, "Tile", rightX + 52, bodyY + 14, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, selFx + ", " + selFy, rightX + 52, bodyY + 32, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		int x = rightX + 8, w = rightW - 16, y = bodyY + INSP_HEADER_H + 8;
		String frame = selBrowse ? ("Session #" + browseSessionId) : (anchored() ? "Global" : "Local");
		String source = selHasTile ? (selBrowse ? "Session observation" : "Committed global")
		                           : (viewport.liveAvailable() ? "Live (uncommitted)" : "Not mapped");
		String[][] kv = {
			{"Label", "(tile)"},
			{"Group", "-"},
			{"Tags", "-"},
			{"Layer", MapLayer.name(selLayer)},
			{"Frame", frame},
			{"Location", selFx + ", " + selFy},
			{"Source", source},
		};
		for (String[] row : kv) { ledgerRow(g, x, y, w, row[0], row[1]); y += ROW_H; }
		MasterMapTheme.divider(g, x, y + 4, w);
		y += 12;
		int bw = (w - 8) / 2;
		MasterMapTheme.wood(g, x, y, bw, CTRL_H, "Center", false);
		inspHits.add(new int[] {2, x, y, bw, CTRL_H});
		MasterMapTheme.wood(g, x + bw + 8, y, bw, CTRL_H, "Clear", false);
		inspHits.add(new int[] {1, x + bw + 8, y, bw, CTRL_H});
		y += CTRL_H + 8;
		MasterMapTheme.wood(g, x, y, bw, CTRL_H, "Add Tag", false);
		inspHits.add(new int[] {3, x, y, bw, CTRL_H});
		MasterMapTheme.wood(g, x + bw + 8, y, bw, CTRL_H, "Pin Here", false);
		inspHits.add(new int[] {4, x + bw + 8, y, bw, CTRL_H});
		y += CTRL_H + 10;
		MasterMapTheme.text(g, "Tag / pin editing writes to the local map", x + 2, y, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "DB (coming in the marks pass).", x + 2, y + 16, MasterMapTheme.TEXT_MUTED);
	}

	private void drawPoiInspector(GOut g) {
		haven.geoloc.PoiSummary p = selPoi;
		if (p == null) { selType = 0; drawEmptyInspector(g); return; }
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		boolean priv = "private".equalsIgnoreCase(p.privacy);
		g.chcolor(priv ? MasterMapTheme.STATUS_PRIVATE : MasterMapTheme.STATUS_OK);
		g.frect(new Coord(rightX + 16, bodyY + 18), new Coord(22, 22));
		g.chcolor();
		MasterMapTheme.text(g, p.label, rightX + 52, bodyY + 14, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, p.groupName != null ? p.groupName : "Ungrouped", rightX + 52, bodyY + 32, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		int x = rightX + 8, w = rightW - 16, y = bodyY + INSP_HEADER_H + 8;
		String loc = (p.ferineX != null) ? (p.ferineX + ", " + p.ferineY) : "local-only";
		String[][] kv = {
			{"Label", p.label},
			{"Group", p.groupName != null ? p.groupName : "-"},
			{"Tags", p.tags.isEmpty() ? "-" : p.tags},
			{"Layer", MapLayer.name(p.layerId)},
			{"Location", loc},
			{"Privacy", p.privacy != null ? p.privacy : "-"},
			{"Export", p.exportable ? "On" : "Off"},
			{"Source", p.resource != null ? p.resource : "-"},
		};
		for (String[] row : kv) { ledgerRow(g, x, y, w, row[0], row[1]); y += ROW_H; }
		MasterMapTheme.divider(g, x, y + 4, w);
		y += 12;
		int bw = (w - 8) / 2;
		MasterMapTheme.wood(g, x, y, bw, CTRL_H, "Center", false);
		inspHits.add(new int[] {5, x, y, bw, CTRL_H});
		MasterMapTheme.wood(g, x + bw + 8, y, bw, CTRL_H, "Clear", false);
		inspHits.add(new int[] {1, x + bw + 8, y, bw, CTRL_H});
		y += CTRL_H + 8;
		MasterMapTheme.wood(g, x, y, bw, CTRL_H, "Add Tag", false);
		inspHits.add(new int[] {3, x, y, bw, CTRL_H});
		MasterMapTheme.wood(g, x + bw + 8, y, bw, CTRL_H, "Change Group", false);
		inspHits.add(new int[] {6, x + bw + 8, y, bw, CTRL_H});
		y += CTRL_H + 10;
		MasterMapTheme.text(g, "Tag / group editing writes to the local", x + 2, y, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "map DB (next pass).", x + 2, y + 16, MasterMapTheme.TEXT_MUTED);
	}

	private void drawGobInspector(GOut g) {
		MapLayerRenderer.GobMarker m = viewport.selGobMarker();
		if (m == null) { selType = 0; drawEmptyInspector(g); return; }
		haven.geoloc.AutoPoiCatalog.Entry e = m.e;
		boolean priv = haven.geoloc.AutoPoiCatalog.PRIVATE.equals(e.privacyClass);
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		Tex ic = (m.resname != null) ? MapLayerRenderer.gobIconByResname(m.resname) : null;
		if (ic == null) ic = MapLayerRenderer.iconTexForCatalog(e.catalogId, e.subsystem);
		if (ic != null) g.image(ic, new Coord(rightX + 13, bodyY + 15));
		MasterMapTheme.text(g, e.displayName, rightX + 52, bodyY + 14, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Live marker", rightX + 52, bodyY + 32, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		int x = rightX + 8, w = rightW - 16, y = bodyY + INSP_HEADER_H + 8;
		haven.geoloc.AutoPoiCatalog.Defaults d = haven.geoloc.AutoPoiCatalog.defaultsFor(e.resourceName, null);
		String group = (d != null && d.groupSlug != null) ? d.groupSlug : "-";
		String type = haven.geoloc.AutoPoiCatalog.TRAVEL_NODE.equals(e.subsystem) ? "Travel node"
			: haven.geoloc.AutoPoiCatalog.CLAIM_OBJECT.equals(e.subsystem) ? "Claim object" : "Auto-POI";
		GeolocManager geo = geoloc();
		String layer = (geo != null) ? MapLayer.name(geo.currentLayer()) : MapLayer.name(activeLayer);
		String[][] kv = {
			{"Name", e.displayName},
			{"Type", type},
			{"Group", group},
			{"Tags", "-"},
			{"Layer", layer},
			{"Location", (viewport.selGobAnchored() ? "Global " : "Local ") + m.wgx + ", " + m.wgy},
			{"Privacy", priv ? "private" : "public"},
			{"Export", e.exportableDefault ? "On" : "Off"},
			{"Source", e.resourceName},
		};
		for (String[] row : kv) { ledgerRow(g, x, y, w, row[0], row[1]); y += ROW_H; }
		MasterMapTheme.divider(g, x, y + 4, w);
		y += 12;
		int bw = (w - 8) / 2;
		MasterMapTheme.wood(g, x, y, bw, CTRL_H, "Center", false);
		inspHits.add(new int[] {8, x, y, bw, CTRL_H});
		MasterMapTheme.wood(g, x + bw + 8, y, bw, CTRL_H, "Clear", false);
		inspHits.add(new int[] {1, x + bw + 8, y, bw, CTRL_H});
		y += CTRL_H + 10;
		MasterMapTheme.text(g, "Live object detected on the map.", x + 2, y, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "Pin / tag editing arrives with the", x + 2, y + 16, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.text(g, "Marks workspace.", x + 2, y + 32, MasterMapTheme.TEXT_MUTED);
	}

	private void drawClaimInspector(GOut g) {
		int selClaimId = viewport.selClaimId();
		int selClaimTilesW = viewport.selClaimTilesW(), selClaimTilesH = viewport.selClaimTilesH();
		boolean village = (selClaimId >= 2);
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		Color c = village ? MasterMapTheme.STATUS_PRIVATE : MasterMapTheme.GOLD;
		g.chcolor(c);
		g.frect(new Coord(rightX + 16, bodyY + 18), new Coord(22, 22));
		g.chcolor();
		MasterMapTheme.text(g, village ? "Village Claim" : "Personal Claim", rightX + 52, bodyY + 14, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, "Claim extent", rightX + 52, bodyY + 32, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		int x = rightX + 8, w = rightW - 16, y = bodyY + INSP_HEADER_H + 8;
		long area = (long) selClaimTilesW * selClaimTilesH;
		String[][] kv = {
			{"Type", village ? "Village claim" : "Personal claim"},
			{"Size", selClaimTilesW + " x " + selClaimTilesH},
			{"Area", area + " tiles"},
			{"Layer", "Surface"},
		};
		for (String[] row : kv) { ledgerRow(g, x, y, w, row[0], row[1]); y += ROW_H; }
		MasterMapTheme.divider(g, x, y + 4, w);
		y += 12;
		MasterMapTheme.wood(g, x, y, w, CTRL_H, "Clear", false);
		inspHits.add(new int[] {1, x, y, w, CTRL_H});
		y += CTRL_H + 10;
		MasterMapTheme.text(g, "Boundary read live from the claim overlay.", x + 2, y, MasterMapTheme.TEXT_MUTED);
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

	// ---- sessions (local browsing) ----------------------------------------------------

	private void requestSessionsOnce() {
		if (sessionsRequested)
			return;
		try {
			if (!MasterMap.instance().available())
				return;
			sessionsRequested = true;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					try {
						MasterMapStore store = MasterMap.instance().store();
						if (store == null)
							return;
						List<SessionSummary> ss = store.listSessions();
						List<SessionRow> rows = new ArrayList<SessionRow>();
						for (SessionSummary s : ss) {
							String title = (s.characterName != null && !s.characterName.isEmpty())
								? s.characterName : ("Session " + s.id);
							String sub = s.tileCount + " tiles  |  " + (s.anchored ? "anchored" : "local") + "  |  #" + s.id;
							rows.add(new SessionRow(s.id, title, sub, s.tileCount));
						}
						sessions = rows;
						sessionsLoaded = true;
					} catch (Throwable t) {
					}
				}
			});
		} catch (Throwable t) {
		}
	}

	private void browseSession(long sid) {
		browseSessionId = (sid == browseSessionId) ? -1 : sid;
		viewport.markViewStale(); // tilesKey is now stale -> requestTilesIfStale() reloads next frame
	}

	// ---- marks (POI browser) ----------------------------------------------------------

	private static String slugOf(String name) {
		return name.toLowerCase().replace(' ', '-');
	}

	private boolean markMatches(haven.geoloc.PoiSummary p) {
		if (!groupFilter.isEmpty() && (p.groupSlug == null || !groupFilter.contains(p.groupSlug)))
			return (false);
		if (!tagFilter.isEmpty()) {
			boolean any = false;
			for (String t : p.tags.split(","))
				if (tagFilter.contains(t)) { any = true; break; }
			if (!any)
				return (false);
		}
		return (true);
	}

	private void requestMarksOnce() {
		if (marksRequested)
			return;
		try {
			if (!MasterMap.instance().available())
				return;
			marksRequested = true;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					try {
						MasterMapStore store = MasterMap.instance().store();
						if (store == null)
							return;
						marks = store.listPois();
						marksLoaded = true;
					} catch (Throwable t) {
					}
				}
			});
		} catch (Throwable t) {
		}
	}

	private void toggleFilter(String kind, String slug) {
		java.util.Set<String> set = "G".equals(kind) ? groupFilter : tagFilter;
		if (!set.remove(slug))
			set.add(slug);
	}

	private void selectPoi(long id) {
		for (haven.geoloc.PoiSummary p : marks) {
			if (p.id == id) {
				selPoi = p;
				selType = 2;
				viewport.clearSelection(); // POI is window-owned; drop any viewport selection
				if (p.ferineX != null && anchored() && !browsing())
					viewport.centerOn(p.ferineX + 0.5, p.ferineY + 0.5);
				return;
			}
		}
	}

	// ---- map tiles --------------------------------------------------------------------

	private long currentSessionId() {
		try { GeolocManager geo = geoloc(); return (geo != null) ? geo.currentMapSessionId() : -1; } catch (Throwable t) { return (-1); }
	}

	/** Reload the viewport's tiles whenever the layer or the scope source changes (NOT every frame). */
	private void requestTilesIfStale() {
		String want;
		boolean global;
		long sid;
		if (browsing()) { want = "S" + browseSessionId + ":" + activeLayer; global = false; sid = browseSessionId; }
		else if (anchored()) { want = "G:" + activeLayer; global = true; sid = -1; }
		else { sid = currentSessionId(); want = "L" + sid + ":" + activeLayer; global = false; }
		if (want.equals(tilesKey))
			return;
		tilesKey = want;
		viewport.markViewStale(); // refit to the new source's extent on next draw
		tiles.refresh(activeLayer, global, sid);
	}

	private Coord playerFerineGrid() {
		GeolocManager geo = geoloc();
		if (geo == null || !geo.isAnchored())
			return (null);
		return (viewport.playerWorldGrid());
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
			// on-map control overlay (zoom/Fit/Cur) — intercept before the viewport child gets the click
			String[] mc2 = {"-", "+", "Fit", "Cur"};
			int mxx = mapX + 10;
			for (String s : mc2) {
				if (hit(c, mxx, bodyY + 10, 28, 26)) { mapButton(s); return (true); }
				mxx += 28 + 4;
			}
			for (int[] h : paletteHits)
				if (hit(c, h[1], h[2], h[3], h[4])) { paletteOn[h[0]] = !paletteOn[h[0]]; putBool("mastermap_pal_" + h[0], paletteOn[h[0]]); return (true); }
			for (int[] h : modeHits)
				if (hit(c, h[1], h[2], h[3], h[4])) { setMode(h[0]); return (true); }
			for (int[] h : layerRowHits)
				if (hit(c, h[1], h[2], h[3], h[4])) { setActiveLayer(h[0]); return (true); }
			for (long[] h : sessionRowHits)
				if (hit(c, (int) h[1], (int) h[2], (int) h[3], (int) h[4])) { browseSession(h[0]); return (true); }
			for (FiltHit h : filtHits)
				if (hit(c, h.x, h.y, h.w, h.h)) { toggleFilter(h.kind, h.slug); return (true); }
			for (long[] h : markRowHits)
				if (hit(c, (int) h[1], (int) h[2], (int) h[3], (int) h[4])) { selectPoi(h[0]); return (true); }
			for (int[] h : inspHits)
				if (hit(c, h[1], h[2], h[3], h[4])) { inspAction(h[0]); return (true); }
		}
		// the embedded viewport child handles map panning/selection via super.mousedown.
		return (super.mousedown(mc, button));
	}

	private void mapButton(String s) {
		if (s.equals("-")) viewport.zoomOut();
		else if (s.equals("+")) viewport.zoomIn();
		else if (s.equals("Fit")) viewport.fit();
		else if (s.equals("Cur")) viewport.centerOnPlayer();
	}

	private void inspAction(int code) {
		switch (code) {
			case 1: selType = 0; selPoi = null; viewport.clearSelection(); break; // Clear
			case 2: viewport.centerOnSelection(); break;                          // Center selected tile
			case 5:                                                               // Center selected POI
				if (selPoi != null && selPoi.ferineX != null && anchored())
					viewport.centerOn((selPoi.ferineX + 0.5) / (double) cmaps.x, (selPoi.ferineY + 0.5) / (double) cmaps.y);
				break;
			case 8: viewport.centerOnSelection(); break;                          // Center selected live marker
			default: break; // 3 Add Tag / 4 Pin Here / 6 Change Group — write path lands later
		}
	}

	private void setActiveLayer(int layer) {
		if (layer == activeLayer)
			return;
		activeLayer = layer;
		viewport.markViewStale();
		// tilesKey is now stale -> requestTilesIfStale() reloads this layer's tiles next frame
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
		super.mousemove(mc);
	}

	public boolean mouseup(Coord mc, int button) {
		if (rsm) { rsm = false; ui.grabmouse(null); savePrefs(); return (true); }
		if (dragResizer != 0) { dragResizer = 0; ui.grabmouse(null); savePrefs(); return (true); }
		return (super.mouseup(mc, button));
	}

	public boolean mousewheel(Coord mc, int amount) {
		Coord c = xlate(mc, false);
		if (leftExpanded && hit(c, leftX, bodyY, leftW, bodyH)) {
			sidebarScroll = clamp(sidebarScroll + amount * ROW_H, 0, lastMaxScroll);
			return (true);
		}
		// the viewport child handles wheel-zoom over the map via super.mousewheel.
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
