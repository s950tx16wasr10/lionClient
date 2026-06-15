package haven.geoloc;

/**
 * Master-map layer model (report §8, revised by the live-probe handoff §2/§4). The surface,
 * five numbered cave levels, interior/cellar layers, and a "non-surface unknown" bucket.
 * Mirrors the seeded {@code map_layers} table.
 *
 * <p>Key correction from live probing: {@code grid.mnm == null} does <em>not</em> mean cave —
 * interiors, cellars, and upper floors are also {@code mnm == null}. So {@link #fromGridName}
 * only separates surface from <em>non-surface</em>; the actual environment (cave vs interior vs
 * cellar) is decided by {@code EnvironmentClassifier} from visible evidence. Until classified, a
 * non-surface segment is {@link #NON_SURFACE_UNKNOWN} and is never globally committed.
 *
 * <p>Surface and each cave level are distinct global coordinate keyspaces (every spatial row
 * carries a {@code layer_id}; same {@code (ferine_x, ferine_y)} on two layers is two entities,
 * §8.6). Interior/cellar layers are local-only — they are never committed to the Ferine map.
 */
public final class MapLayer {
	public static final int SURFACE = 0;
	public static final int CAVE_1 = 1;
	public static final int CAVE_2 = 2;
	public static final int CAVE_3 = 3;
	public static final int CAVE_4 = 4;
	public static final int CAVE_5 = 5;
	public static final int INTERIOR_UNKNOWN = 80;
	public static final int INTERIOR_GROUND = 81;
	public static final int INTERIOR_UPPER = 82;
	public static final int CELLAR = 83;
	/** Underground/instanced space, environment not yet determined. Never globally committed. */
	public static final int NON_SURFACE_UNKNOWN = 99;

	private MapLayer() {
	}

	/**
	 * Classify a grid by its server minimap-name token: a non-null {@code grid.mnm} is a surface
	 * grid; {@code null} is some non-surface/instanced map (cave, interior, cellar, ...) which is
	 * left {@link #NON_SURFACE_UNKNOWN} until {@code EnvironmentClassifier} resolves it.
	 */
	public static int fromGridName(String mnm) {
		return (mnm != null) ? SURFACE : NON_SURFACE_UNKNOWN;
	}

	public static boolean isSurface(int layerId) {
		return layerId == SURFACE;
	}

	/** Anything that is not the surface: caves, interiors, cellar, or unknown non-surface. */
	public static boolean isNonSurface(int layerId) {
		return layerId != SURFACE;
	}

	/** A known, numbered cave level (1..5). */
	public static boolean isKnownCaveLevel(int layerId) {
		return layerId >= CAVE_1 && layerId <= CAVE_5;
	}

	public static boolean isInterior(int layerId) {
		return layerId == INTERIOR_UNKNOWN || layerId == INTERIOR_GROUND || layerId == INTERIOR_UPPER;
	}

	public static boolean isCellar(int layerId) {
		return layerId == CELLAR;
	}

	/**
	 * Whether observations on this layer may ever be committed to the global map. Only the
	 * surface and numbered cave levels qualify; interiors, cellars, and non-surface-unknown are
	 * local-only (report §2.3/§8.4). Necessary, not sufficient: a commit also needs a valid
	 * anchor <em>for that layer</em> (today only the surface has an anchor source, geoloc.dat).
	 */
	public static boolean isGloballyCommitAllowed(int layerId) {
		return layerId == SURFACE || isKnownCaveLevel(layerId);
	}

	public static String kind(int layerId) {
		switch (layerId) {
			case SURFACE: return "surface";
			case CAVE_1: case CAVE_2: case CAVE_3: case CAVE_4: case CAVE_5: return "cave";
			case INTERIOR_UNKNOWN: return "interior_unknown";
			case INTERIOR_GROUND: case INTERIOR_UPPER: return "interior";
			case CELLAR: return "cellar";
			case NON_SURFACE_UNKNOWN: return "non_surface_unknown";
			default: return "unknown";
		}
	}

	public static String name(int layerId) {
		switch (layerId) {
			case SURFACE: return "Surface";
			case CAVE_1: return "Cave Level 1";
			case CAVE_2: return "Cave Level 2";
			case CAVE_3: return "Cave Level 3";
			case CAVE_4: return "Cave Level 4";
			case CAVE_5: return "Cave Level 5";
			case INTERIOR_UNKNOWN: return "Interior Unknown";
			case INTERIOR_GROUND: return "Interior Ground";
			case INTERIOR_UPPER: return "Interior Upper";
			case CELLAR: return "Cellar";
			case NON_SURFACE_UNKNOWN: return "Non-Surface Unknown";
			default: return "Layer " + layerId;
		}
	}
}
