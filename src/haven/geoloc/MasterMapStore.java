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

	/** Record the session's anchor state (status, session->Ferine offset, confidence, source). */
	void setSessionAnchor(long sessionId, String status, Integer offsetX, Integer offsetY,
	                      double confidence, String source, boolean locked);

	/**
	 * Store a freshly observed minimap grid tile as a local (un-committed) observation on the
	 * given layer ({@link MapLayer}; surface is 0).
	 */
	SavedTile saveObservedTile(long sessionId, int layerId, String gridName, int sessionX, int sessionY,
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

	String getMetadata(String key);

	@Override
	void close();
}
