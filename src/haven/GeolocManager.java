package haven;

import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;
import haven.geoloc.PermanentTerrainFingerprint;
import haven.geoloc.TileFingerprintService;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Per-session bridge between the live client and the persistent master map (revised
 * basemap-optional plan, Phase A). The minimap enqueues observed grids via
 * {@link #observeGrid}; a worker thread fingerprints (permanent water terrain) and stores
 * them as local observations. When the v1 matcher gets a confident fix, {@link #noteMatch}
 * records an anchor candidate, marks the session anchored, and backfills every observed
 * tile into the global map via the store's non-destructive revision/conflict commit.
 *
 * <p>Every public entry point is exception-safe and does only trivial work on the calling
 * (render) thread — snapshot + enqueue — so it cannot disturb rendering or matching. The
 * live v1 geolocation is untouched. Only water is used (geoloc.dat is water-only); cliffs
 * are deferred to the basemap era.
 */
public final class GeolocManager {
	private static final double DERIVED_CONFIDENCE = 0.7;

	private final ClientSessionContext ctx;
	private volatile long mapSessionId = -1;
	private boolean started = false;

	private volatile boolean sessionAnchored = false;
	private volatile int offX, offY;                 // session-grid -> Ferine offset, once anchored

	private final Set<Long> enqueued = new HashSet<Long>();
	private final Map<Long, Obs> saved = new HashMap<Long, Obs>();

	GeolocManager(ClientSessionContext ctx) {
		this.ctx = ctx;
	}

	/** A persisted observation, retained so it can be committed globally once anchored. */
	private static final class Obs {
		final long id;
		final String sha;
		final long waterHash;
		final int waterWeight;

		Obs(long id, String sha, long waterHash, int waterWeight) {
			this.id = id;
			this.sha = sha;
			this.waterHash = waterHash;
			this.waterWeight = waterWeight;
		}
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
					PermanentTerrainFingerprint fp = TileFingerprintService.fingerprintPermanent(snap);
					MasterMapStore.SavedTile st = store.saveObservedTile(mapSessionId, mnm, sx, sy, snap, fp);
					Obs obs = new Obs(st.observedId, st.imageSha256, fp.waterHash, fp.waterWeight);
					synchronized (GeolocManager.this) {
						saved.put(k, obs);
					}
					if (sessionAnchored) {   // session already placed -> commit this tile immediately
						store.commitObservedTile(obs.id, sx + offX, sy + offY, DERIVED_CONFIDENCE,
								obs.waterHash, obs.waterWeight, obs.sha, mapSessionId);
					}
				}
			});
		} catch (Throwable t) {
			// never disturb rendering
		}
	}

	/** Called when the v1 matcher resolves a confident Ferine coord for the player's current grid. */
	public void noteMatch(final Coord playerCg, final int ferineX, final int ferineY,
	                      final double confidence, final int supportingTiles) {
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
					// Acceptance rules (doc Phase A): need >=4 supporting permanent-feature tiles and
					// >=0.80 confidence to anchor the session. Weaker fixes are recorded as candidates only.
					boolean accept = (supportingTiles >= 4) && (confidence >= 0.80);
					store.addAnchorCandidate(mapSessionId, ferineX - ax, ferineY - ay, confidence, supportingTiles, 0,
							confidence, "ferine_index_v1", accept ? "accepted" : "candidate");
					if (!accept)
						return; // not strong enough to anchor the whole session yet
					// One accepted fix anchors the whole session: session-grid coords are a consistent
					// frame offset from Ferine by a constant (orientation is identity).
					offX = ferineX - ax;
					offY = ferineY - ay;
					sessionAnchored = true;
					store.setSessionAnchor(mapSessionId, "anchored", offX, offY, confidence, "ferine_index_v1", false);
					// Backfill every tile observed so far this session via the safe commit.
					Map<Long, Obs> snapshot;
					synchronized (GeolocManager.this) {
						snapshot = new HashMap<Long, Obs>(saved);
					}
					for (Map.Entry<Long, Obs> e : snapshot.entrySet()) {
						long k = e.getKey();
						int sx = (int) (k >> 32), sy = (int) k;
						Obs obs = e.getValue();
						double conf = (sx == ax && sy == ay) ? confidence : DERIVED_CONFIDENCE;
						store.commitObservedTile(obs.id, sx + offX, sy + offY, conf,
								obs.waterHash, obs.waterWeight, obs.sha, mapSessionId);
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
