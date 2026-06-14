package haven.geoloc;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Persistent master-map store (revised plan, Phase A). Holds observed tiles, the
 * stitched global map, and the versioned geolocation index. The concrete
 * implementation is {@link SQLiteMasterMapStore}; this interface exists so the rest of
 * the client can depend on the API rather than SQLite directly.
 *
 * <p>All coordinates marked {@code ferine*} are in the canonical Ferine legacy tile
 * frame (the same frame the reframed {@code geoloc.dat} now uses).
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

	/** Store a freshly observed minimap grid tile (image deduped by SHA-256). Not yet anchored. */
	SavedTile saveObservedTile(long sessionId, String gridName, int sessionX, int sessionY,
	                           BufferedImage image, TileFingerprint fingerprintOrNull);

	/** Attach a resolved Ferine coordinate + confidence to a previously observed tile. */
	void anchorObservedTile(long observedTileId, int ferineX, int ferineY, double confidence);

	/** Insert/refresh the best-known image for a Ferine coordinate in the stitched global map. */
	void upsertGlobalTile(int ferineX, int ferineY, String imageSha256, double confidence, long sessionId);

	/** Load stored global tiles whose Ferine coords fall in the inclusive range. */
	List<MapTileImage> loadGlobalTilesInRange(int minX, int minY, int maxX, int maxY);

	/** Insert/replace a row in the versioned geolocation index (used by the Phase B Ferine crawl). */
	void putIndexTile(String mapId, int ferineX, int ferineY, int algorithmVersion,
	                  int blueWeight, long phash, String sourceUrl, String imageSha256);

	String getMetadata(String key);

	@Override
	void close();
}
