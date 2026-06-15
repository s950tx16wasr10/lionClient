package haven.geoloc;

/**
 * Master-map layer model (report §8): the surface, five numbered cave levels, and a
 * "cave unknown" bucket for underground tiles whose exact level is not yet known. Mirrors
 * the seeded {@code map_layers} table.
 *
 * <p>Surface and each cave level are distinct global coordinate keyspaces — every spatial
 * row carries a {@code layer_id}, and the same {@code (ferine_x, ferine_y)} on two layers
 * is two different entities (report §8.6). Runtime detection currently distinguishes only
 * surface from underground (via {@code grid.mnm == null}, report §1.10); the exact cave
 * level 1..5 is probe-gated (B8), so underground tiles are tagged {@link #CAVE_UNKNOWN}
 * and kept local-only until resolved.
 */
public final class MapLayer {
	public static final int SURFACE = 0;
	public static final int CAVE_1 = 1;
	public static final int CAVE_2 = 2;
	public static final int CAVE_3 = 3;
	public static final int CAVE_4 = 4;
	public static final int CAVE_5 = 5;
	/** Underground, exact level not yet determined (B8 pending). Never globally committed. */
	public static final int CAVE_UNKNOWN = 99;

	private MapLayer() {
	}

	/**
	 * Classify a grid by its server minimap-name token. Surface grids carry a non-null
	 * {@code grid.mnm}; cave/underground grids have {@code null} (report §1.9/§1.10). Since
	 * the exact cave level is not knowable from {@code mnm}, underground maps to
	 * {@link #CAVE_UNKNOWN}.
	 */
	public static int fromGridName(String mnm) {
		return (mnm != null) ? SURFACE : CAVE_UNKNOWN;
	}

	public static boolean isSurface(int layerId) {
		return layerId == SURFACE;
	}

	public static boolean isCave(int layerId) {
		return layerId == CAVE_UNKNOWN || isKnownCaveLevel(layerId);
	}

	/** A known, numbered cave level (1..5) — not the "unknown" bucket. */
	public static boolean isKnownCaveLevel(int layerId) {
		return layerId >= CAVE_1 && layerId <= CAVE_5;
	}

	/**
	 * Whether observations on this layer may ever be committed to the global map. Cave
	 * Unknown (99) is local-only until its exact level is resolved (report §8.2/§8.4);
	 * surface and the numbered cave levels are allowed. Note this is necessary, not
	 * sufficient: a global commit additionally requires a valid anchor <em>for that layer</em>
	 * (report §8.4) — today only the surface has an anchor source (geoloc.dat).
	 */
	public static boolean isGloballyCommitAllowed(int layerId) {
		return layerId == SURFACE || isKnownCaveLevel(layerId);
	}

	public static String kind(int layerId) {
		if (layerId == SURFACE)
			return "surface";
		if (layerId == CAVE_UNKNOWN)
			return "cave_unknown";
		if (isKnownCaveLevel(layerId))
			return "cave";
		return "unknown";
	}

	public static String name(int layerId) {
		switch (layerId) {
			case SURFACE: return "Surface";
			case CAVE_1: return "Cave Level 1";
			case CAVE_2: return "Cave Level 2";
			case CAVE_3: return "Cave Level 3";
			case CAVE_4: return "Cave Level 4";
			case CAVE_5: return "Cave Level 5";
			case CAVE_UNKNOWN: return "Cave Unknown";
			default: return "Layer " + layerId;
		}
	}
}
