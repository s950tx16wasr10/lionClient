package haven.geoloc;

/**
 * Pure environment classifier (live-probe handoff §4/§7). Maps accumulated visible
 * {@link EnvironmentEvidence} to an {@link EnvironmentKind} with a confidence and source. No
 * client state or I/O — fully unit-testable. Deliberately conservative: it never emits a numbered
 * cave level (only {@link EnvironmentKind#CAVE_UNKNOWN}); exact cave levels come from the
 * cave-layer graph. When evidence is insufficient it returns {@link EnvironmentKind#NON_SURFACE_UNKNOWN}
 * rather than guessing (handoff §5.1 "contradiction/insufficient -> keep Non-Surface Unknown").
 */
public final class EnvironmentClassifier {

	/** Result of a classification: the kind, a [0,1] confidence, and a short source tag. */
	public static final class Classification {
		public final EnvironmentKind kind;
		public final double confidence;
		public final String source;

		public Classification(EnvironmentKind kind, double confidence, String source) {
			this.kind = kind;
			this.confidence = confidence;
			this.source = source;
		}
	}

	private EnvironmentClassifier() {
	}

	public static Classification classify(EnvironmentEvidence ev) {
		if (ev == null)
			return new Classification(EnvironmentKind.NON_SURFACE_UNKNOWN, 0.0, "no_evidence");

		// Surface is definitive from a present minimap name.
		if (ev.mnmPresent)
			return new Classification(EnvironmentKind.SURFACE, 1.0, "mnm_present");

		// --- mnm == null: classify the non-surface space (handoff §7) ---

		// Cave: mine floor or a cave transition object is the strongest disambiguator (§5.6/§7.6).
		if (ev.mineFloor || ev.caveTransition)
			return new Classification(EnvironmentKind.CAVE_UNKNOWN,
					(ev.mineFloor && ev.caveTransition) ? 0.9 : 0.8, "cave_evidence");

		// Cellar: a cellar structure, or stone floor + a stair leading up (§5.3/§7.5).
		if (ev.cellarStructure || (ev.stoneFloor && ev.stairUp && !ev.innStructure))
			return new Classification(EnvironmentKind.CELLAR,
					ev.cellarStructure ? 0.85 : 0.65, "cellar_evidence");

		// Interior upper floor: interior evidence + a stair leading down, not a cellar (§5.4/§7.4).
		if ((ev.woodFloor || ev.innStructure) && ev.stairDown)
			return new Classification(EnvironmentKind.INTERIOR_UPPER, 0.8, "interior_upper_evidence");

		// Interior (ground / unknown): wood floor or interior structure (§5.2/§7.3). Don't
		// overclassify ground vs unknown from wood floor alone — only call it ground when the
		// player entered from the surface (i.e. through a door) with no stairs present.
		if (ev.woodFloor || ev.innStructure) {
			if (ev.enteredFromSurface && !ev.stairUp && !ev.stairDown)
				return new Classification(EnvironmentKind.INTERIOR_GROUND, 0.7, "interior_ground_evidence");
			return new Classification(EnvironmentKind.INTERIOR_UNKNOWN, 0.75, "interior_evidence");
		}

		// Not enough evidence (§7.2).
		return new Classification(EnvironmentKind.NON_SURFACE_UNKNOWN, 0.4, "insufficient_evidence");
	}
}
