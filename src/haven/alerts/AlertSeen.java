package haven.alerts;

import java.util.HashSet;
import java.util.Set;

/** Pure once-per-(gob,type) alert suppression set (no UI dependencies). */
public final class AlertSeen {
	private final Set<Long> seen = new HashSet<Long>();

	private static long key(int gobId, AlertType t) {
		return (((long) gobId) << 8) | (t.ordinal() & 0xff);
	}

	/** True the first time this (gob, type) is seen; false on every repeat until {@link #clear}. */
	public synchronized boolean firstTime(int gobId, AlertType t) {
		return seen.add(key(gobId, t));
	}

	/** Forget all of a gob's alerts (called on despawn when sound-memo is off). */
	public synchronized void forget(int gobId) {
		for (AlertType t : AlertType.values())
			seen.remove(key(gobId, t));
	}

	public synchronized void clear() {
		seen.clear();
	}

	public synchronized int size() {
		return seen.size();
	}
}
