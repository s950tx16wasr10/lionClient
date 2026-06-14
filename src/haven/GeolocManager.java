package haven;

import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;
import haven.geoloc.TileFingerprint;
import haven.geoloc.TileFingerprintService;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Per-session bridge between the live client and the persistent master map (revised
 * plan, Phase A). The minimap enqueues observed grids via {@link #observeGrid}; a worker
 * thread fingerprints and persists them. When the existing v1 matcher gets a confident
 * fix, {@link #noteMatch} anchors the player's tile and updates the stitched global map.
 *
 * <p>Every public entry point is exception-safe and does only trivial work on the calling
 * (render) thread — snapshot + enqueue — so it can never disturb rendering or matching.
 * The live v1 geolocation is untouched; this purely records what it sees and resolves.
 */
public final class GeolocManager {
	private final ClientSessionContext ctx;
	private volatile long mapSessionId = -1;
	private boolean started = false;
	private final Set<Long> enqueued = new HashSet<Long>();
	private final Map<Long, MasterMapStore.SavedTile> saved = new HashMap<Long, MasterMapStore.SavedTile>();
	private volatile boolean sessionAnchored = false;
	private volatile int offX, offY;                 // session-grid -> Ferine offset, once anchored
	private static final double DERIVED_CONFIDENCE = 0.7;

	GeolocManager(ClientSessionContext ctx) {
		this.ctx = ctx;
	}

	private static long key(int x, int y) {
		return ((long) x << 32) | (y & 0xFFFFFFFFL);
	}

	/** Worker-thread only: lazily begin a map session once the character is known. */
	private synchronized boolean ensureSession() {
		if (started)
			return mapSessionId >= 0;
		started = true;
		MasterMapStore store = MasterMap.instance().store();
		if (!Config.localMapping || store == null)
			return false;
		try {
			UI ui = ctx.ui();
			String acct = (ui != null && ui.sess != null) ? ui.sess.username : null;
			String chr = (ui != null && ui.sess != null) ? ui.sess.charname : null;
			mapSessionId = store.startSession(acct, chr);
		} catch (Throwable t) {
			mapSessionId = -1;
		}
		return mapSessionId >= 0;
	}

	/** Render-thread entry: enqueue a grid for observation exactly once per session. Fast + safe. */
	public void observeGrid(final String mnm, final Coord cg, final BufferedImage image) {
		try {
			if (!Config.localMapping || image == null || cg == null || !MasterMap.instance().available())
				return;
			final long k = key(cg.x, cg.y);
			synchronized (this) {
				if (enqueued.contains(k))
					return;
				enqueued.add(k);
			}
			final BufferedImage snap = copy(image);
			final int sx = cg.x, sy = cg.y;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					if (!ensureSession())
						return;
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					TileFingerprint fp = TileFingerprintService.fingerprintV2(snap);
					MasterMapStore.SavedTile st = store.saveObservedTile(mapSessionId, mnm, sx, sy, snap, fp);
					synchronized (GeolocManager.this) {
						saved.put(k, st);
					}
					if (sessionAnchored) {   // session already anchored -> place this tile immediately
						int fx = sx + offX, fy = sy + offY;
						store.anchorObservedTile(st.observedId, fx, fy, DERIVED_CONFIDENCE);
						store.upsertGlobalTile(fx, fy, st.imageSha256, DERIVED_CONFIDENCE, mapSessionId);
					}
				}
			});
		} catch (Throwable t) {
			// never disturb rendering
		}
	}

	/** Called when the v1 matcher resolves a confident Ferine coord for the player's current grid. */
	public void noteMatch(final Coord playerCg, final int ferineX, final int ferineY, final double confidence) {
		try {
			if (!Config.localMapping || playerCg == null || !MasterMap.instance().available())
				return;
			final int ax = playerCg.x, ay = playerCg.y;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					if (!ensureSession())
						return;
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					// One confident fix anchors the whole session: session-grid coords are a
					// consistent frame offset from Ferine by a constant (orientation is identity).
					offX = ferineX - ax;
					offY = ferineY - ay;
					sessionAnchored = true;
					Map<Long, MasterMapStore.SavedTile> snapshot;
					synchronized (GeolocManager.this) {
						snapshot = new HashMap<Long, MasterMapStore.SavedTile>(saved);
					}
					for (Map.Entry<Long, MasterMapStore.SavedTile> e : snapshot.entrySet()) {
						long k = e.getKey();
						int sx = (int) (k >> 32), sy = (int) k;
						int fx = sx + offX, fy = sy + offY;
						double conf = (sx == ax && sy == ay) ? confidence : DERIVED_CONFIDENCE;
						store.anchorObservedTile(e.getValue().observedId, fx, fy, conf);
						store.upsertGlobalTile(fx, fy, e.getValue().imageSha256, conf, mapSessionId);
					}
				}
			});
		} catch (Throwable t) {
		}
	}

	/** End the map session (best effort) when the client session goes away. */
	void end() {
		try {
			final long id = mapSessionId;
			if (started && id >= 0 && MasterMap.instance().available())
				MasterMap.instance().submit(new Runnable() {
					public void run() {
						MasterMapStore store = MasterMap.instance().store();
						if (store != null)
							store.endSession(id);
					}
				});
		} catch (Throwable t) {
		}
	}

	private static BufferedImage copy(BufferedImage src) {
		if (src == null)
			return null;
		BufferedImage b = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = b.createGraphics();
		g.drawImage(src, 0, 0, null);
		g.dispose();
		return b;
	}
}
