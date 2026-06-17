package haven;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import haven.scripts.MaidScriptManager;
import haven.scripts.ScriptInfo;

/**
 * A script browser listing Groovy (.groovy) and union (.jbot) scripts from the scripts
 * folder. Left-click a row to run it (Groovy via the Maid engine); right-click to stop the
 * running task and rescan. Off by default (Config.scriptBrowser), toggled in
 * Options -&gt; Extra; lifecycle owned by MenuGrid.
 *
 * <p>.jbot scripts run via the bundled Rhino runtime (haven.scripts.JSThread). All
 * references to that runtime are guarded so a missing/!loadable JS engine degrades the
 * browser (Groovy still works) instead of ever crashing the render thread.
 */
public class MaidScriptWnd extends Window {
	private static final int ROWH = 18;
	private List<ScriptInfo> scripts = new ArrayList<ScriptInfo>();

	public MaidScriptWnd(Widget parent) {
		super(new Coord(150, 80), new Coord(210, 300), parent, "Scripts");
		cbtn.visible = false;
		refresh();
	}

	private void refresh() {
		scripts = MaidScriptManager.scan("scripts");
	}

	public void cdraw(GOut g) {
		boolean running = (ui != null) && (ui.maid != null) && ui.maid.isRunning();
		try {
			running = running || haven.scripts.JSThread.anyRunningForUi(ui);
		} catch (Throwable t) {
			// JS runtime not loadable (e.g. rhino.jar absent) — never crash the render thread
		}
		int maxRows = Math.max(1, (asz.y / ROWH) - 1);
		int n = Math.min(scripts.size(), maxRows);
		for (int i = 0; i < n; i++) {
			ScriptInfo s = scripts.get(i);
			g.chcolor((s.type == ScriptInfo.Type.JBOT) ? Color.LIGHT_GRAY : Color.WHITE);
			g.text(s.meta.name + ((s.type == ScriptInfo.Type.JBOT) ? "  [JS]" : ""), new Coord(2, i * ROWH));
		}
		g.chcolor(running ? Color.YELLOW : Color.GRAY);
		g.text(running ? "running (right-click=stop)" : "click=run  right-click=stop/refresh",
				new Coord(2, asz.y - ROWH));
		g.chcolor();
	}

	public boolean mousedown(Coord c, int button) {
		Coord cc = c.sub(atl);
		boolean inContent = (cc.x >= 0) && (cc.y >= 0) && (cc.x < asz.x) && (cc.y < asz.y);
		if (inContent) {
			if (button == 3) {
				if ((ui != null) && (ui.maid != null))
					ui.maid.stopTask();
				try {
					haven.scripts.JSThread.stopForUi(ui);
				} catch (Throwable t) {
				}
				refresh();
				return (true);
			}
			if (button == 1) {
				int idx = cc.y / ROWH;
				if ((idx >= 0) && (idx < scripts.size())) {
					run(scripts.get(idx));
					return (true);
				}
			}
		}
		return (super.mousedown(c, button));
	}

	private void run(ScriptInfo s) {
		if (s.type == ScriptInfo.Type.JBOT) {
			try {
				String src = MaidScriptManager.read(s.file);
				if (src != null)
					new haven.scripts.JSThread(s.baseName(), src, ui).start();
			} catch (Throwable t) {
				if ((ui != null) && (ui.slen != null))
					ui.slen.error("Cannot run .jbot — JS runtime unavailable: " + t);
			}
			return;
		}
		if ((ui != null) && (ui.maid != null))
			ui.maid.doTask(s.baseName());
	}
}
