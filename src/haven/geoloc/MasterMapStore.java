package haven.geoloc;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Persistent master-map store (revised basemap-optional plan, Phase A). Holds local
 * session observations, the anchor state machine, and the user-owned global map built
 * via non-destructive revisions + conflicts. The concrete implementation is
 * {@link SQLiteMasterMapStore}.
 *
 * <p>Invariants: only anchored sessions commit global tiles; commits never destructively
 * overwrite (new revisions, or a recorded conflict); ambiguous data is stored but left
 * uncommitted. Coordinates marked {@code ferine*} are in the canonical Ferine frame.
 */
public interface MasterMapStore extends AutoCloseable {

	/** Result of saving an observed tile: its row id plus the SHA-256 of the stored image. */
	final class SavedTile {
		public final long observedId;
		public final String imageSha256;

		public SavedTile(long observedId, String imageSha256) {
			this.observedId = observedId;
			this.imageSha256 = imageSha256;
		}
	}

	long startSession(String accountLabel, String characterName);

	void endSession(long sessionId);

	/**
	 * Begin a position segment within a session (report §9). A segment is one continuous
	 * spatial interval; teleports/layer changes end one and start the next. {@code startReason}
	 * is one of the {@code SegmentDiscontinuity} start reasons. Returns the new segment id.
	 */
	long startSegment(long sessionId, int segmentIndex, int layerId, String startReason);

	/** End a position segment with an end reason (report §9.3). */
	void endSegment(long segmentId, String endReason);

	/** Correct a segment's layer (e.g. once the player's layer is known after a surface-default login). */
	void setSegmentLayer(long segmentId, int layerId);

	/** Record a segment's classified environment (kind/confidence/source) and resolved layer (handoff §4). */
	void setSegmentEnvironment(long segmentId, String environmentKind, double confidence, String source, int layerId);

	/** Append one environment-evidence row for a segment (handoff §4.4). */
	void addEnvironmentObservation(long sessionId, long segmentId, String evidenceType, String evidenceValue,
	                               String resourceName, Integer tileSampleX, Integer tileSampleY,
	                               double confidence, String notes);

	/**
	 * Record a segment's anchor state. The session-grid&rarr;Ferine offset is stored as the
	 * segment's {@code ferine_origin} (the Ferine coord of session-local origin (0,0)).
	 */
	void setSegmentAnchor(long segmentId, String status, Integer offsetX, Integer offsetY,
	                      double confidence, String source);

	/** Point a session at its currently-active segment. */
	void setSessionActiveSegment(long sessionId, long segmentId);

	/** Record the session's anchor state (status, session->Ferine offset, confidence, source). */
	void setSessionAnchor(long sessionId, String status, Integer offsetX, Integer offsetY,
	                      double confidence, String source, boolean locked);

	/**
	 * Store a freshly observed minimap grid tile as a local (un-committed) observation on the
	 * given layer ({@link MapLayer}; surface is 0), within the given position segment.
	 */
	SavedTile saveObservedTile(long sessionId, long segmentId, int layerId, String gridName, int sessionX, int sessionY,
	                           BufferedImage image, PermanentTerrainFingerprint fingerprint);

	/** Record a candidate session->global offset considered by the anchor resolver. */
	long addAnchorCandidate(long sessionId, int offsetX, int offsetY, double confidence,
	                        int supportingTiles, int conflictingTiles, double score, String source, String status);

	/**
	 * Safely commit an observed tile to the global map at a Ferine coordinate on the given
	 * layer ({@link MapLayer}). Inserts a new revision when the coord is new or the terrain
	 * matches (visual change); records a conflict instead of overwriting when the permanent
	 * (water) terrain disagrees. The same Ferine coord on different layers is independent.
	 */
	void commitObservedTile(long observedId, int layerId, int ferineX, int ferineY, double confidence,
	                        long waterHash, int waterWeight, String imageSha256, long sessionId);

	/** Load committed global tiles on a layer whose Ferine coords fall in the inclusive range. */
	List<MapTileImage> loadGlobalTilesInRange(int layerId, int minX, int minY, int maxX, int maxY);

	/** List local sessions newest-first (for browsing without a global anchor). */
	List<SessionSummary> listSessions();

	/** List recorded POIs newest-first with their effective group + tag slugs (Marks browser). */
	List<PoiSummary> listPois();

	/**
	 * Load a session's locally observed tiles on a layer whose session-grid coords fall in the
	 * inclusive range. The returned {@link MapTileImage} carries the session-grid coord (not Ferine).
	 */
	List<MapTileImage> loadSessionTilesInRange(long sessionId, int layerId, int minX, int minY, int maxX, int maxY);

	/**
	 * Record an Auto-POI observation (report §12): upsert the persistent POI by its stable key
	 * (never gob.id) and append a raw observation row. Returns the POI's id. Identity merges by
	 * key; a coord that was unanchored and later anchors fills the Ferine coords in place.
	 */
	long recordAutoPoi(AutoPoiObservation obs);

	String getMetadata(String key);

	@Override
	void close();
}
