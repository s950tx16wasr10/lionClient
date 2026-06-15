package haven;

import java.awt.Color;

/**
 * Visual theme for the Master Map window (in-game cartographer/ledger handoff §3). The window
 * frame, title plaque, and close button come from the Haven {@link Window} itself (ornate
 * brown/gold + green vellum); these constants + helpers style the regions on top of it as
 * recessed dark-green wells with brown/gold framing and wooden controls — not a grey dashboard.
 */
final class MasterMapTheme {
	static final Color BODY = new Color(0x33, 0x46, 0x38);
	static final Color PANEL = new Color(0x26, 0x33, 0x2D);
	static final Color PANEL_DARK = new Color(0x15, 0x1B, 0x1D);
	static final Color PANEL_ROW = new Color(0x2D, 0x3A, 0x31);
	static final Color PANEL_ROW2 = new Color(0x24, 0x30, 0x2A);

	static final Color GOLD = new Color(0xC1, 0x9A, 0x3E);
	static final Color GOLD_DARK = new Color(0x7A, 0x54, 0x22);
	static final Color GOLD_TEXT = new Color(0xF1, 0xD7, 0x7A);
	static final Color BROWN = new Color(0x4A, 0x2C, 0x16);
	static final Color WOOD = new Color(0x6A, 0x3B, 0x1E);       // darker, less orange (§6.2)
	static final Color WOOD_HI = new Color(0x84, 0x52, 0x2E);    // subtle top highlight
	static final Color WOOD_DARK = new Color(0x4D, 0x2B, 0x16);  // pressed

	static final Color TEXT = new Color(0xE6, 0xE2, 0xC8);
	static final Color TEXT_MUTED = new Color(0xA9, 0xAD, 0x9A);
	static final Color TEXT_DARK = new Color(0x20, 0x18, 0x10);

	static final Color STATUS_LOCAL = new Color(0xD6, 0xA3, 0x3A);
	static final Color STATUS_OK = new Color(0x5F, 0xCB, 0x73);
	static final Color STATUS_PRIVATE = new Color(0xB9, 0x5A, 0x4D);

	private MasterMapTheme() {
	}

	/** A framed region: brown outer border, thin gold highlight line, recessed fill. */
	static void frame(GOut g, int x, int y, int w, int h, Color fill) {
		g.chcolor(fill);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor(BROWN);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor(GOLD_DARK);
		g.rect(new Coord(x + 1, y + 1), new Coord(w - 2, h - 2));
		g.chcolor();
	}

	/** A recessed dark well (map viewport, search/filter inputs). */
	static void well(GOut g, int x, int y, int w, int h) {
		g.chcolor(PANEL_DARK);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor(WOOD_DARK);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor();
	}

	/** A wooden button with gold trim, subtle top highlight, and a darker pressed state. */
	static void wood(GOut g, int x, int y, int w, int h, String text, boolean pressed) {
		g.chcolor(pressed ? WOOD_DARK : WOOD);
		g.frect(new Coord(x, y), new Coord(w, h));
		if (!pressed) {
			g.chcolor(WOOD_HI);
			g.frect(new Coord(x + 1, y + 1), new Coord(w - 2, 2));
		}
		g.chcolor(GOLD_DARK);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor(GOLD_TEXT);
		g.atext(text, new Coord(x + w / 2, y + h / 2), 0.5, 0.5);
		g.chcolor();
	}

	/** A status seal (Local-only / Anchored / Private): dark fill, gold outline, coloured text. */
	static void seal(GOut g, int x, int y, int w, int h, String text, Color textCol) {
		g.chcolor(PANEL_DARK);
		g.frect(new Coord(x, y), new Coord(w, h));
		g.chcolor(GOLD_DARK);
		g.rect(new Coord(x, y), new Coord(w, h));
		g.chcolor(textCol);
		g.frect(new Coord(x + 3, y + 3), new Coord(3, h - 6)); // colour pip
		g.atext(text, new Coord(x + w / 2 + 3, y + h / 2), 0.5, 0.5);
		g.chcolor();
	}

	/** A thin gold divider line. */
	static void divider(GOut g, int x, int y, int w) {
		g.chcolor(GOLD_DARK);
		g.line(new Coord(x, y), new Coord(x + w, y), 1);
		g.chcolor();
	}

	static void text(GOut g, String s, int x, int y, Color c) {
		g.chcolor(c);
		g.text(s, new Coord(x, y));
		g.chcolor();
	}

	static void ctext(GOut g, String s, int cx, int cy, Color c) {
		g.chcolor(c);
		g.atext(s, new Coord(cx, cy), 0.5, 0.5);
		g.chcolor();
	}

	static void rtext(GOut g, String s, int rx, int cy, Color c) {
		g.chcolor(c);
		g.atext(s, new Coord(rx, cy), 1.0, 0.5);
		g.chcolor();
	}
}
