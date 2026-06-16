package haven;

import haven.geoloc.MapLayer;
import haven.geoloc.MapTileImage;
import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;
import haven.geoloc.SessionSummary;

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
	static final int RESIZER_W = 5, CTRL_H = 28, ROW_H = 24;
	static final int INSP_HEADER_H = 60;

	// v3 §2.1 mode rail — Overview stays clean; Marks/Claims/Travel carry the retrieval layer.
	private static final String[] MODES = {"Overview", "Layers", "Marks", "Claims", "Travel", "Sessions", "Conflicts"};
	static final int M_OVERVIEW = 0, M_LAYERS = 1, M_MARKS = 2, M_CLAIMS = 3, M_TRAVEL = 4, M_SESSIONS = 5, M_CONFLICTS = 6;
	private static final String[] LAYER_NAMES = {"Surface", "Cave I", "Cave II", "Cave III", "Cave IV", "Cave V", "Interior", "Non-Surface Unknown"};
	private static final int[] LAYER_IDS = {0, 1, 2, 3, 4, 5, 81, 99};
	private static final String[] DEFAULT_GROUPS = {"Mines", "Caves", "Travel", "Claims", "Resources", "Private", "User Pins"};
	private static final String[] MARK_TAGS = {"private", "export-off", "unresolved", "needs-review", "cave", "surface"};
	// Layer Palette — what renders on the map (handoff §2.1/§5.1); separate from the cave-level layer.
	private static final String[] PALETTE = {"Tiles", "Auto-POIs", "Claims", "Travel", "Pins", "Issues", "Labels"};
	static final int P_TILES = 0, P_AUTOPOI = 1, P_CLAIMS = 2, P_TRAVEL = 3, P_PINS = 4, P_ISSUES = 5, P_LABELS = 6;
	private static final Color GRID = new Color(0xC1, 0x9A, 0x3E, 26);

	// persisted UI state
	private int savedLeftW, savedRightW;
	private boolean leftExpanded = true, rightExpanded = true;
	private int activeMode = M_OVERVIEW;

	// layout (client space)
	private Coord cont;
	private int sidebarScroll = 0, lastMaxScroll = 0;
	private int bodyY, bodyH, leftX, leftW, rightX, rightW, mapX, mapW;
	private int tbX, tbY, tbW, stX, stY, stW;
	private final List<int[]> layerRowHits = new ArrayList<int[]>();    // [layerId, x, y, w, h]
	private final List<int[]> modeHits = new ArrayList<int[]>();        // [modeIdx, x, y, w, h]
	private final List<long[]> sessionRowHits = new ArrayList<long[]>(); // [sessionId, x, y, w, h]

	// map view
	private int activeLayer = MapLayer.SURFACE;
	private double viewCx, viewCy, zoom = 0.6;
	private boolean viewInit = false;
	private String tilesKey = ""; // "G:<layer>" (global) or "S<sid>:<layer>" (browsed session)
	private volatile boolean tilesDirty = false;
	private int tileSize = 100;
	private final Map<Long, BufferedImage> tileImgs = new ConcurrentHashMap<Long, BufferedImage>();
	private final Map<Long, Tex> tileTex = new HashMap<Long, Tex>();
	private final Map<Long, String> tileMnms = new ConcurrentHashMap<Long, String>(); // key -> grid hash, for detailed lookup
	// live grids: detailed server-rendered terrain tiles pulled straight from the minimap's own
	// cache (MiniMap.getViewerGridTex) — same DETAILED source the in-game minimap draws; shared
	// Tex objects, never disposed here. The DB still stores the simplified tiles for fingerprinting.
	private int liveDrawn = 0;
	// map viewport clip rect (client space), set at the top of drawCanvas; every canvas
	// primitive is clamped to this so nothing bleeds across the rest of the game (GOut has no
	// GL scissor — frect/line never clip, and image() only clips to the GOut's own sz).
	private int vx, vy, vw, vh;
	// Screen projection for the OVERLAYS (markers/claims/player/grid) — world grid coord -> client px,
	// aligned with the GL-scaled tile canvas. The TILES themselves are drawn under a single GL
	// translate+scale (like the minimap), so the whole canvas pans/zooms as one surface instead of
	// each tile being repositioned/resized per frame.
	private double tzF, cxsF, cysF;

	// session browsing (Sessions mode) — loaded off the worker thread
	static final class SessionRow {
		final long id; final String title, sub; final int tiles;
		SessionRow(long id, String title, String sub, int tiles) { this.id = id; this.title = title; this.sub = sub; this.tiles = tiles; }
	}
	private volatile List<SessionRow> sessions = new ArrayList<SessionRow>(); // replaced atomically off-thread
	private volatile boolean sessionsLoaded = false, sessionsRequested = false;
	private long browseSessionId = -1;

	// Marks mode (POI browser) — groups-tags handoff §11
	private volatile List<haven.geoloc.PoiSummary> marks = new ArrayList<haven.geoloc.PoiSummary>();
	private volatile boolean marksLoaded = false, marksRequested = false;
	private final java.util.Set<String> groupFilter = new java.util.HashSet<String>();
	private final java.util.Set<String> tagFilter = new java.util.HashSet<String>();
	private haven.geoloc.PoiSummary selPoi;
	private static final class FiltHit { final String kind, slug; final int x, y, w, h;
		FiltHit(String k, String s, int x, int y, int w, int h) { kind = k; slug = s; this.x = x; this.y = y; this.w = w; this.h = h; } }
	private final List<FiltHit> filtHits = new ArrayList<FiltHit>();
	private final List<long[]> markRowHits = new ArrayList<long[]>(); // [poiId, x, y, w, h]

	// on-map Auto-POI/claim/travel markers (corrected handoff §7) — drawn from LIVE gobs, like the
	// minimap highlights, so they work whether or not the session is anchored.
	static final int POI_ICON = 28;
	private static final class GobMarker {
		final long gobId; final haven.geoloc.AutoPoiCatalog.Entry e; final String resname; final int wgx, wgy, sx, sy; final double fwx, fwy;
		GobMarker(long gobId, haven.geoloc.AutoPoiCatalog.Entry e, String resname, double fwx, double fwy, int sx, int sy) {
			this.gobId = gobId; this.e = e; this.resname = resname; this.fwx = fwx; this.fwy = fwy;
			this.wgx = (int) Math.floor(fwx); this.wgy = (int) Math.floor(fwy); this.sx = sx; this.sy = sy;
		}
	}
	private final List<GobMarker> gobMarkers = new ArrayList<GobMarker>();
	private long hoveredGobId = -1, selGobId = -1;
	private GobMarker selGobMarker;
	private boolean selGobAnchored;
	private final List<int[]> claimHits = new ArrayList<int[]>(); // [id, x, y, w, h, tilesW, tilesH]
	private int selClaimId = -1, selClaimTilesW, selClaimTilesH;
	private int markRefreshTick = 0, dbgTick = 0;
	private static final Map<String, Tex> POI_ICONS = new HashMap<String, Tex>();
	private static final Map<String, Tex> GOB_ICONS = new HashMap<String, Tex>(); // gob's own icon, framed, keyed by resname
	// Layer Palette visibility (persisted): Tiles/Auto-POIs/Claims/Travel/Pins/Issues on, Labels off.
	private final boolean[] paletteOn = {true, true, true, true, true, true, false};
	private final List<int[]> paletteHits = new ArrayList<int[]>(); // [paletteIdx, x, y, w, h]

	// selection (right-hand inspector)
	private int selType = 0; // 0 = none, 1 = tile
	private int selFx, selFy, selLayer;
	private boolean selBrowse, selHasTile;
	private final List<int[]> inspHits = new ArrayList<int[]>(); // [actionCode, x, y, w, h]

	// interaction
	private boolean rsm = false, panning = false;
	private Coord rzoff = Coord.z, panLast = Coord.z, panDown = Coord.z;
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

	/** The detailed server-rendered terrain tile for a stored tile if it has loaded, else the flat DB tile. */
	private Tex bestTileTex(long key, Tex flat) {
		Tex det = MiniMap.detailedTexByMnm(tileMnms.get(key));
		return (det != null) ? det : flat;
	}

	/** Project a world grid coord to a client x/y for the screen-space overlays (aligns with the tile canvas). */
	private int prjX(double w) { return ((int) Math.round(cxsF + (w - viewCx) * tzF)); }
	private int prjY(double w) { return ((int) Math.round(cysF + (w - viewCy) * tzF)); }

	/** Blit one grid Tex at world grid cell (cgx,cgy) inside the GL-scaled canvas (logical = tile units). */
	private void blitTileScaled(GOut sg, Tex t, int cgx, int cgy, Coord tc, Coord half) {
		if (t == null)
			return;
		sg.image(t, new Coord(cgx * cmaps.x - tc.x + half.x, cgy * cmaps.y - tc.y + half.y), new Coord(cmaps.x, cmaps.y));
	}

	// ---- regions ----------------------------------------------------------------------

	public void cdraw(GOut g) {
		requestMarksOnce(); // markers must load in every tab (handoff §7.2), not only in Marks mode
		if (++markRefreshTick > 300) { markRefreshTick = 0; marksRequested = false; } // periodic refresh as POIs are detected/anchored
		dbgTick++;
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

	/** Build the kind-tagged row list for a mode (H/KV/NOTE/SEARCH/FILT/LYR/SESS). */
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
			r.add(new String[] {"KV", "Committed tiles", String.valueOf(tileTex.size())});
			r.add(new String[] {"H", "Current Segment"});
			r.add(new String[] {"KV", "Character", chr});
			r.add(new String[] {"KV", "Session", (geo != null && geo.currentMapSessionId() >= 0) ? String.valueOf(geo.currentMapSessionId()) : ""});
			r.add(new String[] {"KV", "Segment", (geo != null && geo.currentSegmentIndex() > 0) ? String.valueOf(geo.currentSegmentIndex()) : ""});
			r.add(new String[] {"KV", "Scope", anchored() ? "Global" : "Local-only"});
			r.add(new String[] {"H", "Quick Counts"});
			r.add(new String[] {"KV", "Live grids", String.valueOf(liveDrawn)});
			r.add(new String[] {"KV", "Sessions", sessionsLoaded ? String.valueOf(sessions.size()) : "-"});
			r.add(new String[] {"H", "Warnings"});
			if (!anchored()) r.add(new String[] {"NOTE", "Local-only: not anchored yet."});
			if (geo != null && geo.currentLayer() == 99) r.add(new String[] {"NOTE", "Non-Surface Unknown (never committed)."});
			if (anchored() && (geo == null || geo.currentLayer() != 99)) r.add(new String[] {"NOTE", "No warnings."});
		} else if (mode == M_LAYERS) {
			r.add(new String[] {"H", "Layers"});
			for (int i = 0; i < LAYER_NAMES.length; i++)
				r.add(new String[] {"LYR", LAYER_NAMES[i], String.valueOf(LAYER_IDS[i]), (LAYER_IDS[i] == activeLayer) ? String.valueOf(tileTex.size()) : ""});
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
		// header: active mode title + collapse handle
		MasterMapTheme.text(g, MODES[activeMode], leftX + 10, bodyY + 9, MasterMapTheme.GOLD);
		MasterMapTheme.wood(g, leftX + leftW - 26, bodyY + 6, 20, 20, "<", false);
		MasterMapTheme.divider(g, leftX + 8, bodyY + 30, leftW - 16);
		// mode rail (vertical list — no abbreviations, no busy all-sections sidebar)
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
		// active-mode content (scrollable, logical clip + clamp)
		drawModeContent(g, leftX, ry + 10, leftW, bodyY + bodyH - (ry + 10) - 6);
		g.chcolor(MasterMapTheme.WOOD_DARK);
		g.frect(new Coord(leftX + leftW - RESIZER_W, bodyY), new Coord(RESIZER_W, bodyH));
		g.chcolor();
	}

	private static final String[] PALETTE_SHORT = {"Tiles", "POIs", "Claims", "Travel", "Pins", "Issues", "Labels"};

	/** Minimal on-map "Show on Map" palette: a compact toggle strip tucked in the canvas corner. */
	private void drawMapPalette(GOut g) {
		paletteHits.clear();
		int rh = 16, pw = 70, x = vx + 6, y = vy + 44; // under the zoom controls, top-left of the canvas
		int ph = PALETTE.length * rh + 6;
		g.chcolor(new Color(0x15, 0x1B, 0x1D, 205));
		cfill(g, x - 4, y - 4, pw, ph);
		g.chcolor(MasterMapTheme.GOLD_DARK);
		cbox(g, x - 4, y - 4, pw, ph);
		g.chcolor();
		for (int i = 0; i < PALETTE.length; i++) {
			int ry = y + i * rh;
			g.chcolor(paletteOn[i] ? MasterMapTheme.GOLD : MasterMapTheme.PANEL_DARK);
			cfill(g, x, ry + 3, 9, 9);
			g.chcolor(MasterMapTheme.GOLD_DARK);
			cbox(g, x, ry + 3, 9, 9);
			g.chcolor();
			MasterMapTheme.text(g, PALETTE_SHORT[i], x + 15, ry + 1, paletteOn[i] ? MasterMapTheme.TEXT : MasterMapTheme.TEXT_MUTED);
			paletteHits.add(new int[] {i, x - 4, ry, pw, rh});
		}
	}

	private String modeBadge(int mode) {
		if (mode == M_LAYERS && !tileTex.isEmpty())
			return (String.valueOf(tileTex.size()));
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
		return (ROW_H); // KV, LYR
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

	// ---- canvas -----------------------------------------------------------------------

	private void drawCanvas(GOut g) {
		MasterMapTheme.frame(g, mapX, bodyY, mapW, bodyH, MasterMapTheme.PANEL_DARK);
		vx = mapX + 4; vy = bodyY + 4; vw = mapW - 8; vh = bodyH - 8;
		requestTilesIfStale();
		if (tilesDirty)
			syncTex();
		if (!viewInit)
			initView();
		boolean anch = anchored();
		boolean browse = browsing();
		double tz = tileSize * zoom;
		cxsF = vx + vw / 2.0; cysF = vy + vh / 2.0; tzF = tz; // screen projection for the overlays
		GOut mg = g.reclip(new Coord(vx, vy), new Coord(vw, vh)); // viewport GOut for marker blits
		boolean haveTiles = !tileTex.isEmpty() || (!browse && liveAvailable());
		// faint grid (only when tiles are large enough to read) — lines fall on tile edges
		if (tz >= 12 && haveTiles) {
			g.chcolor(GRID);
			int fx0 = (int) Math.floor(viewCx - (vw / 2.0) / tz);
			for (int fx = fx0; ; fx++) { int sx = prjX(fx); if (sx > vx + vw) break; cvline(g, sx, vy, vh); }
			int fy0 = (int) Math.floor(viewCy - (vh / 2.0) / tz);
			for (int fy = fy0; ; fy++) { int sy = prjY(fy); if (sy > vy + vh) break; chline(g, vx, sy, vw); }
			g.chcolor();
		}
		// mapped-extent frame (shadow behind tiles)
		int[] ext = (!browse && !tileTex.isEmpty()) ? extentScreen() : null;
		if (ext != null) {
			g.chcolor(new Color(0, 0, 0, 90));
			cfill(g, ext[0] + 3, ext[1] + 3, ext[2], ext[3]);
			g.chcolor();
		}
		int drawn = 0;
		if (paletteOn[P_TILES]) {
			// ---- ONE GL translate+scale for the whole tile canvas: drag = translate, zoom = scale ----
			double scale = Math.max(0.02, tz / (double) cmaps.x); // cmaps logical px -> tz screen px
			double ctx = viewCx * cmaps.x, cty = viewCy * cmaps.y; // view centre in logical (tile) units
			Coord tc = new Coord((int) Math.floor(ctx), (int) Math.floor(cty));
			double fracX = ctx - tc.x, fracY = cty - tc.y;          // sub-tile remainder -> smooth pan
			Coord hsz = new Coord(Math.max(1, (int) Math.round(vw / scale)), Math.max(1, (int) Math.round(vh / scale)));
			Coord half = hsz.div(2);
			GOut sg = mg.reclip(mg.ul.mul((1 - scale) / scale), hsz); // minimap clip trick: logical clip maps to the viewport
			sg.gl.glPushMatrix();
			sg.scale(scale);
			sg.gl.glTranslated(-fracX, -fracY, 0);
			for (Map.Entry<Long, Tex> e : tileTex.entrySet()) {
				long key = e.getKey();
				blitTileScaled(sg, bestTileTex(key, e.getValue()), (int) (key >> 32), (int) key, tc, half);
				drawn++;
			}
			if (!browse) // live grids straight off the minimap (current surroundings)
				drawn += drawLiveGrids(sg, anch, tc, half);
			sg.gl.glPopMatrix();
		}
		if (ext != null && paletteOn[P_TILES]) {
			g.chcolor(MasterMapTheme.GOLD_DARK);
			cbox(g, ext[0] - 1, ext[1] - 1, ext[2] + 2, ext[3] + 2);
			g.chcolor();
		}
		if (paletteOn[P_TILES] && drawn == 0) {
			MasterMapTheme.ctext(g, browse ? "This session has no tiles on this layer." : "No mapped tiles for this view.",
			                     mapX + mapW / 2, bodyY + bodyH / 2 - 8, MasterMapTheme.TEXT_MUTED);
			if (!browse)
				MasterMapTheme.ctext(g, anch ? "Move through the world or switch to a mapped layer."
				                             : "Walk around to map your surroundings.", mapX + mapW / 2, bodyY + bodyH / 2 + 10, MasterMapTheme.TEXT_MUTED);
		}
		// claim extent squares (Claims layer = highlighted extent) — under the markers
		drawClaimExtents(g);
		// Auto-POI / claim / travel markers (handoff §7) — above tiles, below the player marker
		drawPoiOverlay(g, mg);
		// you-are-here (live view only — a browsed session is in its own frame)
		Coord pw = browse ? null : playerWorldGrid();
		if (pw != null) {
			int px = prjX(pw.x + 0.5);
			int py = prjY(pw.y + 0.5);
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
		// minimal on-map "Show on Map" palette (handoff: directly on the map, minimal footprint)
		drawMapPalette(g);
		// single viewport-context chip (top-right) — state lives in toolbar/status
		String lname = MapLayer.name(activeLayer);
		int bw = Text.render(lname).sz().x + 20;
		MasterMapTheme.seal(g, mapX + mapW - 10 - bw, bodyY + 10, bw, 26, lname, activeLayer == 99 ? MasterMapTheme.STATUS_LOCAL : MasterMapTheme.STATUS_OK);
		// plaques
		String posPlaque = browse
			? ("Session #" + browseSessionId + "  |  " + lname)
			: ((anch ? "Global " : "Local ") + (pw == null ? "--, --" : (pw.x + ", " + pw.y)) + "  |  " + lname);
		plaque(g, mapX + 10, bodyY + bodyH - 32, 280, 22, posPlaque);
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

	/** Draw the live minimap grids around the player into the GL-scaled canvas; returns the count drawn. */
	private int drawLiveGrids(GOut sg, boolean anch, Coord tc, Coord half) {
		int n = 0;
		try {
			if (!liveAvailable())
				return (0);
			MiniMap m = ui.slen.mini;
			GeolocManager geo = geoloc();
			Coord pc = m.getPlayerGridCoord();
			if (pc == null)
				return (0);
			int rad = Math.min(64, (int) Math.ceil(Math.max(vw, vh) / (2.0 * Math.max(1.0, tzF))) + 2);
			for (int dy = -rad; dy <= rad; dy++) {
				for (int dx = -rad; dx <= rad; dx++) {
					Coord cg = pc.add(dx, dy);
					Tex t = m.getViewerGridTex(cg); // detailed terrain (flat fallback); shared/cached, do not dispose
					if (t == null)
						continue;
					Coord w = (anch && geo != null) ? geo.sessionTileToFerine(cg) : cg;
					blitTileScaled(sg, t, w.x, w.y, tc, half);
					n++;
				}
			}
		} catch (Throwable t) {
		}
		liveDrawn = n;
		return (n);
	}

	// ---- on-map Auto-POI markers (handoff §7) -----------------------------------------

	/** Cached marker icon for a catalog id: a curated PNG if shipped, else a painted fallback by subsystem. */
	private static Tex iconTexForCatalog(String catalogId, String subsystem) {
		String key = (catalogId != null && !catalogId.isEmpty()) ? catalogId : "pin";
		synchronized (POI_ICONS) {
			Tex t = POI_ICONS.get(key);
			if (t == null) { t = loadPoiIcon(key, subsystem); POI_ICONS.put(key, t); }
			return t;
		}
	}

	private static Tex loadPoiIcon(String key, String subsystem) {
		try {
			java.io.InputStream in = MasterMapWindow.class.getResourceAsStream("/res/gfx/hud/mmap/poi/" + key + ".png");
			if (in != null) {
				try {
					BufferedImage img = ImageIO.read(in);
					if (img != null)
						return new TexI(img);
				} finally {
					in.close();
				}
			}
		} catch (Throwable ignore) {
		}
		return new TexI(makeFallbackMarker(subsystem)); // never blank the map if an asset is missing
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
		return img;
	}

	/** Paint the subsystem-coloured ring + disc that frames a marker (no centre dot — an icon goes there). */
	private static void paintFrame(java.awt.Graphics2D gg, String subsystem) {
		Color fill, ring;
		if (haven.geoloc.AutoPoiCatalog.TRAVEL_NODE.equals(subsystem)) { fill = new Color(0x5A, 0x9B, 0xD6); ring = new Color(0x1B, 0x30, 0x49); }
		else if (haven.geoloc.AutoPoiCatalog.CLAIM_OBJECT.equals(subsystem)) { fill = new Color(0xC2, 0x4B, 0x3F); ring = new Color(0x3A, 0x10, 0x0C); }
		else { fill = MasterMapTheme.GOLD; ring = MasterMapTheme.BROWN; }
		gg.setColor(ring); gg.fillOval(0, 0, POI_ICON - 1, POI_ICON - 1);
		gg.setColor(fill); gg.fillOval(2, 2, POI_ICON - 5, POI_ICON - 5);
		gg.setColor(new Color(0x1A, 0x14, 0x0C, 170)); gg.fillOval(3, 3, POI_ICON - 7, POI_ICON - 7); // dark inner backdrop
	}

	/** The marker icon for a live gob: its OWN in-game resource image scaled into a UI-pack frame (cached by resname). */
	private static Tex gobIconTex(Gob gob, String resname, String catalogId, String subsystem) {
		synchronized (GOB_ICONS) {
			Tex t = GOB_ICONS.get(resname);
			if (t == null) { t = buildGobIcon(gob, catalogId, subsystem); GOB_ICONS.put(resname, t); }
			return t;
		}
	}

	private static Tex buildGobIcon(Gob gob, String catalogId, String subsystem) {
		try {
			Resource res = gob.getres();
			Resource.Image li = (res != null) ? res.layer(Resource.imgc) : null;
			BufferedImage src = (li != null) ? li.img : null;
			if (src == null)
				return iconTexForCatalog(catalogId, subsystem); // no image layer -> framed catalog/fallback icon
			BufferedImage out = new BufferedImage(POI_ICON, POI_ICON, BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D gg = out.createGraphics();
			gg.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			gg.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			paintFrame(gg, subsystem);
			Coord isz = Utils.imgsz(src);
			double s = (POI_ICON - 8.0) / Math.max(1, Math.max(isz.x, isz.y)); // fit inside the ring (leave ~4px frame)
			int iw = Math.max(1, (int) Math.round(isz.x * s)), ih = Math.max(1, (int) Math.round(isz.y * s));
			gg.drawImage(src, (POI_ICON - iw) / 2, (POI_ICON - ih) / 2, iw, ih, null);
			gg.dispose();
			return new TexI(out);
		} catch (Throwable t) {
			return iconTexForCatalog(catalogId, subsystem);
		}
	}

	/** Per-marker class gate: claim objects -> Claims box, travel nodes -> Travel box, else Auto-POIs box. */
	private boolean classVisible(String subsystem) {
		if (haven.geoloc.AutoPoiCatalog.CLAIM_OBJECT.equals(subsystem)) return (paletteOn[P_CLAIMS]);
		if (haven.geoloc.AutoPoiCatalog.TRAVEL_NODE.equals(subsystem)) return (paletteOn[P_TRAVEL]);
		return (paletteOn[P_AUTOPOI]);
	}

	/**
	 * Draw Auto-POI/claim/travel markers from the LIVE object cache, like the minimap highlights:
	 * scan gobs, match the catalog, and place each at its current grid position in the view frame
	 * (Global when anchored, session-grid otherwise). Works with or without an anchor — which is
	 * why markers now appear (the old DB-only path needed a global anchor that most sessions lack).
	 */
	private void drawPoiOverlay(GOut g, GOut mg) {
		gobMarkers.clear();
		if (browsing() || !(paletteOn[P_AUTOPOI] || paletteOn[P_CLAIMS] || paletteOn[P_TRAVEL]))
			return;
		try {
			if (ui == null || ui.sess == null || ui.sess.glob == null)
				return;
			Glob glob = ui.sess.glob;
			GeolocManager geo = geoloc();
			boolean anch = (geo != null) && geo.isAnchored();
			double per = tilesz.x * (double) cmaps.x; // map-units per grid
			java.util.Map<String, Integer> dbg = (haven.geoloc.MapProbeLog.enabled() && dbgTick % 180 == 0) ? new java.util.TreeMap<String, Integer>() : null;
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
					if (e == null)
						continue;
					if (dbg != null) { Integer c = dbg.get(e.catalogId); dbg.put(e.catalogId, (c == null ? 0 : c) + 1); }
					if (!classVisible(e.subsystem))
						continue;
					double gx = rc.x / per, gy = rc.y / per; // session-grid coord (fractional)
					double wx, wy;
					if (anch) {
						Coord cg = new Coord((int) Math.floor(gx), (int) Math.floor(gy));
						Coord fg = geo.sessionTileToFerine(cg);
						wx = fg.x + (gx - cg.x); wy = fg.y + (gy - cg.y);
					} else {
						wx = gx; wy = gy;
					}
					int sx = prjX(wx), sy = prjY(wy);
					if (sx < vx - POI_ICON || sy < vy - POI_ICON || sx > vx + vw + POI_ICON || sy > vy + vh + POI_ICON)
						continue;
					boolean sel = (selType == 3 && selGobId == gob.id);
					boolean hov = (gob.id == hoveredGobId);
					if (sel || hov) {
						g.chcolor(sel ? MasterMapTheme.STATUS_OK : MasterMapTheme.GOLD_TEXT);
						cbox(g, sx - POI_ICON / 2 - 2, sy - POI_ICON / 2 - 2, POI_ICON + 4, POI_ICON + 4);
						g.chcolor();
					}
					mg.aimage(gobIconTex(gob, resname, e.catalogId, e.subsystem), new Coord(sx - vx, sy - vy), new Coord(POI_ICON, POI_ICON), 0.5, 0.5);
					gobMarkers.add(new GobMarker(gob.id, e, resname, wx, wy, sx, sy));
				}
			}
			if (dbg != null)
				haven.geoloc.MapProbeLog.log("mm-markers", "matched=" + dbg + " drawn=" + gobMarkers.size() + " anchored=" + anch);
		} catch (Throwable t) {
		}
	}

	private void selectGobMarker(GobMarker m) {
		selType = 3; selGobId = m.gobId; selGobMarker = m; selGobAnchored = anchored();
		selPoi = null; selClaimId = -1;
	}

	/** Select a claim extent under a map click; returns true if one was hit. */
	private boolean selectClaimAt(Coord c) {
		for (int[] h : claimHits) {
			if (hit(c, h[1], h[2], h[3], h[4])) {
				selType = 4; selClaimId = h[0]; selClaimTilesW = h[5]; selClaimTilesH = h[6];
				selPoi = null; selGobMarker = null;
				return (true);
			}
		}
		return (false);
	}

	/**
	 * Draw a single translucent highlighted rectangle per claim (Claims = extent; the claim object
	 * stays its own marker). Claim overlays are stored PER GRID (and can duplicate on re-send), so a
	 * claim spanning grids would otherwise draw ~10 squares; here every claim-overlay piece of the
	 * same id is merged into one bounding rectangle (a claim is a single rectangle you extend).
	 */
	private void drawClaimExtents(GOut g) {
		claimHits.clear();
		if (browsing() || !paletteOn[P_CLAIMS])
			return;
		try {
			if (ui == null || ui.sess == null || ui.sess.glob == null || ui.sess.glob.map == null)
				return;
			MCache mc = ui.sess.glob.map;
			GeolocManager geo = geoloc();
			boolean anch = (geo != null) && geo.isAnchored();
			// per overlay-id (0,1 personal; 2,3 village) bounding box in GLOBAL tile coords
			int[] mnx = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
			int[] mny = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
			int[] mxx = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
			int[] mxy = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
			boolean[] has = new boolean[4];
			int totalOls = 0, claimOls = 0;
			synchronized (mc.grids) {
				for (Map.Entry<Coord, MCache.Grid> en : mc.grids.entrySet()) {
					Coord base = en.getKey().mul(cmaps);
					MCache.Overlay[] ols;
					try { ols = en.getValue().ols.toArray(new MCache.Overlay[0]); } catch (Throwable t) { continue; }
					for (MCache.Overlay ol : ols) {
						totalOls++;
						int id = olid(ol.mask);
						if (id < 0 || id > 3) // claim overlays only
							continue;
						claimOls++;
						has[id] = true;
						mnx[id] = Math.min(mnx[id], base.x + ol.c1.x);
						mny[id] = Math.min(mny[id], base.y + ol.c1.y);
						mxx[id] = Math.max(mxx[id], base.x + ol.c2.x);
						mxy[id] = Math.max(mxy[id], base.y + ol.c2.y);
					}
				}
			}
			if (haven.geoloc.MapProbeLog.enabled() && dbgTick % 180 == 0)
				haven.geoloc.MapProbeLog.log("mm-claims", "overlays=" + totalOls + " claimPieces=" + claimOls
					+ " personal=" + (has[0] || has[1]) + " village=" + (has[2] || has[3]));
			for (int id = 0; id < 4; id++) {
				if (!has[id])
					continue;
				double[] tl = worldFromGlobalTile(mnx[id], mny[id], anch, geo);
				double[] br = worldFromGlobalTile(mxx[id] + 1, mxy[id] + 1, anch, geo); // claim covers the tile -> +1
				int sx0 = prjX(tl[0]), sy0 = prjY(tl[1]);
				int sx1 = prjX(br[0]), sy1 = prjY(br[1]);
				if (sx1 <= sx0 || sy1 <= sy0)
					continue;
				Color c = (id >= 2) ? new Color(0xC2, 0x4B, 0x3F) : new Color(0xC1, 0x9A, 0x3E); // village red-brown, personal gold
				boolean sel = (selClaimId == id);
				g.chcolor(new Color(c.getRed(), c.getGreen(), c.getBlue(), sel ? 120 : 90)); // less transparent so it's clearly visible
				cfill(g, sx0, sy0, sx1 - sx0, sy1 - sy0);
				g.chcolor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 235));
				cbox(g, sx0, sy0, sx1 - sx0, sy1 - sy0);
				if (sel) cbox(g, sx0 - 1, sy0 - 1, sx1 - sx0 + 2, sy1 - sy0 + 2);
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

	/** Convert a GLOBAL tile coord to a world grid coord (Global frame when anchored, else session grid). */
	private double[] worldFromGlobalTile(int gtx, int gty, boolean anch, GeolocManager geo) {
		int grx = Math.floorDiv(gtx, cmaps.x), gry = Math.floorDiv(gty, cmaps.y);
		int frx = gtx - grx * cmaps.x, fry = gty - gry * cmaps.y;
		Coord fg = (anch && geo != null) ? geo.sessionTileToFerine(new Coord(grx, gry)) : new Coord(grx, gry);
		return (new double[] {fg.x + frx / (double) cmaps.x, fg.y + fry / (double) cmaps.y});
	}

	private int[] extentScreen() {
		if (tileTex.isEmpty())
			return (null);
		int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE;
		for (long key : tileTex.keySet()) {
			int fx = (int) (key >> 32), fy = (int) key;
			minx = Math.min(minx, fx); maxx = Math.max(maxx, fx);
			miny = Math.min(miny, fy); maxy = Math.max(maxy, fy);
		}
		int x = prjX(minx), y = prjY(miny);
		return (new int[] {x, y, prjX(maxx + 1) - x, prjY(maxy + 1) - y});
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
		inspHits.clear();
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
		// header
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		g.chcolor(selHasTile ? MasterMapTheme.STATUS_OK : MasterMapTheme.STATUS_LOCAL);
		g.frect(new Coord(rightX + 16, bodyY + 18), new Coord(22, 22));
		g.chcolor();
		MasterMapTheme.text(g, "Tile", rightX + 52, bodyY + 14, MasterMapTheme.GOLD);
		MasterMapTheme.text(g, selFx + ", " + selFy, rightX + 52, bodyY + 32, MasterMapTheme.TEXT_MUTED);
		MasterMapTheme.divider(g, rightX + 8, bodyY + INSP_HEADER_H, rightW - 16);
		// metadata ledger (handoff §4.1: Label/Group/Tags/Layer/Location/Privacy/Source)
		int x = rightX + 8, w = rightW - 16, y = bodyY + INSP_HEADER_H + 8;
		String frame = selBrowse ? ("Session #" + browseSessionId) : (anchored() ? "Global" : "Local");
		String source = selHasTile ? (selBrowse ? "Session observation" : "Committed global")
		                           : (liveAvailable() ? "Live (uncommitted)" : "Not mapped");
		String[][] kv = {
			{"Label", "(tile)"},
			{"Group", "-"},
			{"Tags", "-"}, // layer is its own field, never a synthetic tag (§14.2)
			{"Layer", MapLayer.name(selLayer)},
			{"Frame", frame},
			{"Location", selFx + ", " + selFy},
			{"Source", source},
		};
		for (String[] row : kv) { ledgerRow(g, x, y, w, row[0], row[1]); y += ROW_H; }
		MasterMapTheme.divider(g, x, y + 4, w);
		y += 12;
		// actions (handoff §4.2) — only the ones meaningful for a raw tile are live yet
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
		GobMarker m = selGobMarker;
		if (m == null) { selType = 0; drawEmptyInspector(g); return; }
		haven.geoloc.AutoPoiCatalog.Entry e = m.e;
		boolean priv = haven.geoloc.AutoPoiCatalog.PRIVATE.equals(e.privacyClass);
		MasterMapTheme.well(g, rightX + 10, bodyY + 12, 34, 34);
		Tex ic = (m.resname != null) ? GOB_ICONS.get(m.resname) : null; // the same framed gob icon shown on the map
		if (ic == null) ic = iconTexForCatalog(e.catalogId, e.subsystem);
		if (ic != null) g.image(ic, new Coord(rightX + 13, bodyY + 15)); // 28px icon centred in the 34px well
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
			{"Location", (selGobAnchored ? "Global " : "Local ") + m.wgx + ", " + m.wgy},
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
				return; // retry next frame until the store is up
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
						sessions = rows; // atomic publish (volatile)
						sessionsLoaded = true;
					} catch (Throwable t) {
					}
				}
			});
		} catch (Throwable t) {
		}
	}

	private void browseSession(long sid) {
		browseSessionId = (sid == browseSessionId) ? -1 : sid; // toggle: click selected row to go back to live
		viewInit = false; // tilesKey is now stale -> requestTilesIfStale() reloads next frame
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
						marks = store.listPois(); // atomic publish (volatile)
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
				selType = 2; selClaimId = -1; selGobMarker = null;
				if (p.ferineX != null && anchored() && !browsing()) { viewCx = p.ferineX + 0.5; viewCy = p.ferineY + 0.5; }
				return;
			}
		}
	}

	// ---- map tiles --------------------------------------------------------------------

	/** True while the user is browsing a historical local session (Sessions mode + a selection). */
	private boolean browsing() {
		return (activeMode == M_SESSIONS && browseSessionId >= 0);
	}

	/** (Re)load canvas tiles whenever the layer or the global-vs-session source changes. */
	/** Current map session id (for loading the local session's tiles when not anchored). */
	private long currentSessionId() {
		try { GeolocManager geo = geoloc(); return (geo != null) ? geo.currentMapSessionId() : -1; } catch (Throwable t) { return (-1); }
	}

	private void requestTilesIfStale() {
		String want;
		if (browsing())
			want = "S" + browseSessionId + ":" + activeLayer;
		else if (anchored())
			want = "G:" + activeLayer;                          // committed global tiles
		else
			want = "L" + currentSessionId() + ":" + activeLayer; // local: this session's observed tiles
		if (want.equals(tilesKey))
			return;
		tilesKey = want;
		viewInit = false; // refit to the new source's extent
		refreshTiles();
	}

	private void refreshTiles() {
		final int layer = activeLayer;
		final boolean browse = browsing();
		final boolean anch = anchored();
		final long sid = browse ? browseSessionId : currentSessionId();
		try {
			if (!MasterMap.instance().available())
				return;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					int R = 1 << 20;
					List<MapTileImage> tiles = (browse || (!anch && sid >= 0))
						? store.loadSessionTilesInRange(sid, layer, -R, -R, R, R) // browsed session, or current session when local
						: store.loadGlobalTilesInRange(layer, -R, -R, R, R);
					tileImgs.clear();
					tileMnms.clear();
					for (MapTileImage t : tiles) {
						try {
							BufferedImage img = ImageIO.read(new ByteArrayInputStream(t.png));
							if (img != null) {
								long key = ((long) t.ferineX << 32) | (t.ferineY & 0xFFFFFFFFL);
								tileImgs.put(key, img);
								if (t.mnm != null && !t.mnm.isEmpty())
									tileMnms.put(key, t.mnm);
							}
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

	/** Default view: fit a browsed session's extent; else centre on the player; else fit committed tiles. */
	private void initView() {
		if (browsing()) {
			if (!tileTex.isEmpty()) { fitTiles(); viewInit = true; }
			return; // wait for the session's tiles to load
		}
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
			for (GobMarker m : gobMarkers) // click an on-map marker -> select it (handoff §7.3)
				if (hit(c, m.sx - POI_ICON / 2, m.sy - POI_ICON / 2, POI_ICON, POI_ICON)) { selectGobMarker(m); return (true); }
			if (hit(c, mapX, bodyY, mapW, bodyH)) { panning = true; panDown = mc; panLast = mc; ui.grabmouse(this); return (true); }
		}
		return (super.mousedown(mc, button));
	}

	private void mapButton(String s) {
		if (s.equals("-")) zoom = clampZoom(zoom / 1.25);
		else if (s.equals("+")) zoom = clampZoom(zoom * 1.25);
		else if (s.equals("Fit")) fitTiles();
		else if (s.equals("Cur")) centerOnPlayer();
	}

	/** Select the tile under a map click (client coords) and populate the inspector. */
	private void selectTile(Coord c) {
		double tz = tileSize * zoom;
		if (tz <= 0)
			return;
		double cxs = vx + vw / 2.0, cys = vy + vh / 2.0;
		selFx = (int) Math.floor(viewCx + (c.x - cxs) / tz);
		selFy = (int) Math.floor(viewCy + (c.y - cys) / tz);
		selLayer = activeLayer;
		selBrowse = browsing();
		selHasTile = tileTex.containsKey(((long) selFx << 32) | (selFy & 0xFFFFFFFFL));
		selType = 1; selClaimId = -1; selGobMarker = null; selPoi = null;
	}

	private void inspAction(int code) {
		switch (code) {
			case 1: selType = 0; selPoi = null; selGobMarker = null; selClaimId = -1; break; // Clear
			case 2: viewCx = selFx + 0.5; viewCy = selFy + 0.5; break;      // Center on selected tile
			case 5:                                                         // Center on selected POI (ferine_x is a tile coord -> grid)
				if (selPoi != null && selPoi.ferineX != null && anchored()) {
					viewCx = (selPoi.ferineX + 0.5) / (double) cmaps.x;
					viewCy = (selPoi.ferineY + 0.5) / (double) cmaps.y;
				}
				break;
			case 8:                                                         // Center exactly on the selected live marker
				if (selGobMarker != null) { viewCx = selGobMarker.fwx; viewCy = selGobMarker.fwy; }
				break;
			default: break; // 3 Add Tag / 4 Pin Here / 6 Change Group — write path lands in a later pass
		}
	}

	private void setActiveLayer(int layer) {
		if (layer == activeLayer)
			return;
		activeLayer = layer;
		viewInit = false;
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
		if (panning) {
			double tz = tileSize * zoom;
			if (tz > 0) { viewCx -= (mc.x - panLast.x) / tz; viewCy -= (mc.y - panLast.y) / tz; }
			panLast = mc;
			return;
		}
		// hover an on-map marker -> ring
		hoveredGobId = -1;
		if (!gobMarkers.isEmpty()) {
			Coord c = xlate(mc, false);
			for (GobMarker m : gobMarkers)
				if (hit(c, m.sx - POI_ICON / 2, m.sy - POI_ICON / 2, POI_ICON, POI_ICON)) { hoveredGobId = m.gobId; break; }
		}
		super.mousemove(mc);
	}

	public boolean mouseup(Coord mc, int button) {
		if (rsm) { rsm = false; ui.grabmouse(null); savePrefs(); return (true); }
		if (dragResizer != 0) { dragResizer = 0; ui.grabmouse(null); savePrefs(); return (true); }
		if (panning) {
			panning = false; ui.grabmouse(null);
			// a press that didn't really drag = a click: select a claim extent, else the tile underneath
			if (Math.abs(mc.x - panDown.x) + Math.abs(mc.y - panDown.y) < 5) {
				Coord c = xlate(mc, false);
				if (!selectClaimAt(c))
					selectTile(c);
			}
			return (true);
		}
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
