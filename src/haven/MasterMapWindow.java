package haven;

import java.awt.Color;

/**
 * Master Map window shell (UI layout spec §17) — structured, single-relayout window.
 *
 * <p>Per owner direction the left sidebar is a <b>navigation rail + one active section view</b>
 * (not the spec's stack-everything-and-scroll): a persistent icon rail selects which section's
 * content fills the panel, so collapsing hides the detail panel while the rail keeps navigating.
 * The content area logically clips its rows and clamps scrolling (this fork's {@code GOut.reclip}
 * only offsets the origin — it does not scissor — so out-of-view rows are simply not drawn).
 *
 * <p>Built on the Haven retained-mode {@link Window} (no Swing). Regions are drawn in
 * {@link #cdraw} from rects computed once in {@link #relayout()}; the window is resizable via a
 * bottom-right grip clamped to the minimum; sidebars collapse/resize with persisted state.
 */
public class MasterMapWindow extends Window {
	static final int WINDOW_DEFAULT_W = 1200, WINDOW_DEFAULT_H = 760;
	static final int WINDOW_MIN_W = 860, WINDOW_MIN_H = 540;
	static final int OUTER_PAD = 8;
	static final int TOOLBAR_H = 38, STATUS_H = 24, REGION_GAP = 6;
	static final int LEFT_DEFAULT_W = 272, RIGHT_DEFAULT_W = 336, PANEL_GAP = 6;
	static final int LEFT_MIN_W = 220, LEFT_MAX_W = 360, RIGHT_MIN_W = 280, RIGHT_MAX_W = 440, MAP_MIN_W = 300;
	static final int RAIL_W = 34, RIGHT_COLLAPSED_W = 34, RESIZER_W = 5;
	static final int TB_PAD_X = 8, TB_GAP = 6, TB_BUTTON_H = 26;
	static final int HEADER_H = 34, FILTER_H = 30, ROW_H = 24;
	static final int INSP_HEADER_H = 70, INSP_TABS_H = 28, INSP_ACTION_H = 42;

	// --- theme ---
	private static final Color C_BG = new Color(20, 22, 27, 244);
	private static final Color C_PANEL = new Color(31, 34, 41, 244);
	private static final Color C_RAISE = new Color(44, 48, 57, 255);
	private static final Color C_RAISE2 = new Color(55, 61, 72, 255);
	private static final Color C_BORDER = new Color(58, 64, 75, 255);
	private static final Color C_LINE = new Color(72, 80, 93, 255);
	private static final Color C_TEXT = new Color(228, 231, 237, 255);
	private static final Color C_MUTED = new Color(146, 153, 165, 255);
	private static final Color C_ACCENT = new Color(96, 176, 240, 255);
	private static final Color C_ACCENT_DK = new Color(36, 70, 104, 255);
	private static final Color C_WARN = new Color(240, 186, 96, 255);
	private static final Color C_GOOD = new Color(122, 200, 140, 255);

	private static final String[] SECTIONS = {
		"Map Source", "Current Location", "Sessions & Segments", "Local Islands", "Layers",
		"Manual Pins", "Auto POIs", "Claim Highlights", "Travel Network", "Conflicts"
	};
	private static final String[] ICONS = {"Src", "Loc", "Ses", "Isl", "Lyr", "Pin", "POI", "Clm", "Trv", "Cfl"};
	private static final int RAIL_SLOT_H = 36;

	// persisted state
	private int savedLeftW, savedRightW;
	private boolean leftExpanded = true, rightExpanded = true;
	private int activeSection = 0;

	// live layout state
	private Coord cont;
	private int sidebarScroll = 0, lastMaxScroll = 0;
	private int bodyY, bodyH, leftX, leftW, rightX, rightW, mapX, mapW;
	private int tbX, tbY, tbW, stX, stY, stW;

	// interaction
	private boolean rsm = false;
	private Coord rzoff = Coord.z;
	private int dragResizer = 0, dragStartW = 0;
	private Coord dragStart = Coord.z;

