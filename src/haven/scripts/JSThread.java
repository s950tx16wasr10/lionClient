package haven.scripts;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.ScriptableObject;

/**
 * Runs a union (.jbot) JavaScript via Mozilla Rhino — a modernized port of union's
 * JSThread. The context is interruptible (instruction-observed stop, no Thread.stop), runs
 * in interpreter mode, exposes the {@link JSHaven} adapter as global functions, and
 * evaluates the script source.
 */
public class JSThread extends Thread {
	public static final List<JSThread> running = new CopyOnWriteArrayList<JSThread>();
	private final String scriptName;
	private final String source;
	volatile boolean stop = false;

	public JSThread(String scriptName, String source) {
		super("jsbot-" + scriptName);
		this.scriptName = scriptName;
		this.source = source;
		setDaemon(true);
	}

	public void requestStop() {
		stop = true;
		interrupt();
	}

	public static void stopAll() {
		for (JSThread t : running)
			t.requestStop();
	}

	public static boolean anyRunning() {
		return !running.isEmpty();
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
			JSHaven.report("Script '" + scriptName + "' error: " + t);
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
