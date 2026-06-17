package haven;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import haven.overview.OverviewEntry;
import haven.overview.OverviewModel;
import haven.overview.OverviewSort;

/**
 * A small dockable window listing nearby human players, refreshed on a timer (not every
 * frame). Left-click a row to issue a normal map click at that player (walk/interact);
 * right-click cycles the sort mode. Off by default ({@link Config#overview}); created and
 * visibility-gated by {@link MenuGrid}, toggled in Options -&gt; Extra.
 */
public class OverviewWnd extends Window {
	private static final int ROWH = 18;
	private static final long REFRESH_MS = 400;
	private List<OverviewEntry> arranged = new ArrayList<OverviewEntry>();
	private long lastRefresh = 0;

	public OverviewWnd(Widget parent) {
		super(new Coord(120, 60), new Coord(150, 300), parent, "Overview");
		cbtn.visible = false; // lifecycle is owned by the options toggle, not a close button
	}

	private OverviewSort sort() {
		OverviewSort[] v = OverviewSort.values();
		int i = Config.overviewSort;
		return ((i >= 0) && (i < v.length)) ? v[i] : OverviewSort.CLOSEST;
	}

	private List<OverviewEntry> snapshot() {
		List<OverviewEntry> list = new ArrayList<OverviewEntry>();
		if ((ui == null) || (ui.sess == null) || (ui.mainview == null))
			return list;
		Glob glob = ui.sess.glob;
		int self = ui.mainview.playergob;
		Gob plg = (self >= 0) ? glob.oc.getgob(self) : null;
		Coord pc = (plg != null) ? plg.getc() : null;
		synchronized (glob.oc) {
			for (Gob g : glob.oc) {
				if (g.id == self)
					continue;
				if (!g.isHuman())
					continue;
				KinInfo ki = g.getattr(KinInfo.class);
				boolean known = (ki != null) && (ki.name != null) && !ki.name.isEmpty();
				int group = (ki != null) ? ki.group : -1;
				boolean hostile = (group == 2);
				Coord gc = g.getc();
				int dist = ((pc != null) && (gc != null)) ? (int) (pc.dist(gc) / 11) : 0;
				list.add(new OverviewEntry(g.id, known ? ki.name : null, known, hostile, group, dist, gc));
			}
		}
		return list;
	}

	private void refresh() {
		arranged = OverviewModel.arrange(snapshot(), sort(), Config.overviewHostileOnly, Config.overviewShowUnknown);
	}

	public void cdraw(GOut g) {
		long now = System.currentTimeMillis();
		if ((now - lastRefresh) > REFRESH_MS) {
			lastRefresh = now;
			refresh();
		}
		List<OverviewEntry> rows = arranged;
		int maxRows = Math.max(1, asz.y / ROWH);
		int n = Math.min(rows.size(), maxRows);
		for (int i = 0; i < n; i++) {
			OverviewEntry e = rows.get(i);
			Color col = ((e.kinGroup >= 0) && (e.kinGroup < BuddyWnd.gc.length)) ? BuddyWnd.gc[e.kinGroup]
					: Color.LIGHT_GRAY;
			int y = i * ROWH;
			g.chcolor(col);
			g.text(e.label(), new Coord(2, y));
			g.atext(Integer.toString(e.distanceTiles), new Coord(asz.x - 2, y), 1.0, 0.0);
		}
		g.chcolor();
	}

	public boolean mousedown(Coord c, int button) {
		Coord cc = c.sub(atl);
		boolean inContent = (cc.x >= 0) && (cc.y >= 0) && (cc.x < asz.x) && (cc.y < asz.y);
		if (inContent) {
			if (button == 3) { // right-click cycles the sort mode
				Config.overviewSort = (Config.overviewSort + 1) % OverviewSort.values().length;
				Config.saveOptions();
				refresh();
				return (true);
			}
			if (button == 1) {
				int idx = cc.y / ROWH;
				if ((idx >= 0) && (idx < arranged.size())) {
					clickRow(arranged.get(idx), button);
					return (true);
				}
			}
		}
		return (super.mousedown(c, button));
	}

	private void clickRow(OverviewEntry e, int button) {
		if ((ui == null) || (ui.sess == null) || (ui.mainview == null))
			return;
		Gob g = ui.sess.glob.oc.getgob(e.gobId); // re-resolve; despawn-safe
		if (g == null)
			return;
		Coord gc = g.getc();
		if (gc == null)
			return;
		ui.mainview.wdgmsg("click", gc, gc, button, 0, g.id, gc);
	}
}