	public MasterMapWindow(Coord c, Widget parent) {
		super(c, new Coord(WINDOW_DEFAULT_W, WINDOW_DEFAULT_H), parent, "Master Map");
		savedLeftW = prefInt("mastermap_left_width", LEFT_DEFAULT_W);
		savedRightW = prefInt("mastermap_right_width", RIGHT_DEFAULT_W);
		leftExpanded = prefBool("mastermap_left_expanded", true);
		rightExpanded = prefBool("mastermap_right_expanded", true);
		activeSection = clamp(prefInt("mastermap_section", 0), 0, SECTIONS.length - 1);
		cont = new Coord(WINDOW_DEFAULT_W, WINDOW_DEFAULT_H);
		applyCont(new Coord(prefInt("mastermap_window_w", WINDOW_DEFAULT_W), prefInt("mastermap_window_h", WINDOW_DEFAULT_H)));
	}

	// ---- layout ----------------------------------------------------------------------

	private static int clamp(int v, int lo, int hi) {
		return (v < lo) ? lo : (v > hi ? hi : v);
	}

	private void applyCont(Coord c) {
		cont = new Coord(Math.max(WINDOW_MIN_W, c.x), Math.max(WINDOW_MIN_H, c.y));
		recalcsz(cont);
		placecbtn();
		relayout();
	}

	private void relayout() {
		int contentX = OUTER_PAD, contentY = OUTER_PAD;
		int contentW = asz.x - OUTER_PAD * 2, contentH = asz.y - OUTER_PAD * 2;
		tbX = contentX; tbY = contentY; tbW = contentW;
		bodyY = tbY + TOOLBAR_H + REGION_GAP;
		bodyH = contentH - TOOLBAR_H - STATUS_H - REGION_GAP * 2;
		stX = contentX; stW = contentW; stY = bodyY + bodyH + REGION_GAP;

		leftW = leftExpanded ? clamp(savedLeftW, LEFT_MIN_W, LEFT_MAX_W) : RAIL_W;
		rightW = rightExpanded ? clamp(savedRightW, RIGHT_MIN_W, RIGHT_MAX_W) : RIGHT_COLLAPSED_W;
		int bodyW = contentW;
		while (bodyW - leftW - rightW - PANEL_GAP * 2 < MAP_MIN_W) {
			if (rightExpanded && rightW > RIGHT_MIN_W) rightW--;
			else if (leftExpanded && leftW > LEFT_MIN_W) leftW--;
			else break;
		}
		leftX = contentX;
		rightX = contentX + bodyW - rightW;
		mapX = leftX + leftW + PANEL_GAP;
		mapW = rightX - PANEL_GAP - mapX;
	}

	// ---- drawing helpers --------------------------------------------------------------

	private void fill(GOut g, int x, int y, int w, int h, Color c) {
		g.chcolor(c);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor();
	}

	private void outline(GOut g, int x, int y, int w, int h, Color c) {
		g.chcolor(c);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor();
	}

	private void label(GOut g, String s, int x, int y, Color c) {
		g.chcolor(c);
		g.text(s, new Coord(x, y));
		g.chcolor();
	}

	private void clabel(GOut g, String s, int cx, int cy, Color c) {
		g.chcolor(c);
		g.atext(s, new Coord(cx, cy), 0.5, 0.5);
		g.chcolor();
	}

	private void rlabel(GOut g, String s, int rx, int cy, Color c) {
		g.chcolor(c);
		g.atext(s, new Coord(rx, cy), 1.0, 0.5);
		g.chcolor();
	}

	private void button(GOut g, int x, int y, int w, int h, String text, Color labelCol) {
		fill(g, x, y, w, h, C_RAISE);
		outline(g, x, y, w, h, C_LINE);
		clabel(g, text, x + w / 2, y + h / 2, labelCol);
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
		fill(g, tbX, tbY, tbW, TOOLBAR_H, C_RAISE);
		fill(g, tbX, tbY, tbW, 2, C_ACCENT);                 // accent strip
		outline(g, tbX, tbY, tbW, TOOLBAR_H, C_BORDER);
		int cy = tbY + (TOOLBAR_H - TB_BUTTON_H) / 2;
		int x = tbX + TB_PAD_X;
		button(g, x, cy, 122, TB_BUTTON_H, "Global  v", C_TEXT); x += 122 + TB_GAP;
		button(g, x, cy, 132, TB_BUTTON_H, "All Layers  v", C_TEXT); x += 132 + TB_GAP;
		// anchor status chip — coloured by state (shell: local-only)
		fill(g, x, cy, 174, TB_BUTTON_H, C_RAISE);
		fill(g, x, cy, 3, TB_BUTTON_H, C_WARN);
		outline(g, x, cy, 174, TB_BUTTON_H, C_LINE);
		clabel(g, "Local-only", x + 87, cy + TB_BUTTON_H / 2, C_WARN);
		x += 174 + TB_GAP;
		int leftEnd = x;
		int[] rw = {68, 74, 112, 72, 28};
		String[] rl = {"Center", "Add Pin", "Manual Anc", "Export", "Set"};
		int rx = tbX + tbW - TB_PAD_X;
		for (int i = rl.length - 1; i >= 0; i--) {
			rx -= rw[i];
			button(g, rx, cy, rw[i], TB_BUTTON_H, rl[i], C_TEXT);
			rx -= TB_GAP;
		}
		int searchW = rx - leftEnd;
		if (searchW >= 120) {
			fill(g, leftEnd, cy, searchW, TB_BUTTON_H, C_BG);
			outline(g, leftEnd, cy, searchW, TB_BUTTON_H, C_LINE);
			label(g, "Search map...", leftEnd + 8, cy + 7, C_MUTED);
		}
	}

