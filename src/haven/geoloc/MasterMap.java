package haven.geoloc;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Process-wide owner of the persistent master map: one SQLite store plus a single
 * background worker thread. Observation hashing and ALL database I/O run on the worker
 * — never on the render thread. The store itself is opened lazily on the worker the
 * first time it is needed, so even opening the database file can't stall a frame.
 *
 * <p>If the store can't be opened the master map is marked failed/unavailable and the
 * client carries on unaffected (live geolocation does not depend on it).
 */
public final class MasterMap {
	private static MasterMap instance;

	private final ExecutorService worker;
	private MasterMapStore store;
	private boolean storeTried = false;
	private volatile boolean failed = false;

	private MasterMap() {
		worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
			public Thread newThread(Runnable r) {
				Thread t = new Thread(r, "master-map-worker");
				t.setDaemon(true);
				return t;
			}
		});
	}

	public static synchronized MasterMap instance() {
		if (instance == null)
			instance = new MasterMap();
		return instance;
	}

	/** False once the store has failed to open. Cheap to call from the render thread. */
	public boolean available() {
		return !failed;
	}

	/** Worker-thread only: lazily open the store. Returns null if it is unavailable. */
	public synchronized MasterMapStore store() {
		if (!storeTried) {
			storeTried = true;
			try {
				store = new SQLiteMasterMapStore();
			} catch (Throwable e) {
				failed = true;
				System.err.println("[geoloc] master map disabled: " + e);
			}
		}
		return failed ? null : store;
	}

	/** Run a task on the worker thread, swallowing any error so it can't crash callers. */
	public void submit(final Runnable task) {
		if (failed)
			return;
		try {
			worker.submit(new Runnable() {
				public void run() {
					try {
						task.run();
					} catch (Throwable t) {
						// best effort; never propagate
					}
				}
			});
		} catch (Throwable t) {
			// executor rejected (e.g. shut down) — ignore
		}
	}
}
