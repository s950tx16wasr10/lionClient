package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tests for environment classification from visible evidence (live-probe handoff §7/§10.3). */
public class EnvironmentClassifierTest {
	private static EnvironmentEvidence ev(boolean mnmPresent) {
		EnvironmentEvidence e = new EnvironmentEvidence();
		e.markMnm(mnmPresent);
		return e;
	}

	@Test
	public void surfaceFromMnmPresent() {
		EnvironmentClassifier.Classification c = EnvironmentClassifier.classify(ev(true));
		assertEquals(EnvironmentKind.SURFACE, c.kind);
		assertEquals(MapLayer.SURFACE, c.kind.layerId);
		assertTrue(c.kind.isGloballyCommitAllowed());
	}

	@Test
	public void woodFloorIsInteriorNotCave() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-wood/floor-wood");
		EnvironmentKind k = EnvironmentClassifier.classify(e).kind;
		assertTrue("interior", k == EnvironmentKind.INTERIOR_UNKNOWN || k == EnvironmentKind.INTERIOR_GROUND);
		assertFalse("not committable", k.isGloballyCommitAllowed());
	}

	@Test
	public void woodFloorWithStairDownIsUpper() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-wood/floor-wood");
		e.addGob("gfx/arch/stairs-inn-d");
		assertEquals(EnvironmentKind.INTERIOR_UPPER, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void stairsCellarIsCellar() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-stone/stone");
		e.addGob("gfx/arch/stairs-cellar");
		assertEquals(EnvironmentKind.CELLAR, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void woodFloorWithCellarDoorIsStillInterior() {
		// Live regression: an inn ground floor has both an up-stair and a cellar DOOR nearby; it
		// must classify as interior, not cellar (the door is the cellar entrance, not the cellar).
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-wood/floor-wood");
		e.addGob("gfx/arch/stairs-inn");
		e.addGob("gfx/arch/door-cellar");
		EnvironmentKind k = EnvironmentClassifier.classify(e).kind;
		assertTrue("interior, not cellar", k == EnvironmentKind.INTERIOR_UNKNOWN || k == EnvironmentKind.INTERIOR_GROUND);
	}

	@Test
	public void cellarStairsOverrideMineFloor() {
		// Live regression: an inn cellar has a mine-like floor + cellar stairs -> CELLAR, not cave.
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-mine/mine");
		e.addGob("gfx/arch/stairs-cellar");
		assertEquals(EnvironmentKind.CELLAR, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void mineFloorIsCaveUnknownAndNonCommittable() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-mine/mine");
		EnvironmentClassifier.Classification c = EnvironmentClassifier.classify(e);
		assertEquals(EnvironmentKind.CAVE_UNKNOWN, c.kind);
		assertEquals(MapLayer.NON_SURFACE_UNKNOWN, c.kind.layerId); // unresolved cave stays in layer 99
		assertFalse(c.kind.isGloballyCommitAllowed());
	}

	@Test
	public void mineFloorReachedFromInteriorIsCellarNotCave() {
		// Residual edge case: a building cellar with a mine-like floor, cellar-stairs out of view,
		// but reached from inside the building -> Cellar (not Cave), via entry context (§5.3).
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-mine/mine");
		e.markEntry(false, true); // entered from inside a building
		assertEquals(EnvironmentKind.CELLAR, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void mineFloorReachedFromSurfaceIsCave() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-mine/mine");
		e.markEntry(true, false); // descended from the surface (a minehole)
		assertEquals(EnvironmentKind.CAVE_UNKNOWN, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void groundFloorEnteredFromSurfaceIsGround() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-wood/floor-wood");
		e.addGob("gfx/arch/stairs-inn"); // up-stairs to rooms doesn't preclude the ground floor
		e.markEntry(true, false);
		assertEquals(EnvironmentKind.INTERIOR_GROUND, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void mineholeTransitionIsCave() {
		EnvironmentEvidence e = ev(false);
		e.addGob("gfx/terobjs/mining/minehole");
		assertEquals(EnvironmentKind.CAVE_UNKNOWN, EnvironmentClassifier.classify(e).kind);
	}

	@Test
	public void insufficientEvidenceStaysNonSurfaceUnknown() {
		EnvironmentKind k = EnvironmentClassifier.classify(ev(false)).kind;
		assertEquals(EnvironmentKind.NON_SURFACE_UNKNOWN, k);
		assertFalse(k.isGloballyCommitAllowed());
	}

	@Test
	public void evidenceRowsAreRecordedForPersistence() {
		EnvironmentEvidence e = ev(false);
		e.addTile("gfx/tiles/floor-wood/floor-wood");
		e.addGob("gfx/arch/stairs-inn-d");
		assertTrue(e.records().size() >= 3); // mnm_null + tile + gob
	}
}