	private void drawLeftSidebar(GOut g) {
		fill(g, leftX, bodyY, leftW, bodyH, C_PANEL);
		outline(g, leftX, bodyY, leftW, bodyH, C_BORDER);
		// nav rail (always visible)
		fill(g, leftX, bodyY, RAIL_W, bodyH, C_BG);
		for (int i = 0; i < SECTIONS.length; i++) {
			int sy = bodyY + 4 + i * RAIL_SLOT_H;
			boolean active = (i == activeSection) && leftExpanded;
			if (active) {
				fill(g, leftX, sy, RAIL_W, RAIL_SLOT_H - 2, C_ACCENT_DK);
				fill(g, leftX, sy, 3, RAIL_SLOT_H - 2, C_ACCENT);
			}
			clabel(g, ICONS[i], leftX + RAIL_W / 2 + 1, sy + (RAIL_SLOT_H - 2) / 2, active ? C_TEXT : C_MUTED);
		}
		if (!leftExpanded)
			return;

		int cx = leftX + RAIL_W, cw = leftW - RAIL_W;
		// content header (active section title + collapse)
		fill(g, cx, bodyY, cw, HEADER_H, C_RAISE);
		fill(g, cx, bodyY, 3, HEADER_H, C_ACCENT);
		label(g, SECTIONS[activeSection], cx + 10, bodyY + 10, C_TEXT);
		button(g, cx + cw - 26, bodyY + 6, 20, 20, "<", C_TEXT);
		// filter
		int fy = bodyY + HEADER_H + 4;
		fill(g, cx + 6, fy, cw - 12, 22, C_BG);
		outline(g, cx + 6, fy, cw - 12, 22, C_LINE);
		label(g, "Filter...", cx + 12, fy + 5, C_MUTED);
		// scroll body — active section rows, logically clipped + scroll-clamped
		int bx = cx + 6, by = bodyY + HEADER_H + FILTER_H, bw = cw - 12;
		int bh = bodyH - HEADER_H - FILTER_H - 6;
		int n = sampleRows(activeSection);
		int total = n * ROW_H;
		lastMaxScroll = Math.max(0, total - bh);
		sidebarScroll = clamp(sidebarScroll, 0, lastMaxScroll);
		for (int r = 0; r < n; r++) {
			int ry = by + r * ROW_H - sidebarScroll;
			if (ry + ROW_H <= by || ry >= by + bh)
				continue; // out of view — not drawn (logical clip)
			fill(g, bx, ry, bw, ROW_H - 1, (r % 2 == 0) ? C_PANEL : C_RAISE);
			label(g, sampleRowLabel(activeSection, r), bx + 10, ry + 6, C_TEXT);
			rlabel(g, "0", bx + bw - 8, ry + ROW_H / 2, C_MUTED);
		}
		// scrollbar hint
		if (lastMaxScroll > 0) {
			int trackH = bh, thumbH = Math.max(24, (int) ((long) bh * bh / total));
			int thumbY = by + (int) ((long) (bh - thumbH) * sidebarScroll / lastMaxScroll);
			fill(g, cx + cw - 4, by, 3, trackH, C_BG);
			fill(g, cx + cw - 4, thumbY, 3, thumbH, C_LINE);
		}
		// resizer handle at the sidebar's outer edge
		fill(g, leftX + leftW - RESIZER_W, bodyY, RESIZER_W, bodyH, C_BORDER);
	}

