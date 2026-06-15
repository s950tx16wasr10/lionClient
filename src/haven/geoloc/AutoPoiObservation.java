package haven.geoloc;

/**
 * One Auto-POI scan hit: the metadata extracted from a recognised gob (master-map report
 * §12.6), ready to persist. A plain carrier filled by the observer on the scan thread and
 * handed to {@link MasterMapStore#recordAutoPoi} on the worker. Nullable {@code Integer}
 * fields are absent until known (Ferine coords until anchored; island coords until Phase 8;
 * neg bbox if the resource has no footprint layer).
 */
public final class AutoPoiObservation {
	public String stableKey;
	public String catalogId;
	public String resourceName;
	public String displayName;
	public String allResourceNames; // comma-joined layered resnames, or null
	public String tooltip;          // nullable

	public String subsystem;        // AutoPoiCatalog.AUTO_POI / TRAVEL_NODE / CLAIM_OBJECT
	public String privacyClass;     // AutoPoiCatalog.PUBLIC / PRIVATE
	public boolean exportable;

	public int layerId;
	public long sessionId;
	public long segmentId = -1;

	public int segX, segY;          // segment-local game-tile coord (always set)
	public Integer ferineX, ferineY;       // global game-tile coord, null while unanchored
	public Integer islandId, islandX, islandY; // null until local-island matching (Phase 8)
	public Integer negBcX, negBcY, negBsX, negBsY; // Resource.Neg footprint bbox, nullable

	public long observedAt;
	public double confidence;
	public String source = "auto";
}
