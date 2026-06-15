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
		// A stair leading down marks an upper floor; otherwise, having entered from the surface
		// (through a door) marks the ground floor (an up-stair to rooms doesn't preclude that).
		if (ev.woodFloor || ev.innStructure) {
			if (ev.stairDown)
				return new Classification(EnvironmentKind.INTERIOR_UPPER, 0.8, "interior_upper_evidence");
			if (ev.enteredFromSurface)
				return new Classification(EnvironmentKind.INTERIOR_GROUND, 0.75, "interior_ground_evidence");
			return new Classification(EnvironmentKind.INTERIOR_UNKNOWN, 0.75, "interior_evidence");
		}

		// Cellar: the cellar stairs themselves; OR a non-wood floor reached from inside a building
		// (a building cellar — even one with a mine-like floor, §5.3); OR stone floor + a stair up.
		// All checked before cave so a building cellar never reads as a cave.
		if (ev.cellarStructure)
			return new Classification(EnvironmentKind.CELLAR, 0.85, "cellar_evidence");
		if ((ev.mineFloor || ev.stoneFloor) && ev.enteredFromInterior)
			return new Classification(EnvironmentKind.CELLAR, 0.7, "cellar_from_interior");
		if (ev.stoneFloor && ev.stairUp)
			return new Classification(EnvironmentKind.CELLAR, 0.65, "cellar_evidence");

		// Cave: a cave transition object (minehole/ladder), or a mine floor NOT reached from a
		// building (§5.6/§7.6). Both stay in layer 99 (CAVE_UNKNOWN) — non-committable.
		if (ev.caveTransition)
			return new Classification(EnvironmentKind.CAVE_UNKNOWN, 0.85, "cave_evidence");
		if (ev.mineFloor)
			return new Classification(EnvironmentKind.CAVE_UNKNOWN, 0.8, "cave_evidence");

		// Not enough evidence (§7.2).
		return new Classification(EnvironmentKind.NON_SURFACE_UNKNOWN, 0.4, "insufficient_evidence");
	}
}
