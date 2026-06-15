package haven;

import java.awt.Color;

/**
 * Master Map window — first implementation slice (UI layout spec §17): the structured window
 * SHELL with exact alignment, not feature functionality. Five regions (toolbar, left sidebar,
 * center canvas, right inspector, bottom status bar) laid out by a single {@link #relayout()}
 * pass over the client area, with collapsible/resizable sidebars and a resizable window.
 *
 * <p>Built on the Haven retained-mode {@link Window} (spec §1.1: no Swing/AWT layout). Regions are
 * drawn deterministically in {@link #cdraw} from rects computed in {@code relayout()} (one layout
 * pass, no ad-hoc coordinates, §3.2/§3.3); the data layers and the per-region child-widget tree
 * land in the next slice once alignment is confirmed. Hit-testing converts mouse coords to client
 * space via {@code xlate(c, false)}.
 */
public class MasterMapWindow extends Window {
	// §1.2/§1.3 window geometry (client-area sizes)
	static final int WINDOW_DEFAULT_W = 1200, WINDOW_DEFAULT_H = 760;
	static final int WINDOW_MIN_W = 860, WINDOW_MIN_H = 540;
	static final int OUTER_PAD = 8;
	// §1.6 fixed vertical heights
	static final int TOOLBAR_H = 38, STATUS_H = 24, REGION_GAP = 6;
	// §2 horizontal body
	static final int LEFT_DEFAULT_W = 272, RIGHT_DEFAULT_W = 336, PANEL_GAP = 6;
	static final int LEFT_MIN_W = 220, LEFT_MAX_W = 360, RIGHT_MIN_W = 280, RIGHT_MAX_W = 440, MAP_MIN_W = 300;
	static final int LEFT_COLLAPSED_W = 34, RIGHT_COLLAPSED_W = 34, RESIZER_W = 5;
	// §4 toolbar
	static final int TB_PAD_X = 8, TB_GAP = 6, TB_BUTTON_H = 26;
	// §5 left sidebar
	static final int LS_HEADER_H = 32, LS_FILTER_H = 30, LS_FOOTER_H = 28;
	static final int SECTION_GAP = 6, SECTION_HEADER_H = 26, SECTION_ROW_H = 24;
	// §7 inspector
	static final int INSP_HEADER_H = 70, INSP_TABS_H = 28, INSP_ACTION_H = 42;

	private static final Color C_PANEL = new Color(28, 30, 34, 235);
	private static final Color C_REGION = new Color(40, 43, 48, 235);
	private static final Color C_BORDER = new Color(90, 96, 104, 255);
	private static final Color C_CTRL = new Color(60, 64, 70, 255);
	private static final Color C_CTRL_BD = new Color(110, 118, 128, 255);
	private static final Color C_TEXT = new Color(220, 224, 230, 255);
	private static final Color C_MUTED = new Color(150, 156, 164, 255);
	private static final Color C_WARN = new Color(235, 185, 110, 255);

	private static final String[] SECTIONS = {
		"Map Source", "Current Location", "Sessions & Segments", "Local Islands", "Layers",
		"Manual Pins", "Auto POIs", "Claim Highlights", "Travel Network", "Conflicts", "Debug"
	};

	// persisted state
	private int savedLeftW, savedRightW;
	private boolean leftExpanded = true, rightExpanded = true;
	private final boolean[] sectionOpen = new boolean[SECTIONS.length];

	// live layout state
	private Coord cont;                 // current client-area size (spec's "window inner size")
	private int sidebarScroll = 0;
	private int bodyY, bodyH, leftX, leftW, rightX, rightW, mapX, mapW; // region rects (client space)
	private int tbX, tbY, tbW, stX, stY, stW;

	// interaction
	private boolean rsm = false;        // window resize-drag
	private Coord rzoff = Coord.z;
	private int dragResizer = 0;        // 1 = left resizer, 2 = right resizer
	private int dragStartW = 0;
	private Coord dragStart = Coord.z;

	public MasterMapWindow(Coord c, Widget parent) {
		super(c, new Coord(WINDOW_DEFAULT_W, WINDOW_DEFAULT_H), parent, "Master Map");
		savedLeftW = prefInt("mastermap_left_width", LEFT_DEFAULT_W);
		savedRightW = prefInt("mastermap_right_width", RIGHT_DEFAULT_W);
		leftExpanded = prefBool("mastermap_left_expanded", true);
		rightExpanded = prefBool("mastermap_right_expanded", true);
		for (int i = 0; i < sectionOpen.length; i++)
			sectionOpen[i] = true;
		cont = new Coord(WINDOW_DEFAULT_W, WINDOW_DEFAULT_H);
		applyCont(new Coord(prefInt("mastermap_window_w", WINDOW_DEFAULT_W), prefInt("mastermap_window_h", WINDOW_DEFAULT_H)));
	}

