package haven;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the set of open game sessions and which one is active. Replaces the old
 * {@code static List<SessionData> sessions} + {@code static int index} that
 * lived in MaidFrame. All access is synchronized, and snapshots are handed out
 * as copies so callers (e.g. the render thread drawing the SessionBar) never
 * iterate a list another session thread is concurrently mutating.
 */
public final class SessionManager {
	private final List<ClientSessionContext> sessions = new ArrayList<ClientSessionContext>();
	private int activeIndex = -1;

	public synchronized ClientSessionContext add(SessionData data) {
		ClientSessionContext ctx = new ClientSessionContext(data);
		sessions.add(ctx);
		activeIndex = sessions.size() - 1;
		return ctx;
	}

	public synchronized ClientSessionContext replace(SessionData oldData, SessionData newData) {
		int i = indexOfData(oldData);
		ClientSessionContext ctx = new ClientSessionContext(newData);
		if (i >= 0) {
			sessions.get(i).endGeoloc(); // close the outgoing character's map session (char switch / relogin)
			sessions.set(i, ctx);
		} else {
			sessions.add(ctx);
			activeIndex = sessions.size() - 1;
		}
		return ctx;
	}

	/** Remove the session whose UI matches, repairing the active index. Returns true if a session was removed. */
	public synchronized boolean removeByUi(UI ui) {
		int i = indexOfUi(ui);
		if (i < 0)
			return false;
		sessions.get(i).endGeoloc();
		sessions.remove(i);
		if (sessions.isEmpty()) {
			activeIndex = -1;
		} else if (activeIndex > i) {
			activeIndex--;                          // the active session shifted down one slot
		} else if (activeIndex >= sessions.size()) {
			activeIndex = sessions.size() - 1;      // removed the last, which was active -> clamp
		}
		// (activeIndex < i: unaffected; activeIndex == i and still in range: now points at the next session)
		return true;
	}

	public synchronized ClientSessionContext active() {
		return (activeIndex >= 0 && activeIndex < sessions.size()) ? sessions.get(activeIndex) : null;
	}

	public synchronized SessionData activeData() {
		ClientSessionContext ctx = active();
		return (ctx == null) ? null : ctx.data();
	}

	public synchronized int activeIndex() {
		return activeIndex;
	}

	public synchronized void setActiveIndex(int i) {
		if (i >= 0 && i < sessions.size())
			activeIndex = i;
	}

	public synchronized ClientSessionContext at(int idx) {
		return (idx >= 0 && idx < sessions.size()) ? sessions.get(idx) : null;
	}

	/** Remove the session at idx, repairing the active index. Returns true if removed. */
	public synchronized boolean removeAt(int idx) {
		if (idx < 0 || idx >= sessions.size())
			return false;
		sessions.get(idx).endGeoloc(); // close the ejected session's map session
		sessions.remove(idx);
		if (sessions.isEmpty())
			activeIndex = -1;
		else if (activeIndex > idx)
			activeIndex--;
		else if (activeIndex >= sessions.size())
			activeIndex = sessions.size() - 1;
		return true;
	}

	public synchronized int count() {
		return sessions.size();
	}

	/** A copy of the live SessionData list — safe to iterate on any thread. */
	public synchronized List<SessionData> snapshotData() {
		List<SessionData> r = new ArrayList<SessionData>(sessions.size());
		for (ClientSessionContext ctx : sessions)
			r.add(ctx.data());
		return r;
	}

	public synchronized List<ClientSessionContext> snapshot() {
		return new ArrayList<ClientSessionContext>(sessions);
	}

	private int indexOfData(SessionData data) {
		for (int i = 0; i < sessions.size(); i++)
			if (sessions.get(i).data() == data)
				return i;
		return -1;
	}

	private int indexOfUi(UI ui) {
		for (int i = 0; i < sessions.size(); i++)
			if (sessions.get(i).ui() == ui)
				return i;
		return -1;
	}
}
