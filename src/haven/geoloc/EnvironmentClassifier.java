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

		// A wood floor (or an inn/interior stair) is definitively a BUILDING interior — never a
		// cellar or cave — so it takes priority (a cellar entrance door on the ground floor must
		// not turn the ground floor into a "cellar"; live-probe correction). §5.2/§7.3/§7.4.
		if (ev.woodFloor || ev.innStructure) {
			if (ev.stairDown)
				return new Classification(EnvironmentKind.INTERIOR_UPPER, 0.8, "interior_upper_evidence");
			if (ev.enteredFromSurface && !ev.stairUp)
				return new Classification(EnvironmentKind.INTERIOR_GROUND, 0.7, "interior_ground_evidence");
			return new Classification(EnvironmentKind.INTERIOR_UNKNOWN, 0.75, "interior_evidence");
		}

		// Cellar: a cellar structure (the cellar stairs), or stone floor + a stair up (§5.3/§7.5).
		// Checked before cave so a building cellar with a mine-like floor stays a cellar.
		if (ev.cellarStructure || (ev.stoneFloor && ev.stairUp))
			return new Classification(EnvironmentKind.CELLAR,
					ev.cellarStructure ? 0.85 : 0.65, "cellar_evidence");

		// Cave: mine floor or a cave transition object, with no building/cellar context (§5.6/§7.6).
		if (ev.mineFloor || ev.caveTransition)
			return new Classification(EnvironmentKind.CAVE_UNKNOWN,
					(ev.mineFloor && ev.caveTransition) ? 0.9 : 0.8, "cave_evidence");

		// Not enough evidence (§7.2).
		return new Classification(EnvironmentKind.NON_SURFACE_UNKNOWN, 0.4, "insufficient_evidence");
	}
}
