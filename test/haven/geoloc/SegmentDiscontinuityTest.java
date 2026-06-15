package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import haven.Coord;

import org.junit.Test;

/** Unit tests for the pure teleport/discontinuity detector (report §9.4). */
public class SegmentDiscontinuityTest {
	private static final int T = SegmentDiscontinuity.DEFAULT_JUMP_THRESHOLD_TILES;

	@Test
	public void noBaselineMeansNoSplit() {
		assertNull(SegmentDiscontinuity.detect(null, 0, new Coord(10, 10), 0, false, T));
	}

	@Test
	public void normalWalkContinuesSegment() {
		assertNull(SegmentDiscontinuity.detect(new Coord(100, 100), 0, new Coord(110, 105), 0, false, T));
	}

	@Test
	public void largeJumpIsTeleport() {
		assertEquals(SegmentDiscontinuity.TELEPORT_DETECTED,
			SegmentDiscontinuity.detect(new Coord(100, 100), 0, new Coord(100, 201), 0, false, T));
	}

	@Test
	public void layerTransitionSplits() {
		assertEquals(SegmentDiscontinuity.LAYER_CHANGED,
			SegmentDiscontinuity.detect(new Coord(100, 100), MapLayer.SURFACE, new Coord(101, 100), MapLayer.NON_SURFACE_UNKNOWN, false, T));
	}

	@Test
	public void layerChangeTakesPriorityOverJump() {
		assertEquals(SegmentDiscontinuity.LAYER_CHANGED,
			SegmentDiscontinuity.detect(new Coord(0, 0), MapLayer.SURFACE, new Coord(500, 500), MapLayer.CAVE_1, false, T));
	}

	@Test
	public void pendingTeleportSplitsOnAnyMove() {
		assertEquals(SegmentDiscontinuity.TELEPORT_DETECTED,
			SegmentDiscontinuity.detect(new Coord(100, 100), 0, new Coord(101, 100), 0, true, T));
	}

	@Test
	public void pendingTeleportWithoutMovementDoesNotSplit() {
		assertNull(SegmentDiscontinuity.detect(new Coord(100, 100), 0, new Coord(100, 100), 0, true, T));
	}

	@Test
	public void thresholdBoundaryIsInclusiveForContinuity() {
		assertNull(SegmentDiscontinuity.detect(new Coord(0, 0), 0, new Coord(T, 0), 0, false, T));
		assertEquals(SegmentDiscontinuity.TELEPORT_DETECTED,
			SegmentDiscontinuity.detect(new Coord(0, 0), 0, new Coord(T + 1, 0), 0, false, T));
	}
}
