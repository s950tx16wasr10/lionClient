package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tests for absolute cave-level propagation over the relative depth graph (handoff §6/§10.4). */
public class CaveLayerGraphTest {
	@Test
	public void surfaceAnchorThenDeeperLevels() {
		// 100 = cave entered from surface (Cave Level 1); each minehole down is +1.
		CaveLayerGraph g = new CaveLayerGraph();
		g.addEdge(100, 101, +1);
		g.addEdge(101, 102, +1);
		CaveLayerGraph.Result r = g.propagate(100, 1);
		assertEquals(Integer.valueOf(1), r.assigned.get(100L));
		assertEquals(Integer.valueOf(2), r.assigned.get(101L));
		assertEquals(Integer.valueOf(3), r.assigned.get(102L));
		assertTrue(r.conflicts.isEmpty());
	}

	@Test
	public void upTransitionIsShallower() {
		CaveLayerGraph g = new CaveLayerGraph();
		g.addEdge(100, 101, -1); // 101 one level shallower than 100
		CaveLayerGraph.Result r = g.propagate(100, 3);
		assertEquals(Integer.valueOf(2), r.assigned.get(101L));
	}

	@Test
	public void reverseEdgeTraversalResolvesShallowerFromDeeperSeed() {
		CaveLayerGraph g = new CaveLayerGraph();
		g.addEdge(100, 101, +1); // 101 deeper than 100
		CaveLayerGraph.Result r = g.propagate(101, 2);
		assertEquals(Integer.valueOf(1), r.assigned.get(100L)); // 100 = 101 - 1
	}

	@Test
	public void propagationBeyondRangeIsAConflict() {
		CaveLayerGraph g = new CaveLayerGraph();
		g.addEdge(100, 101, +1);
		CaveLayerGraph.Result r = g.propagate(100, 5); // 101 would be 6
		assertFalse(r.assigned.containsKey(101L));
		assertEquals(1, r.conflicts.size());
		assertEquals("out_of_range", r.conflicts.get(0).reason);
	}

	@Test
	public void contradictoryPathsAreAConflict() {
		CaveLayerGraph g = new CaveLayerGraph();
		g.addEdge(100, 101, +1);
		g.addEdge(100, 102, +1);
		g.addEdge(101, 102, +1); // 102 forced to both 2 (via 100) and 3 (via 101)
		CaveLayerGraph.Result r = g.propagate(100, 1);
		boolean mismatch = false;
		for (CaveLayerGraph.Conflict c : r.conflicts)
			if ("mismatch".equals(c.reason))
				mismatch = true;
		assertTrue("expected a mismatch conflict", mismatch);
	}

	@Test
	public void seedOutOfRangeIsRejected() {
		CaveLayerGraph g = new CaveLayerGraph();
		CaveLayerGraph.Result r = g.propagate(100, 6);
		assertTrue(r.assigned.isEmpty());
		assertEquals(1, r.conflicts.size());
	}
}