	private int sampleRows(int section) {
		String s = SECTIONS[section];
		if (s.equals("Layers")) return 7;
		if (s.equals("Current Location")) return 5;
		if (s.equals("Map Source")) return 4;
		if (s.equals("Auto POIs")) return 6;
		if (s.equals("Claim Highlights")) return 7;
		if (s.equals("Travel Network")) return 7;
		if (s.equals("Conflicts")) return 5;
		return 3;
	}

	private String sampleRowLabel(int section, int r) {
		String s = SECTIONS[section];
		if (s.equals("Layers")) {
			String[] l = {"Surface", "Cave Level 1", "Cave Level 2", "Cave Level 3", "Cave Level 4", "Cave Level 5", "Cave Unknown"};
			return l[Math.min(r, l.length - 1)];
		}
		if (s.equals("Map Source")) {
			String[] l = {"Ferine raster background", "User mapped tiles", "Current segment overlay", "Conflict overlay"};
			return l[Math.min(r, l.length - 1)];
		}
		if (s.equals("Auto POIs")) {
			String[] l = {"Mines & Caves", "Travel Nodes", "Utilities", "Signs/Text", "Private-sensitive", "Stale/Missing"};
			return l[Math.min(r, l.length - 1)];
		}
		return "(row " + (r + 1) + ")";
	}

	private void drawCanvas(GOut g) {
		fill(g, mapX, bodyY, mapW, bodyH, C_BG);
		outline(g, mapX, bodyY, mapW, bodyH, C_BORDER);
		clabel(g, "No map data for this view.", mapX + mapW / 2, bodyY + bodyH / 2, C_MUTED);
		String[] mc = {"-", "+", "Fit", "Cur"};
		int mxx = mapX + 8;
		for (String s : mc) {
			button(g, mxx, bodyY + 8, 28, 24, s, C_TEXT);
			mxx += 28 + 4;
		}
		int bx = mapX + mapW - 8;
		String[] bd = {"Surface", "Global", "Local-only"};
		Color[] bc = {C_GOOD, C_ACCENT, C_WARN};
		for (int i = bd.length - 1; i >= 0; i--) {
			int bw = Text.render(bd[i]).sz().x + 18;
			bx -= bw;
			fill(g, bx, bodyY + 8, bw, 22, C_RAISE);
			outline(g, bx, bodyY + 8, bw, 22, C_LINE);
			clabel(g, bd[i], bx + bw / 2, bodyY + 19, bc[i]);
			bx -= 6;
		}
		panel(g, mapX + 8, bodyY + bodyH - 28, 260, 22, "Ferine -,- | Surface");
		panel(g, mapX + mapW - 118, bodyY + bodyH - 28, 110, 22, "Zoom 100%");
	}

	private void panel(GOut g, int x, int y, int w, int h, String text) {
		fill(g, x, y, w, h, C_RAISE);
		outline(g, x, y, w, h, C_LINE);
		label(g, text, x + 8, y + 5, C_TEXT);
	}

	private void drawInspector(GOut g) {
		fill(g, rightX, bodyY, rightW, bodyH, C_PANEL);
		outline(g, rightX, bodyY, rightW, bodyH, C_BORDER);
		if (!rightExpanded) {
			button(g, rightX + 6, bodyY + 6, 22, 22, "I", C_TEXT);
			return;
		}
		fill(g, rightX, bodyY, rightW, INSP_HEADER_H, C_RAISE);
		fill(g, rightX, bodyY, 3, INSP_HEADER_H, C_ACCENT);
		fill(g, rightX + 10, bodyY + 12, 32, 32, C_BG);
		outline(g, rightX + 10, bodyY + 12, 32, 32, C_LINE);
		label(g, "No Selection", rightX + 50, bodyY + 12, C_TEXT);
		label(g, "Nothing selected", rightX + 50, bodyY + 30, C_MUTED);
		button(g, rightX + rightW - 26, bodyY + 6, 20, 20, ">", C_TEXT);
		int tabsY = bodyY + INSP_HEADER_H;
		fill(g, rightX, tabsY, rightW, INSP_TABS_H, C_PANEL);
		g.chcolor(C_BORDER);
		g.line(new Coord(rightX, tabsY + INSP_TABS_H), new Coord(rightX + rightW, tabsY + INSP_TABS_H), 1);
		g.chcolor();
		int scrollH = bodyH - INSP_HEADER_H - INSP_TABS_H - INSP_ACTION_H;
		clabel(g, "Select a tile, POI, claim,", rightX + rightW / 2, tabsY + INSP_TABS_H + scrollH / 2 - 8, C_MUTED);
		clabel(g, "or segment on the map.", rightX + rightW / 2, tabsY + INSP_TABS_H + scrollH / 2 + 8, C_MUTED);
		int actY = bodyY + bodyH - INSP_ACTION_H;
		fill(g, rightX, actY, rightW, INSP_ACTION_H, C_RAISE);
		button(g, rightX + rightW - 8 - 96, actY + 8, 96, TB_BUTTON_H, "Inspect", C_TEXT);
		fill(g, rightX, bodyY, RESIZER_W, bodyH, C_BORDER); // resizer handle
	}