	// ---- layout ----------------------------------------------------------------------

	private static int clamp(int v, int lo, int hi) {
		return (v < lo) ? lo : (v > hi ? hi : v);
	}

	private void applyCont(Coord c) {
		cont = new Coord(Math.max(WINDOW_MIN_W, c.x), Math.max(WINDOW_MIN_H, c.y));
		recalcsz(cont);   // wrap the window decoration around the requested client size
		placecbtn();
		relayout();
	}

	/** The single layout pass (spec §3.2): compute every region rect from the client area. */
	private void relayout() {
		int innerW = asz.x, innerH = asz.y;
		int contentX = OUTER_PAD, contentY = OUTER_PAD;
		int contentW = innerW - OUTER_PAD * 2, contentH = innerH - OUTER_PAD * 2;

		// vertical: toolbar / body / status (§1.6)
		tbX = contentX; tbY = contentY; tbW = contentW;
		bodyY = tbY + TOOLBAR_H + REGION_GAP;
		bodyH = contentH - TOOLBAR_H - STATUS_H - REGION_GAP * 2;
		stX = contentX; stW = contentW; stY = bodyY + bodyH + REGION_GAP;

		// horizontal body: left / map / right (§2.4/§2.5)
		leftW = leftExpanded ? clamp(savedLeftW, LEFT_MIN_W, LEFT_MAX_W) : LEFT_COLLAPSED_W;
		rightW = rightExpanded ? clamp(savedRightW, RIGHT_MIN_W, RIGHT_MAX_W) : RIGHT_COLLAPSED_W;
		int bodyW = contentW;
		while (bodyW - leftW - rightW - PANEL_GAP * 2 < MAP_MIN_W) { // keep map >= MAP_MIN_W (§2.4)
			if (rightExpanded && rightW > RIGHT_MIN_W) rightW--;
			else if (leftExpanded && leftW > LEFT_MIN_W) leftW--;
			else break;
		}
		leftX = contentX;
		rightX = contentX + bodyW - rightW;
		mapX = leftX + leftW + PANEL_GAP;
		mapW = rightX - PANEL_GAP - mapX;
	}

	// ---- drawing (cdraw's GOut origin is the client top-left) -------------------------

	public void cdraw(GOut g) {
		drawToolbar(g);
		drawLeftSidebar(g);
		drawCanvas(g);
		drawInspector(g);
		drawStatusBar(g);
		drawResizeGrip(g);
	}

	private void region(GOut g, int x, int y, int w, int h, Color fill) {
		g.chcolor(fill);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor(C_BORDER);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor();
	}

	private void chip(GOut g, int x, int y, int w, int h, String label, Color bd, Color labelCol) {
		g.chcolor(C_CTRL);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor(bd);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor(labelCol);
		g.atext(label, new Coord(x + w / 2, y + h / 2), 0.5, 0.5);
		g.chcolor();
	}

	private void drawToolbar(GOut g) {
		region(g, tbX, tbY, tbW, TOOLBAR_H, C_REGION);
		int cy = tbY + (TOOLBAR_H - TB_BUTTON_H) / 2;
		int x = tbX + TB_PAD_X;
		chip(g, x, cy, 122, TB_BUTTON_H, "Global  v", C_CTRL_BD, C_TEXT); x += 122 + TB_GAP;
		chip(g, x, cy, 132, TB_BUTTON_H, "All Layers  v", C_CTRL_BD, C_TEXT); x += 132 + TB_GAP;
		chip(g, x, cy, 174, TB_BUTTON_H, "Local-only", C_WARN, C_WARN); x += 174 + TB_GAP;
		int leftEnd = x;
		int[] rw = {68, 74, 112, 72, 28};
		String[] rl = {"Center", "Add Pin", "Manual Anc", "Export", "Set"};
		int rx = tbX + tbW - TB_PAD_X;
		for (int i = rl.length - 1; i >= 0; i--) {
			rx -= rw[i];
			chip(g, rx, cy, rw[i], TB_BUTTON_H, rl[i], C_CTRL_BD, C_TEXT);
			rx -= TB_GAP;
		}
		int searchW = rx - leftEnd; // a TB_GAP already sits between this and the right cluster
		if (searchW >= 120) {
			g.chcolor(C_PANEL);
			g.frect(new Coord(leftEnd, cy), new Coord(searchW, TB_BUTTON_H));
			g.chcolor(C_CTRL_BD);
			g.rect(new Coord(leftEnd, cy), new Coord(searchW, TB_BUTTON_H));
			g.chcolor(C_MUTED);
			g.text("Search map...", new Coord(leftEnd + 8, cy + 7));
			g.chcolor();
		}
	}

