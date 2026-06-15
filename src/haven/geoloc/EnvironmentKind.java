package haven.geoloc;

/**
 * Classified environment of a position segment (live-probe handoff §4.3). Distinct from
 * {@link MapLayer} (the persisted layer id): the classifier emits a <em>kind</em> from visible
 * evidence, which maps to a layer id. Note unresolved cave maps to {@link MapLayer#NON_SURFACE_UNKNOWN}
 * (layer 99), not a numbered cave level — exact cave levels (1..5) are assigned only by the
 * cave-layer graph / manual assignment, never by the classifier alone (handoff §7.6), so cave data
 * stays non-committable until resolved.
 */
public enum EnvironmentKind {
	SURFACE(MapLayer.SURFACE),
	CAVE_UNKNOWN(MapLayer.NON_SURFACE_UNKNOWN), // cave evidence, exact level unknown -> stays in 99
	CAVE_LEVEL_1(MapLayer.CAVE_1),
	CAVE_LEVEL_2(MapLayer.CAVE_2),
	CAVE_LEVEL_3(MapLayer.CAVE_3),
	CAVE_LEVEL_4(MapLayer.CAVE_4),
	CAVE_LEVEL_5(MapLayer.CAVE_5),
	INTERIOR_UNKNOWN(MapLayer.INTERIOR_UNKNOWN),
	INTERIOR_GROUND(MapLayer.INTERIOR_GROUND),
	INTERIOR_UPPER(MapLayer.INTERIOR_UPPER),
	CELLAR(MapLayer.CELLAR),
	NON_SURFACE_UNKNOWN(MapLayer.NON_SURFACE_UNKNOWN),
	BLACK_SCREEN(MapLayer.NON_SURFACE_UNKNOWN),
	INVALID(MapLayer.NON_SURFACE_UNKNOWN);

	/** The persisted {@link MapLayer} id this kind resolves to. */
	public final int layerId;

	EnvironmentKind(int layerId) {
		this.layerId = layerId;
	}

	/** Whether this kind's layer may ever be globally committed (only surface + numbered caves). */
	public boolean isGloballyCommitAllowed() {
		return MapLayer.isGloballyCommitAllowed(layerId);
	}

	/** A building interior or cellar — used as "entered from inside a building" context. */
	public boolean isInteriorOrCellar() {
		return this == INTERIOR_UNKNOWN || this == INTERIOR_GROUND || this == INTERIOR_UPPER || this == CELLAR;
	}
}