	private void drawStatusBar(GOut g) {
		fill(g, stX, stY, stW, STATUS_H, C_RAISE);
		outline(g, stX, stY, stW, STATUS_H, C_BORDER);
		int leftZ = (int) (stW * 0.45);
		label(g, "Hover a target...", stX + 8, stY + 5, C_TEXT);
		label(g, "DB idle", stX + leftZ + 8, stY + 5, C_MUTED);
		rlabel(g, "Local-only | Surface", stX + stW - 8, stY + STATUS_H / 2, C_WARN);
	}

	private void drawResizeGrip(GOut g) {
		g.chcolor(C_LINE);
		int x = asz.x - 4, y = asz.y - 4;
		for (int i = 0; i < 3; i++)
			g.line(new Coord(x - i * 4, y), new Coord(x, y - i * 4), 1);
		g.chcolor();
	}

	// ---- interaction -----------------------------------------------------------------

	public boolean mousedown(Coord mc, int button) {
		if (!folded && button == 1 && mc.x >= sz.x - 14 && mc.y >= sz.y - 14) {
			parent.setfocus(this);
			raise();
			rsm = true;
			rzoff = mc;
			ui.grabmouse(this);
			return (true);
		}
		Coord c = xlate(mc, false);
		if (button == 1) {
			// nav rail: select a section (expand if collapsed)
			for (int i = 0; i < SECTIONS.length; i++) {
				int sy = bodyY + 4 + i * RAIL_SLOT_H;
				if (hit(c, leftX, sy, RAIL_W, RAIL_SLOT_H - 2)) {
					activeSection = i;
					if (!leftExpanded) { leftExpanded = true; }
					sidebarScroll = 0;
					relayout();
					savePrefs();
					return (true);
				}
			}
			int cx = leftX + RAIL_W, cw = leftW - RAIL_W;
			if (leftExpanded && hit(c, cx + cw - 26, bodyY + 6, 20, 20)) { toggleLeft(); return (true); }
			if (rightExpanded && hit(c, rightX + rightW - 26, bodyY + 6, 20, 20)) { toggleRight(); return (true); }
			if (!rightExpanded && hit(c, rightX, bodyY, RIGHT_COLLAPSED_W, bodyH)) { toggleRight(); return (true); }
			if (leftExpanded && hit(c, leftX + leftW - RESIZER_W, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 1; dragStartW = savedLeftW; dragStart = c; ui.grabmouse(this); return (true);
			}
			if (rightExpanded && hit(c, rightX, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 2; dragStartW = savedRightW; dragStart = c; ui.grabmouse(this); return (true);
			}
		}
		return (super.mousedown(mc, button));
	}

	private static boolean hit(Coord c, int x, int y, int w, int h) {
		return c.x >= x && c.x < x + w && c.y >= y && c.y < y + h;
	}

	public void mousemove(Coord mc) {
		if (rsm) {
			applyCont(cont.add(mc.sub(rzoff)));
			rzoff = mc;
			return;
		}
		if (dragResizer != 0) {
			Coord c = xlate(mc, false);
			int delta = c.x - dragStart.x;
			if (dragResizer == 1)
				savedLeftW = clamp(dragStartW + delta, LEFT_MIN_W, LEFT_MAX_W);
			else
				savedRightW = clamp(dragStartW - delta, RIGHT_MIN_W, RIGHT_MAX_W);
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