	private void drawLeftSidebar(GOut g) {
		region(g, leftX, bodyY, leftW, bodyH, C_PANEL);
		if (!leftExpanded) {
			String[] ic = {"L", "S", "I", "P", "C", "T"};
			for (int i = 0; i < ic.length; i++) {
				int sy = bodyY + 6 + i * 34;
				g.chcolor(C_CTRL);
				g.frect(new Coord(leftX + 6, sy), new Coord(22, 22));
				g.chcolor(C_TEXT);
				g.atext(ic[i], new Coord(leftX + 17, sy + 11), 0.5, 0.5);
			}
			g.chcolor();
			return;
		}
		g.chcolor(C_TEXT);
		g.text("Map Layers", new Coord(leftX + 8, bodyY + 9));
		collapseBtn(g, leftX + leftW - 28, bodyY + 5, "<");
		int fy = bodyY + LS_HEADER_H + 4;
		g.chcolor(C_PANEL);
		g.frect(new Coord(leftX + 6, fy), new Coord(leftW - 12, 22));
		g.chcolor(C_CTRL_BD);
		g.rect(new Coord(leftX + 6, fy), new Coord(leftW - 12, 22));
		g.chcolor(C_MUTED);
		g.text("Filter layers, pins, POIs...", new Coord(leftX + 12, fy + 5));
		g.chcolor();

		int scrollY = bodyY + LS_HEADER_H + LS_FILTER_H;
		int scrollH = bodyH - LS_HEADER_H - LS_FILTER_H - LS_FOOTER_H;
		GOut sg = g.reclip(new Coord(leftX, scrollY), new Coord(leftW, scrollH));
		int sectionX = 6, sectionW = leftW - 12;
		int y = -sidebarScroll;
		for (int i = 0; i < SECTIONS.length; i++) {
			if (SECTIONS[i].equals("Debug"))
				continue; // §6.1 debug section only in debug mode
			sg.chcolor(C_REGION);
			sg.frect(new Coord(sectionX, y), new Coord(sectionW, SECTION_HEADER_H));
			sg.chcolor(C_TEXT);
			sg.text(sectionOpen[i] ? "v" : ">", new Coord(sectionX + 6, y + 7));
			sg.text(SECTIONS[i], new Coord(sectionX + 22, y + 7));
			sg.chcolor(C_MUTED);
			sg.atext("0", new Coord(sectionX + sectionW - 8, y + 13), 1.0, 0.5);
			sg.chcolor();
			y += SECTION_HEADER_H;
			if (sectionOpen[i]) {
				int rows = sampleRows(i);
				for (int r = 0; r < rows; r++) {
					sg.chcolor((r % 2 == 0) ? C_PANEL : C_REGION);
					sg.frect(new Coord(sectionX, y), new Coord(sectionW, SECTION_ROW_H));
					sg.chcolor(C_MUTED);
					sg.text(sampleRowLabel(i, r), new Coord(sectionX + 32, y + 6));
					sg.chcolor();
					y += SECTION_ROW_H;
				}
			}
			y += SECTION_GAP;
		}
		int fyy = bodyY + bodyH - LS_FOOTER_H;
		g.chcolor(C_REGION);
		g.frect(new Coord(leftX, fyy), new Coord(leftW, LS_FOOTER_H));
		g.chcolor(C_MUTED);
		g.text("DB idle", new Coord(leftX + 8, fyy + 7));
		g.chcolor(C_BORDER);
		g.frect(new Coord(leftX + leftW - RESIZER_W, bodyY), new Coord(RESIZER_W, bodyH)); // resizer handle
		g.chcolor();
	}

	private int sampleRows(int section) {
		String s = SECTIONS[section];
		if (s.equals("Layers")) return 7;
		if (s.equals("Current Location")) return 5;
		if (s.equals("Map Source")) return 4;
		return 2;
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
		return "(row " + (r + 1) + ")";
	}

