package haven;

import haven.geoloc.AutoPoiObservation;
import haven.geoloc.BlueMaskPreprocessor;
import haven.geoloc.EnvironmentClassifier;
import haven.geoloc.EnvironmentEvidence;
import haven.geoloc.EnvironmentKind;
import haven.geoloc.Geoloc;
import haven.geoloc.MapLayer;
import haven.geoloc.MapProbeLog;
import haven.geoloc.MapTileData;
import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;
import haven.geoloc.PermanentTerrainFingerprint;
import haven.geoloc.SegmentDiscontinuity;
import haven.geoloc.TileFingerprintService;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Per-session bridge between the live client and the persistent master map (revised
 * basemap-optional plan, Phase A) plus a background anchor heartbeat.
 *
 * <p>The minimap enqueues observed grids via {@link #observeGrid}; a worker thread
 * fingerprints and stores them. Until the session is locked, each new observation also
 * fires a <b>heartbeat</b> (an automatic {@code AnchorResolver}): it matches ALL observed
 * tiles' v1 (legacy, water-only) fingerprints against {@code geoloc.dat}, scoring candidate
 * session-&gt;Ferine offsets, and locks the session as soon as enough tiles agree with a
 * clear margin. Manual geoloc ({@link #noteMatch}) is the other path to a lock. Once locked,
 * the heartbeat stops and new tiles auto-commit off the established offset.
 *
 * <p>v1 fingerprints are used for matching (geoloc.dat is water-only); v2 permanent
 * fingerprints are what gets persisted. Every entry point is exception-safe and does only
 * trivial work on the render thread.
 */
public final class GeolocManager {
	private static final double DERIVED_CONFIDENCE = 0.7;

	// Heartbeat / anchor-resolver tuning.
	private static final int HB_MIN_TILES = 4;     // need this many water-bearing tiles to attempt
	private static final int HB_T_CENTER = 10;     // seed candidate Hamming vs geoloc.dat
	private static final int HB_T_NEIGH = 10;      // per-tile agreement Hamming
	private static final int HB_MIN_SUPPORT = 4;   // tiles that must agree on an offset to lock
	private static final int HB_MARGIN = 2;        // best must beat second-best by this many tiles
	private static final int HB_MAX_SEEDS = 6;     // most water-rich tiles used to propose offsets

	private final ClientSessionContext ctx;
	private volatile long mapSessionId = -1;
	private boolean started = false;

	// Resolved session-grid -> Ferine anchor, or null while unanchored. Single volatile
	// reference so external (UI/render) readers always see a torn-free snapshot. Mutated
	// only on the master-map worker thread. Scoped to the CURRENT segment: reset on a split.
	private volatile SessionAnchor anchor;

	// Position-segment tracking (report §9). A login session is split into segments at
	// teleports / layer changes; the anchor + observation cache are per-segment and reset
	// on a split. Mutated only on the worker thread (except the render-side throttle below).
	private volatile long currentSegmentId = -1;
	private volatile int segmentIndex = 0;        // last used segment_index for this session
	private volatile int segmentLayer = MapLayer.SURFACE;  // current segment's player layer
	private Coord lastPlayerTile;                 // last sampled player tile coord
	private boolean pendingTeleport = false;      // set when a travel destination is chosen (Phase 11)
	// Render-side throttle for observePlayer: skip enqueue while the sampled tile/layer is unchanged.
	private volatile Coord lastEnqueuedPlayerTile;
	private volatile int lastEnqueuedPlayerLayer = Integer.MIN_VALUE;
	// Environment-classification throttle (worker side): re-persist only on a better/different result.
	private long lastEnvSegmentId = -1;
	private EnvironmentKind lastEnvKind;
	private double lastEnvConfidence;
	// Entry context for the current segment (handoff §5.3/§5.6): how this non-surface space was
	// reached — disambiguates cellar (from inside a building) vs cave (from the surface).
	private boolean entryFromSurface;
	private boolean entryFromInterior;
	private EnvironmentKind currentEnvKind; // classification of the current segment (for next entry context)

	private final Set<Long> enqueued = new HashSet<Long>();
	private final Map<Long, Obs> saved = new HashMap<Long, Obs>();

	GeolocManager(ClientSessionContext ctx) {
		this.ctx = ctx;
	}

	/** A persisted observation: v2 for storage, v1 for matching, retained until lock + for backfill. */
	private static final class Obs {
		final long id;
		final String sha;
		final long v2WaterHash;
		final int v2WaterWeight;
		final long v1Hash;       // legacy pHash, matches geoloc.dat (0 if computed post-lock)
		final int v1Weight;
		final int sx, sy;
		final int layerId;       // MapLayer: surface (0) or non-surface-unknown (99); see fromGridName

		Obs(long id, String sha, long v2WaterHash, int v2WaterWeight, long v1Hash, int v1Weight, int sx, int sy, int layerId) {
			this.id = id;
			this.sha = sha;
			this.v2WaterHash = v2WaterHash;
			this.v2WaterWeight = v2WaterWeight;
			this.v1Hash = v1Hash;
			this.v1Weight = v1Weight;
			this.sx = sx;
			this.sy = sy;
			this.layerId = layerId;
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
			if (mapSessionId >= 0) {
				// First segment: assume surface at login (corrected by the first player sample
				// if the character actually logged in underground). See observePlayer.
				segmentIndex = 1;
				segmentLayer = MapLayer.SURFACE;
				currentSegmentId = store.startSegment(mapSessionId, segmentIndex, segmentLayer, SegmentDiscontinuity.LOGIN);
				store.setSessionActiveSegment(mapSessionId, currentSegmentId);
			}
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
					int layerId = MapLayer.fromGridName(mnm);   // surface (mnm!=null) or non-surface-unknown
					PermanentTerrainFingerprint fp = TileFingerprintService.fingerprintPermanent(snap);
					MasterMapStore.SavedTile st = store.saveObservedTile(mapSessionId, currentSegmentId, layerId, mnm, sx, sy, snap, fp);
					if (MapProbeLog.enabled()) {
						MapProbeLog.log("B5-mnm", "mnm=" + mnm + " cg=(" + sx + "," + sy + ") session=" + mapSessionId +
								" segment=" + currentSegmentId + " layer=" + layerId);
						if (MapLayer.isNonSurface(layerId))
							MapProbeLog.log("B7-nonsurface-safety", "non-surface grid stored local-only (never committed): cg=(" +
									sx + "," + sy + ") grid_name=" + mnm + " layer=" + layerId);
					}
					SessionAnchor a = anchor;   // single read; the worker is the only mutator
					long v1h = 0;
					int v1w = 0;
					if (a == null && MapLayer.isSurface(layerId)) {   // v1/geoloc.dat is surface-only; only the heartbeat needs it
						MapTileData v1 = Geoloc.getHash(BlueMaskPreprocessor.process(snap));
						v1h = v1.hash;
						v1w = v1.weight;
					}
					Obs obs = new Obs(st.observedId, st.imageSha256, fp.waterHash, fp.waterWeight, v1h, v1w, sx, sy, layerId);
					synchronized (GeolocManager.this) {
						saved.put(k, obs);
					}
					if (a != null) {
						// Anchored: commit only layers allowed to go global (report §8.4/§11.6).
						// Cave-unknown stays a local observation; the surface anchor can't place it.
						if (MapLayer.isGloballyCommitAllowed(layerId)) {
							Coord f = a.toFerine(new Coord(sx, sy));
							store.commitObservedTile(obs.id, layerId, f.x, f.y, DERIVED_CONFIDENCE,
									obs.v2WaterHash, obs.v2WaterWeight, obs.sha, mapSessionId);
						}
					} else {
						attemptLock(store);
					}
				}
			});
		} catch (Throwable t) {
			// never disturb rendering
		}
	}

	/**
	 * Background heartbeat: try to place the whole session by matching all observed v1
	 * fingerprints against geoloc.dat. Locks when enough tiles agree on one offset with a
	 * clear margin over the runner-up. Worker-thread only; runs until a lock exists.
	 */
	private void attemptLock(MasterMapStore store) {
		if (anchor != null)
			return;
		if (Config.geoLocByCoord == null || Config.geoLocByCoord.isEmpty())
			return; // no v1 index (geoloc.dat) -> manual anchor only

		List<Obs> water = new ArrayList<Obs>();
		synchronized (this) {
			for (Obs o : saved.values())
				if (o.v1Weight > 0 && MapLayer.isSurface(o.layerId))   // geoloc.dat anchors the surface only
					water.add(o);
		}
		if (water.size() < HB_MIN_TILES)
			return;

		Collections.sort(water, new Comparator<Obs>() {
			public int compare(Obs a, Obs b) {
				return Integer.compare(b.v1Weight, a.v1Weight);
			}
		});
		int seedCount = Math.min(HB_MAX_SEEDS, water.size());

		Set<Long> triedOffsets = new HashSet<Long>();
		int bestScore = 0, secondScore = 0;
		int bestDx = 0, bestDy = 0;
		boolean haveBest = false;
		for (int si = 0; si < seedCount; si++) {
			Obs seed = water.get(si);
			for (MapTileData r : Config.geoLocByCoord.values()) {
				if (Geoloc.hammingDistance(r.hash, seed.v1Hash) > HB_T_CENTER)
					continue;
				int dx = r.c1 - seed.sx, dy = r.c2 - seed.sy;
				if (!triedOffsets.add(key(dx, dy)))
					continue;
				int score = scoreOffset(dx, dy, water);
				if (score > bestScore) {
					secondScore = bestScore;
					bestScore = score;
					bestDx = dx;
					bestDy = dy;
					haveBest = true;
				} else if (score > secondScore) {
					secondScore = score;
				}
			}
		}

		if (haveBest && bestScore >= HB_MIN_SUPPORT && bestScore >= secondScore + HB_MARGIN) {
			double conf = Math.min(0.95, 0.6 + 0.05 * bestScore);
			doAnchor(store, bestDx, bestDy, conf, bestScore, "heartbeat_v1");
		}
	}

	/** Count observed water tiles whose geoloc.dat record at (sx+dx, sy+dy) matches their v1 hash. */
	private int scoreOffset(int dx, int dy, List<Obs> water) {
		int score = 0;
		for (Obs o : water) {
			MapTileData rec = Config.geoLocByCoord.get(Config.packGeoCoord(o.sx + dx, o.sy + dy));
			if (rec != null && Geoloc.hammingDistance(rec.hash, o.v1Hash) <= HB_T_NEIGH)
				score++;
		}
		return score;
	}

	/** Lock the session at the given session->Ferine offset and backfill every observed tile. */
	private void doAnchor(MasterMapStore store, int dx, int dy, double conf, int support, String source) {
		SessionAnchor a = new SessionAnchor(dx, dy, conf, source);
		anchor = a;
		store.addAnchorCandidate(mapSessionId, dx, dy, conf, support, 0, conf, source, "accepted");
		store.setSessionAnchor(mapSessionId, "anchored", dx, dy, conf, source, false);
		if (currentSegmentId >= 0)
			store.setSegmentAnchor(currentSegmentId, "anchored", dx, dy, conf, source);
		Map<Long, Obs> snapshot;
		synchronized (this) {
			snapshot = new HashMap<Long, Obs>(saved);
		}
		for (Obs o : snapshot.values()) {
			if (!MapLayer.isGloballyCommitAllowed(o.layerId))
				continue;   // cave-unknown etc. stays local even after a surface anchor
			Coord f = a.toFerine(new Coord(o.sx, o.sy));
			store.commitObservedTile(o.id, o.layerId, f.x, f.y, conf, o.v2WaterHash, o.v2WaterWeight, o.sha, mapSessionId);
		}
	}

	/** Called when the manual v1 matcher resolves a confident Ferine coord for the player's grid. */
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
					int dx = ferineX - ax, dy = ferineY - ay;
					boolean accept = (supportingTiles >= 4) && (confidence >= 0.80);
					if (!accept) {
						store.addAnchorCandidate(mapSessionId, dx, dy, confidence, supportingTiles, 0,
								confidence, "ferine_index_v1", "candidate");
						return;
					}
					doAnchor(store, dx, dy, confidence, supportingTiles, "ferine_index_v1");
				}
			});
		} catch (Throwable t) {
		}
	}

	/** End the map session (best effort) when the client session goes away. */
	void end() {
		try {
			final long id = mapSessionId;
			final long seg = currentSegmentId;
			if (started && id >= 0 && MasterMap.instance().available())
				MasterMap.instance().submit(new Runnable() {
					public void run() {
						MasterMapStore store = MasterMap.instance().store();
						if (store != null) {
							if (seg >= 0)
								store.endSegment(seg, SegmentDiscontinuity.LOGOUT);
							store.endSession(id);
						}
					}
				});
		} catch (Throwable t) {
		}
	}

	/**
	 * Render-thread entry: sample the player's position + layer to track position continuity
	 * (report §9). Fast and exception-safe; only enqueues when the sampled tile/layer changes
	 * (player tiles change roughly once per second of walking), so the real work — running the
	 * discontinuity detector and splitting segments — happens off the render thread.
	 *
	 * @param playerTile player's current tile coord
	 * @param layerId    player's current layer ({@link MapLayer}; cave-unknown when underground)
	 */
	public void observePlayer(final Coord playerTile, final int layerId) {
		try {
			if (!Config.localMapping || playerTile == null || !MasterMap.instance().available())
				return;
			Coord last = lastEnqueuedPlayerTile;
			if (last != null && last.x == playerTile.x && last.y == playerTile.y && layerId == lastEnqueuedPlayerLayer)
				return; // unchanged since last enqueue
			lastEnqueuedPlayerTile = playerTile;
			lastEnqueuedPlayerLayer = layerId;
			final Coord pt = playerTile;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					if (!ensureSession())
						return;
					handlePlayerSample(pt, layerId);
				}
			});
		} catch (Throwable t) {
			// never disturb rendering
		}
	}

	/** Worker-thread: apply the discontinuity detector to a new player sample and split if needed. */
	private void handlePlayerSample(Coord curTile, int curLayer) {
		MasterMapStore store = MasterMap.instance().store();
		if (store == null)
			return;
		Coord prev;
		int prevLayer;
		boolean pend;
		synchronized (this) {
			prev = lastPlayerTile;
			prevLayer = segmentLayer;
			pend = pendingTeleport;
		}
		if (prev == null) {
			// First sample of this segment. The login segment defaulted to surface; if the
			// character actually logged in underground, correct the layer in place rather than
			// spuriously splitting.
			if (curLayer != prevLayer && currentSegmentId >= 0) {
				store.setSegmentLayer(currentSegmentId, curLayer);
				synchronized (this) {
					segmentLayer = curLayer;
				}
			}
			synchronized (this) {
				lastPlayerTile = curTile;
			}
			return;
		}
		String reason = SegmentDiscontinuity.detect(prev, prevLayer, curTile, curLayer, pend,
				SegmentDiscontinuity.DEFAULT_JUMP_THRESHOLD_TILES);
		if (reason != null)
			splitSegment(store, reason, curLayer);
		synchronized (this) {
			lastPlayerTile = curTile;
			segmentLayer = curLayer;
		}
		if (MapProbeLog.enabled() && MapLayer.isNonSurface(curLayer))
			MapProbeLog.log("B8-nonsurface-evidence", "playerTile=(" + curTile.x + "," + curTile.y + ") layer=" + curLayer +
					" segment=" + currentSegmentId + " (non-surface: cave/interior/cellar? classify by evidence)");
	}

	/**
	 * End the current segment and start a fresh one (report §9.5). Clears the per-segment
	 * anchor, observation cache and grid-dedup set, and resets the session anchor — so a
	 * teleported/relayered location never inherits the old offset and global commits pause
	 * until the new segment re-anchors (the heartbeat must re-accumulate HB_MIN_TILES first).
	 */
	private void splitSegment(MasterMapStore store, String startReason, int newLayer) {
		long old = currentSegmentId;
		if (MapProbeLog.enabled())
			MapProbeLog.log("segment-split", "reason=" + startReason + " oldSegment=" + old + " newLayer=" + newLayer);
		if (old >= 0)
			store.endSegment(old, startReason); // start/end reasons share values for teleport/layer/manual
		// Capture how the new segment was entered, from the segment we're leaving (handoff §5.3/§5.6).
		boolean leftSurface = (segmentLayer == MapLayer.SURFACE);
		EnvironmentKind leftKind = currentEnvKind;
		anchor = null;
		synchronized (this) {
			saved.clear();
			enqueued.clear();
			pendingTeleport = false;
			segmentIndex++;
			segmentLayer = newLayer;
			entryFromSurface = leftSurface;
			entryFromInterior = (leftKind != null && leftKind.isInteriorOrCellar());
			currentEnvKind = null;
		}
		if (mapSessionId >= 0) {
			currentSegmentId = store.startSegment(mapSessionId, segmentIndex, newLayer, startReason);
			store.setSessionActiveSegment(mapSessionId, currentSegmentId);
			store.setSessionAnchor(mapSessionId, "unanchored", null, null, 0.0, null, false);
		}
	}

	/**
	 * Persist a batch of Auto-POI observations (report §12). Builds run on the scan thread; this
	 * hands the batch to the worker, which ensures the map session exists and stamps the session
	 * id before each row is recorded. Exception-safe and a no-op when mapping is off/unavailable.
	 */
	public void recordAutoPois(final List<AutoPoiObservation> batch) {
		try {
			if (batch == null || batch.isEmpty() || !Config.localMapping || !MasterMap.instance().available())
				return;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					if (!ensureSession())
						return;
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					for (AutoPoiObservation o : batch) {
						o.sessionId = mapSessionId;
						try {
							store.recordAutoPoi(o);
						} catch (Throwable t) {
							// skip a single bad observation; never fail the batch
						}
					}
				}
			});
		} catch (Throwable t) {
		}
	}

	/**
	 * Classify the current (non-surface) segment from collected visible evidence and persist the
	 * result + evidence rows (handoff §4/§7). Evidence is gathered on the render thread (where the
	 * map/gobs are accessible); classification + DB writes run on the worker. Re-persists only when
	 * the segment changes or the classification improves, to avoid spamming evidence rows.
	 */
	public void observeEnvironment(final EnvironmentEvidence ev) {
		try {
			if (!Config.localMapping || ev == null || !MasterMap.instance().available())
				return;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					if (!ensureSession())
						return;
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					long seg = currentSegmentId;
					if (seg < 0)
						return;
					boolean efs, efi;
					synchronized (GeolocManager.this) {
						efs = entryFromSurface;
						efi = entryFromInterior;
					}
					ev.markEntry(efs, efi); // §5.3/§5.6 entry-context evidence
					EnvironmentClassifier.Classification c = EnvironmentClassifier.classify(ev);
					synchronized (GeolocManager.this) {
						currentEnvKind = c.kind; // current segment's classification (entry context for the next)
						if (seg == lastEnvSegmentId && c.kind == lastEnvKind && c.confidence <= lastEnvConfidence)
							return; // nothing new to record for this segment
						lastEnvSegmentId = seg;
						lastEnvKind = c.kind;
						lastEnvConfidence = c.confidence;
					}
					// Persist the classification (also resolves the segment's layer_id) + raw evidence.
					store.setSegmentEnvironment(seg, c.kind.name(), c.confidence, c.source, c.kind.layerId);
					for (EnvironmentEvidence.Rec r : ev.records())
						store.addEnvironmentObservation(mapSessionId, seg, r.type, r.value, r.resource, null, null, r.confidence, null);
				}
			});
		} catch (Throwable t) {
		}
	}

	/** Mark that the user has chosen a travel destination; the next move splits the segment (Phase 11). */
	public void markPendingTeleport() {
		synchronized (this) {
			pendingTeleport = true;
		}
	}

	// ---- Read-only anchor accessor (report §6) --------------------------------------
	// Safe to call from any thread (render/UI included): each method takes one volatile
	// snapshot of the anchor and never touches the DB. Unanchored sessions never report a
	// Ferine coordinate — the throwing variants fail loudly rather than pass off a local
	// coord as global (report §6.3).

	/** True once this session has a confident global (Ferine) anchor. */
	public boolean isAnchored() {
		return anchor != null;
	}

	/** Confidence in [0,1] of the current anchor, or 0 if unanchored. */
	public double anchorConfidence() {
		SessionAnchor a = anchor;
		return (a == null) ? 0.0 : a.confidence;
	}

	/** Source tag of the current anchor (e.g. {@code heartbeat_v1}, {@code ferine_index_v1}), or null. */
	public String anchorSource() {
		SessionAnchor a = anchor;
		return (a == null) ? null : a.source;
	}

	/**
	 * Convert a session grid-tile coord to its Ferine grid-tile coord.
	 *
	 * @throws IllegalStateException if the session is not anchored (never silently returns a
	 *                               local coordinate as if it were global).
	 */
	public Coord sessionTileToFerine(Coord sessionTile) {
		SessionAnchor a = anchor;
		if (a == null)
			throw new IllegalStateException("session is not anchored; cannot map to Ferine");
		return a.toFerine(sessionTile);
	}

	/**
	 * Inverse of {@link #sessionTileToFerine}.
	 *
	 * @throws IllegalStateException if the session is not anchored.
	 */
	public Coord ferineTileToSession(Coord ferineTile) {
		SessionAnchor a = anchor;
		if (a == null)
			throw new IllegalStateException("session is not anchored; cannot map from Ferine");
		return a.toSession(ferineTile);
	}

	/** Non-throwing {@link #sessionTileToFerine}: empty when the session is not anchored. */
	public Optional<Coord> trySessionTileToFerine(Coord sessionTile) {
		SessionAnchor a = anchor;
		return (a == null) ? Optional.<Coord>empty() : Optional.of(a.toFerine(sessionTile));
	}

	/** Non-throwing {@link #ferineTileToSession}: empty when the session is not anchored. */
	public Optional<Coord> tryFerineTileToSession(Coord ferineTile) {
		SessionAnchor a = anchor;
		return (a == null) ? Optional.<Coord>empty() : Optional.of(a.toSession(ferineTile));
	}

	// ---- Segment-aware accessors (report §6.2) --------------------------------------
	// Anchor state is scoped to the current segment (it resets on every split), so these
	// mirror the session-level accessors above but name the per-segment semantics explicitly.

	/** The current position segment's id, or -1 if none has begun yet. */
	public long currentSegmentId() {
		return currentSegmentId;
	}

	/** The current segment's player layer ({@link MapLayer}). */
	public int currentLayer() {
		return segmentLayer;
	}

	/** The current map session's id, or -1 if none (read-only, for UI display). */
	public long currentMapSessionId() {
		return mapSessionId;
	}

	/** The current segment's 1-based index within the session (0 if none). */
	public int currentSegmentIndex() {
		return segmentIndex;
	}

	/** True if the current segment has a confident anchor. */
	public boolean isCurrentSegmentAnchored() {
		return anchor != null;
	}

	/**
	 * Map a tile coord in the current segment's frame to Ferine (the anchor offset is resolved
	 * per segment).
	 *
	 * @throws IllegalStateException if the current segment is not anchored.
	 */
	public Coord currentSegmentTileToFerine(Coord segmentTile) {
		return sessionTileToFerine(segmentTile);
	}

	/**
	 * Synchronous session close for a JVM shutdown hook. Unlike {@link #end()} (which enqueues to
	 * the daemon worker that may not run during shutdown), this writes directly under the store's
	 * lock. Best effort — a hard kill (SIGKILL) still can't be caught.
	 */
	public void endNow() {
		try {
			final long id = mapSessionId;
			if (id < 0 || !MasterMap.instance().available())
				return;
			MasterMapStore store = MasterMap.instance().store();
			if (store == null)
				return;
			long seg = currentSegmentId;
			if (seg >= 0)
				store.endSegment(seg, SegmentDiscontinuity.CLIENT_SHUTDOWN);
			store.endSession(id);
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
