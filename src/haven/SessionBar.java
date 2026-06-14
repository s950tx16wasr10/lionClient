package haven;

import java.awt.Color;
import java.util.List;

public class SessionBar extends WindowTrans {
	public final static int ID = 1000;
	public static Coord initPos = new Coord(340, 10);
	private final static Tex bg = Resource.loadtex("gfx/hud/bgtex");
	private static final Coord unborder = new Coord(2, 2);
	private static final Coord dasz = new Coord(74, 74);
	private Color color = Color.WHITE;
	private static final Coord avasz = new Coord(40, 40);
	private static final int BORDER = 5;
	private static final int LEFT_OFFSET = 25;
	private static final Text.Foundry nfnd = new Text.Foundry("SansSerif", 10);

	static {
		Widget.addtype("sessionbar", new WidgetFactory() {
			public Widget create(Coord c, Widget parent, Object[] args) {
				return (new SessionBar(c, parent));
			}
		});
	}

	public SessionBar(Coord c, Widget parent) {
		super(c, new Coord(LEFT_OFFSET + avasz.x + 2 * BORDER, 25), parent, null);
		cbtn.visible = false;
		fbtn.c = new Coord(0, 1);
		fbtn.show();
		mrgn = new Coord(0, 0);
	}

	public void draw(GOut g) {
		if (!Config.showSessionBar)
			return;
		super.draw(g);

		if (folded)
			return;

		recalcsz(null);

		List<SessionData> sess = MaidFrame.getSessionList();
		for (int i = 0; i < sess.size(); i++)
			drawAvatar(g, i, sess.get(i));
		drawAddButton(g, sess.size());
		drawGrip(g);
	}

	// Drag handle stacked directly below the fold button, same x and width so the
	// two line up cleanly — grab here to move the bar.
	private void drawGrip(GOut g) {
		int gx = fbtn.c.x + 1;              // nudged 1px right of the fold button
		int gw = fbtn.sz.x;                 // same width as the fold button
		int gy = fbtn.c.y + fbtn.sz.y + 2;  // directly below it
		int gh = 12;
		g.chcolor(50, 50, 50, 170);
		g.frect(new Coord(gx, gy), new Coord(gw, gh));
		g.chcolor(195, 195, 195, 255);
		for (int i = 0; i < 3; i++)
			g.frect(new Coord(gx + 2, gy + 3 + i * 4), new Coord(gw - 4, 2));
		g.chcolor();
	}

	// "+" button after the last avatar: opens a new login session (another account).
	private void drawAddButton(GOut g, int count) {
		int x = LEFT_OFFSET + count * (avasz.x + 2 * BORDER);
		g.chcolor(color);
		Window.wbox.draw(g, Coord.z.add(x, 0), avasz.add(Window.wbox.bisz()).add(unborder.mul(2).inv()));
		g.chcolor(40, 40, 40, 200);
		g.frect(Coord.z.add(x + BORDER, BORDER), avasz);
		g.chcolor(Color.GREEN);
		int cx = x + BORDER + avasz.x / 2;
		int cy = BORDER + avasz.y / 2;
		g.frect(new Coord(cx - 9, cy - 2), new Coord(18, 4));
		g.frect(new Coord(cx - 2, cy - 9), new Coord(4, 18));
		g.chcolor();
	}

