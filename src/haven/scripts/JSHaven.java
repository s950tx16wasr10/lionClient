package haven.scripts;

import org.mozilla.javascript.ScriptableObject;

import haven.UI;

/**
 * Modernized union {@code JSHaven} adapter: the game API exposed to .jbot scripts, mapped
 * onto LionClient. Methods are bound as global JS functions (matching union's unqualified
 * calling convention) and reach the active session via {@link UI#instance}.
 *
 * <p>This is a STARTER subset of union's ~50-method surface (print/console, sleep, action,
 * chat, character, stop). The remaining methods are ported iteratively as scripts need
 * them; each maps to a Lion-native call rather than union's client internals.
 */
public final class JSHaven {
	private JSHaven() {
	}

	private static final String[] GLOBALS = { "jPrint", "jToConsole", "jInGamePrint", "jSleep", "jSendAction",
			"jSendChat", "jChar", "jStop" };

	/** Bind the API's static methods into a script scope as global functions. */
	static void install(ScriptableObject scope) {
		scope.defineFunctionProperties(GLOBALS, JSHaven.class, ScriptableObject.DONTENUM);
	}

	private static UI ui() {
		return UI.instance;
	}

	static void report(String msg) {
		UI u = ui();
		if ((u != null) && (u.cons != null))
			u.cons.out.println(msg);
		else
			System.out.println(msg);
	}

	// --- API exposed to scripts (union-compatible names) ---

	public static void jPrint(String str) {
		report(str);
	}

	public static void jToConsole(String str) {
		report(str);
	}

	public static void jInGamePrint(String message) {
		UI u = ui();
		if ((u != null) && (u.slen != null))
			u.slen.error(message);
		else
			report(message);
	}

	public static boolean jSleep(int timeout) {
		try {
			Thread.sleep(timeout);
			return true;
		} catch (InterruptedException e) {
			return false;
		}
	}

	public static void jSendAction(String name) {
		UI u = ui();
		if ((u != null) && (u.mnu != null))
			u.mnu.wdgmsg("act", name);
	}

	public static boolean jSendChat(String message) {
		UI u = ui();
		if ((u != null) && (u.chat != null) && (u.chat.getawnd() != null)) {
			u.chat.getawnd().wdgmsg("msg", message);
			return true;
		}
		return false;
	}

	public static String jChar() {
		UI u = ui();
		return ((u != null) && (u.sess != null)) ? u.sess.charname : null;
	}

	public static void jStop() {
		JSThread.stopAll();
	}
}
