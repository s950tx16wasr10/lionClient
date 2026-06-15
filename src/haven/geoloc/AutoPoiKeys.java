package haven.geoloc;

/**
 * Builders for the persistent Auto-POI identity keys (master-map report §12.7). Identity is
 * spatial + resource + catalog — never {@code gob.id}, which is session-scoped and reused
 * (report §0.8). Three keyspaces by anchor state: global (anchored to Ferine), local-island,
 * and provisional per-segment.
 */
public final class AutoPoiKeys {
	private AutoPoiKeys() {
	}

	/** Global identity (anchored): layer + Ferine tile coord + resource + catalog id. */
	public static String global(int layerId, int ferineX, int ferineY, String resource, String catalogId) {
		return "g|L" + layerId + "|" + ferineX + "," + ferineY + "|" + resource + "|" + catalogId;
	}

	/** Local-island identity: island + layer + island tile coord + resource + catalog id. */
	public static String island(long islandId, int layerId, int islandX, int islandY, String resource, String catalogId) {
		return "i|" + islandId + "|L" + layerId + "|" + islandX + "," + islandY + "|" + resource + "|" + catalogId;
	}

	/** Provisional identity while unanchored: segment + layer + segment tile coord + resource + catalog id. */
	public static String segment(long segmentId, int layerId, int segX, int segY, String resource, String catalogId) {
		return "s|" + segmentId + "|L" + layerId + "|" + segX + "," + segY + "|" + resource + "|" + catalogId;
	}
}