	private void drawCanvas(GOut g) {
		region(g, mapX, bodyY, mapW, bodyH, new Color(18, 20, 23, 235));
		GOut cg = g.reclip(new Coord(mapX, bodyY), new Coord(mapW, bodyH));
		cg.chcolor(C_MUTED);
		cg.atext("No map data for this view.", new Coord(mapW / 2, bodyH / 2), 0.5, 0.5); // §8.8
		cg.chcolor();
		String[] mc = {"-", "+", "Fit", "Cur"};
		int mxx = mapX + 8;
		for (String s : mc) {
			chip(g, mxx, bodyY + 8, 28, 24, s, C_CTRL_BD, C_TEXT);
			mxx += 28 + 4;
		}
		int bx = mapX + mapW - 8;
		String[] bd = {"Surface", "Global", "Local-only"};
		for (int i = bd.length - 1; i >= 0; i--) {
			int bw = Text.render(bd[i]).sz().x + 16;
			bx -= bw;
			chip(g, bx, bodyY + 8, bw, 22, bd[i], C_CTRL_BD, C_TEXT);
			bx -= 6;
		}
		panel(g, mapX + 8, bodyY + bodyH - 28, 260, 22, "Ferine -,- | Surface");     // §8.6
		panel(g, mapX + mapW - 118, bodyY + bodyH - 28, 110, 22, "Zoom 100%");        // §8.7
	}

	private void panel(GOut g, int x, int y, int w, int h, String text) {
		g.chcolor(C_PANEL);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor(C_CTRL_BD);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor(C_TEXT);
		g.text(text, new Coord(x + 8, y + 5));
		g.chcolor();
	}

	private void drawInspector(GOut g) {
		region(g, rightX, bodyY, rightW, bodyH, C_PANEL);
		if (!rightExpanded) {
			g.chcolor(C_CTRL);
			g.frect(new Coord(rightX + 6, bodyY + 6), new Coord(22, 22));
			g.chcolor(C_TEXT);
			g.atext("I", new Coord(rightX + 17, bodyY + 17), 0.5, 0.5);
			g.chcolor();
			return;
		}
		g.chcolor(C_REGION);
		g.frect(new Coord(rightX, bodyY), new Coord(rightW, INSP_HEADER_H)); // header (§7.3)
		g.chcolor(C_CTRL);
		g.frect(new Coord(rightX + 8, bodyY + 10), new Coord(32, 32));
		g.chcolor(C_TEXT);
		g.text("No Selection", new Coord(rightX + 48, bodyY + 8));
		g.chcolor(C_MUTED);
		g.text("Nothing selected", new Coord(rightX + 48, bodyY + 28));
		collapseBtn(g, rightX + rightW - 28, bodyY + 5, ">");
		int tabsY = bodyY + INSP_HEADER_H;
		g.chcolor(C_PANEL);
		g.frect(new Coord(rightX, tabsY), new Coord(rightW, INSP_TABS_H)); // tab strip (§7.4)
		g.chcolor(C_BORDER);
		g.line(new Coord(rightX, tabsY + INSP_TABS_H), new Coord(rightX + rightW, tabsY + INSP_TABS_H), 1);
		int scrollY = tabsY + INSP_TABS_H;
		int scrollH = bodyH - INSP_HEADER_H - INSP_TABS_H - INSP_ACTION_H;
		GOut sg = g.reclip(new Coord(rightX, scrollY), new Coord(rightW, scrollH));
		sg.chcolor(C_MUTED);
		sg.atext("Select a tile, POI, claim,", new Coord(rightW / 2, scrollH / 2 - 8), 0.5, 0.5);
		sg.atext("or segment on the map.", new Coord(rightW / 2, scrollH / 2 + 8), 0.5, 0.5);
		sg.chcolor();
		int actY = bodyY + bodyH - INSP_ACTION_H;
		g.chcolor(C_REGION);
		g.frect(new Coord(rightX, actY), new Coord(rightW, INSP_ACTION_H)); // action bar (§7.7)
		chip(g, rightX + rightW - 8 - 96, actY + 8, 96, TB_BUTTON_H, "Inspect", C_CTRL_BD, C_TEXT);
		g.chcolor(C_BORDER);
		g.frect(new Coord(rightX, bodyY), new Coord(RESIZER_W, bodyH)); // resizer handle
		g.chcolor();
	}

	private void drawStatusBar(GOut g) {
		region(g, stX, stY, stW, STATUS_H, C_REGION);
		int leftZ = (int) (stW * 0.45);
		g.chcolor(C_TEXT);
		g.text("Hover a target...", new Coord(stX + 8, stY + 5));
		g.chcolor(C_MUTED);
		g.text("DB idle", new Coord(stX + leftZ + 8, stY + 5));
		g.atext("Local-only | Surface", new Coord(stX + stW - 8, stY + STATUS_H / 2), 1.0, 0.5);
		g.chcolor();
	}

