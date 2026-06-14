package haven;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-session context: the home for everything that belongs to one game session
 * rather than the whole application. It wraps the existing {@link SessionData}
 * (UI, thread, per-session windows) and will, in later stages, also host the
 * per-session pathing and geolocation services so features stop reaching for the
 * global "active" UI.
 */
public final class ClientSessionContext {
	private static final AtomicLong nextId = new AtomicLong(1);

	private final long id;
	private final SessionData data;

	ClientSessionContext(SessionData data) {
		this.id = nextId.getAndIncrement();
		this.data = data;
		UI ui = data.getUI();
		if (ui != null)
			ui.sessionCtx = this;
	}

	public long id() {
		return id;
	}

	public SessionData data() {
		return data;
	}

	public Thread thread() {
		return data.getThread();
	}

	public UI ui() {
		return data.getUI();
	}

	public Maid maid() {
		UI ui = data.getUI();
		return (ui instanceof MaidUI) ? ((MaidUI) ui).maid : null;
	}
}
