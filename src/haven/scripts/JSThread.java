package haven.scripts;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.ScriptableObject;

import haven.UI;

/**
 * Runs a union (.jbot) JavaScript via Mozilla Rhino — a modernized port of union's
 * JSThread. The context is interruptible (instruction-observed stop, no Thread.stop), runs
 * in interpreter mode, exposes the {@link JSHaven} adapter as global functions, and
 * evaluates the script source.
 *
 * <p><b>Session isolation:</b> each thread is bound to the {@link UI} (session) it was
 * started in. {@link JSHaven} resolves the session from the <i>running thread</i>, not the
 * globally-active UI, so a script always acts on its own session even after the user
 * switches the active session or opens another client. Stop/running queries are per-session.
 */
public class JSThread extends Thread {
	private static final List<JSThread> running = new CopyOnWriteArrayList<JSThread>();
	public final UI ui;
	private final String scriptName;
	private final String source;
	volatile boolean stop = false;

	public JSThread(String scriptName, String source, UI ui) {
		super("jsbot-" + scriptName);
		this.scriptName = scriptName;
		this.source = source;
		this.ui = ui;
		setDaemon(true);
	}

	public void requestStop() {
		stop = true;
		interrupt();
	}

	/** Stop only scripts started in the given session. */
	public static void stopForUi(UI ui) {
		for (JSThread t : running)
			if (t.ui == ui)
				t.requestStop();
	}

	/** Whether any script is running in the given session. */
	public static boolean anyRunningForUi(UI ui) {
		for (JSThread t : running)
			if (t.ui == ui)
				return (true);
		return (false);
	}

	public void run() {
		running.add(this);
		Context cx = FACTORY.enterContext();
		try {
			cx.setOptimizationLevel(-1); // interpreter mode: required for instruction observation
			cx.setInstructionObserverThreshold(10000);
			ScriptableObject scope = cx.initStandardObjects();
			JSHaven.install(scope);
			cx.evaluateString(scope, source, scriptName, 1, null);
		} catch (StopException e) {
			// stopped on request
		} catch (Throwable t) {
			JSHaven.report(ui, "Script '" + scriptName + "' error: " + t);
		} finally {
			Context.exit();
			running.remove(this);
		}
	}

	static final ContextFactory FACTORY = new ContextFactory() {
		protected void observeInstructionCount(Context cx, int instructionCount) {
			Thread t = Thread.currentThread();
			if ((t instanceof JSThread) && ((JSThread) t).stop)
				throw new StopException();
		}
	};

	static final class StopException extends RuntimeException {
		private static final long serialVersionUID = 1L;
	}
}