	private void collapseBtn(GOut g, int x, int y, String arrow) {
		g.chcolor(C_CTRL);
		g.frect(new Coord(x, y), new Coord(22, 22));
		g.chcolor(C_CTRL_BD);
		g.rect(new Coord(x, y), new Coord(22, 22));
		g.chcolor(C_TEXT);
		g.atext(arrow, new Coord(x + 11, y + 11), 0.5, 0.5);
		g.chcolor();
	}

	private void drawResizeGrip(GOut g) {
		g.chcolor(C_CTRL_BD);
		int x = asz.x - 4, y = asz.y - 4;
		for (int i = 0; i < 3; i++)
			g.line(new Coord(x - i * 4, y), new Coord(x, y - i * 4), 1);
		g.chcolor();
	}

	// ---- interaction -----------------------------------------------------------------

	public boolean mousedown(Coord mc, int button) {
		if (!folded && button == 1 && mc.x >= sz.x - 14 && mc.y >= sz.y - 14) { // window resize grip
			parent.setfocus(this);
			raise();
			rsm = true;
			rzoff = mc;
			ui.grabmouse(this);
			return (true);
		}
		Coord c = xlate(mc, false); // -> client space
		if (button == 1) {
			if (leftExpanded && hit(c, leftX + leftW - 28, bodyY + 5, 22, 22)) { toggleLeft(); return (true); }
			if (!leftExpanded && hit(c, leftX, bodyY, LEFT_COLLAPSED_W, bodyH)) { toggleLeft(); return (true); }
			if (rightExpanded && hit(c, rightX + rightW - 28, bodyY + 5, 22, 22)) { toggleRight(); return (true); }
			if (!rightExpanded && hit(c, rightX, bodyY, RIGHT_COLLAPSED_W, bodyH)) { toggleRight(); return (true); }
			if (leftExpanded && hit(c, leftX + leftW - RESIZER_W, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 1; dragStartW = savedLeftW; dragStart = c; ui.grabmouse(this); return (true);
			}
			if (rightExpanded && hit(c, rightX, bodyY, RESIZER_W, bodyH)) {
				dragResizer = 2; dragStartW = savedRightW; dragStart = c; ui.grabmouse(this); return (true);
			}
			if (leftExpanded) {
				int sec = sectionHeaderAt(c);
				if (sec >= 0) { sectionOpen[sec] = !sectionOpen[sec]; return (true); }
			}
		}
		return (super.mousedown(mc, button));
	}

	private int sectionHeaderAt(Coord c) {
		int scrollY = bodyY + LS_HEADER_H + LS_FILTER_H;
		int scrollH = bodyH - LS_HEADER_H - LS_FILTER_H - LS_FOOTER_H;
		if (!hit(c, leftX, scrollY, leftW, scrollH))
			return (-1);
		int sectionX = leftX + 6, sectionW = leftW - 12;
		int y = scrollY - sidebarScroll;
		for (int i = 0; i < SECTIONS.length; i++) {
			if (SECTIONS[i].equals("Debug"))
				continue;
			if (hit(c, sectionX, y, sectionW, SECTION_HEADER_H))
				return (i);
			y += SECTION_HEADER_H;
			if (sectionOpen[i])
				y += sampleRows(i) * SECTION_ROW_H;
			y += SECTION_GAP;
		}
		return (-1);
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
		if (rsm) {
			rsm = false;
			ui.grabmouse(null);
			savePrefs();
			return (true);
		}
		if (dragResizer != 0) {
			dragResizer = 0;
			ui.grabmouse(null);
			savePrefs();
			return (true);
		}
		return (super.mouseup(mc, button));
	}

	public boolean mousewheel(Coord mc, int amount) {
		Coord c = xlate(mc, false);
		if (leftExpanded && hit(c, leftX, bodyY, leftW, bodyH)) {
			sidebarScroll = Math.max(0, sidebarScroll + amount * 24);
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

	// ---- pref helpers (Utils only has String getpref/setpref) -------------------------

	private static int prefInt(String k, int def) {
		try {
			return Integer.parseInt(Utils.getpref(k, String.valueOf(def)));
		} catch (Exception e) {
			return def;
		}
	}

	private static boolean prefBool(String k, boolean def) {
		return Boolean.parseBoolean(Utils.getpref(k, String.valueOf(def)));
	}

	private static void putInt(String k, int v) {
		Utils.setpref(k, String.valueOf(v));
	}

	private static void putBool(String k, boolean v) {
		Utils.setpref(k, String.valueOf(v));
	}
}