	private void drawAvatar(GOut g, int index, SessionData sess) {
		UI ui = sess.getUI();
		if (ui == null)
			return;

		Tex at = sess.getAvatar();

		int avoffset = LEFT_OFFSET + index * (avasz.x + 2 * BORDER);

		// display empty box for login screen
		if (at == null) {
			g.chcolor(color);
			Window.wbox.draw(g, Coord.z.add(avoffset, 0), avasz.add(Window.wbox.bisz()).add(unborder.mul(2).inv()));
			g.image(bg, Coord.z.add(avoffset + BORDER, BORDER), avasz);

			if (MaidFrame.getCurrentSession() == sess) {
				g.chcolor(Color.RED);
				g.rect(Coord.z.add(avoffset + BORDER + 1, BORDER + 1), avasz);
			}

			g.chcolor();
			return;
		}

		GOut g2 = g.reclip(Window.wbox.tloff().add(unborder.inv()).add(avoffset, 0), avasz);
		// g2.image(Equipory.bg, new Coord(Equipory.bg.sz().x / 2 - asz.x / 2,
		// 20).inv().add(off));
		int yo = (20 * avasz.y) / dasz.y;
		Coord tsz = new Coord((at.sz().x * avasz.x) / dasz.x, (at.sz().y * avasz.y) / dasz.y);
		g2.image(bg, new Coord(tsz.x / 2 - avasz.x / 2, yo).inv(), tsz);
		g2.image(at, new Coord(tsz.x / 2 - avasz.x / 2, yo).inv(), tsz);

		if (MaidFrame.getCurrentSession() == sess) {
			g2.chcolor(Color.RED);
			g2.rect(new Coord(1, 1), avasz);
		}

		g.chcolor(color);

		Window.wbox.draw(g, Coord.z.add(avoffset, 0), avasz.add(Window.wbox.bisz()).add(unborder.mul(2).inv()));
		g.chcolor();
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
		if (sender == cbtn)
			ui.destroy(this);
		if (sender == fbtn)
			super.wdgmsg(sender, msg, args);
	}

	private int getClickedAvatarIndex(int x) {
		int index = (x - LEFT_OFFSET) / (2 * BORDER + avasz.x);

		if (x <= LEFT_OFFSET || index >= MaidFrame.getSessionList().size())
			return -1;

		return index;
	}

	private boolean isAddButton(int x) {
		if (x <= LEFT_OFFSET)
			return false;
		int index = (x - LEFT_OFFSET) / (2 * BORDER + avasz.x);
		return index == MaidFrame.getSessionCount();
	}

	@Override
	protected void recalcsz(Coord max) {
		if (!Config.showSessionBar) {
			wsz.x = wsz.y = 0;
		} else if (folded) {
			wsz.x = 15;
			wsz.y = 15;
		} else {
			// one extra slot for the "+" (add account) button
			wsz.x = LEFT_OFFSET + (avasz.x + 2 * BORDER) * (MaidFrame.getSessionCount() + 1);
			wsz.y = avasz.y + 2 * BORDER;
		}
		sz = asz = wsz;
	}

	@Override
	public boolean mousedown(Coord c, int button) {
		if (!Config.showSessionBar)
			return (false);
		int i = getClickedAvatarIndex(c.x);
		if (button == 1 && isAddButton(c.x)) {
			MaidFrame.newLoginSession();
		} else if (button == 1 && i >= 0) {
			MaidFrame.switchToSession(i);
		} else if (button == 3 && i >= 0) {
			MaidFrame.closeSession(i);
		} else {
			super.mousedown(c, button);
		}

		return (true);
	}

	@Override
	public void mousemove(Coord c) {
		if (dm) {
			this.c = this.c.add(c.add(doff.inv()));
			List<SessionData> sesList = MaidFrame.getSessionList();
			for (SessionData s : sesList) {
				if (s != null && s.sb != null)
					s.sb.c = this.c;
			}
		} else {
			super.mousemove(c);
		}
	}

	@Override
	public Object tooltip(Coord c, boolean again) {
		if (!Config.showSessionBar)
			return (null);
		if (isAddButton(c.x))
			return RichText.render("$col[120,255,120]{Add account}\n$col[170,170,170]{Click to open another login}", 0).tex();

		int i = getClickedAvatarIndex(c.x);
		if (i < 0)
			return RichText.render("$col[170,170,170]{Drag the grip to move this bar}", 0).tex();

		List<SessionData> sess = MaidFrame.getSessionList();
		UI ui = sess.get(i).getUI();
		StringBuilder tt = new StringBuilder();
		if (ui != null && ui.sess != null) {
			String cn = clean(ui.sess.charname);
			String un = clean(ui.sess.username);
			if (cn.length() > 0)
				tt.append("$col[120,255,120]{").append(cn).append("}\n");
			if (un.length() > 0)
				tt.append("$col[150,150,255]{").append(un).append("}\n");
		} else {
			tt.append("$col[200,200,200]{(login screen)}\n");
		}
		tt.append("$col[170,170,170]{Left-click: switch to this session}\n");
		tt.append("$col[170,170,170]{Right-click: close (logout)}");
		return RichText.render(tt.toString(), 0).tex();
	}

	private static String clean(String s) {
		return (s == null) ? "" : s.replaceAll("[${}]", "");
	}
}
