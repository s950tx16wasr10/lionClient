package haven.geoloc;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure absolute-cave-level propagation over the relative depth graph (live-probe handoff §6).
 * Nodes are cave segments/islands; an edge {@code A -> B} with {@code deltaDepth = +1} means B is
 * one level deeper than A. Edges come only from <em>verified</em> minehole/ladder transitions —
 * never teleports (§6.7). Given one node's absolute level (e.g. a cave entered directly from the
 * surface is Cave Level 1, §6.5), {@link #propagate} assigns the rest by BFS and records conflicts
 * (a level forced outside 1..5, or a node reached with two different values). No I/O — the store
 * loads edges into this and writes resolved levels back; the algorithm itself is unit-testable.
 *
 * <p>Edges are symmetric: adding {@code A->B (+1)} also lets B reach A at {@code -1}.
 */
public final class CaveLayerGraph {
	public static final int MIN_LEVEL = MapLayer.CAVE_1; // 1
	public static final int MAX_LEVEL = MapLayer.CAVE_5; // 5

	/** A propagation conflict: {@code attempted} level for {@code nodeId} clashed with reality. */
	public static final class Conflict {
		public final long nodeId;
		public final int attempted;
		public final Integer existing; // null when the clash is purely out-of-range
		public final String reason;    // "out_of_range" | "mismatch"

		Conflict(long nodeId, int attempted, Integer existing, String reason) {
			this.nodeId = nodeId;
			this.attempted = attempted;
			this.existing = existing;
			this.reason = reason;
		}
	}

	/** Result of a propagation: resolved node->level assignments and any conflicts found. */
	public static final class Result {
		public final Map<Long, Integer> assigned;
		public final List<Conflict> conflicts;

		Result(Map<Long, Integer> assigned, List<Conflict> conflicts) {
			this.assigned = assigned;
			this.conflicts = conflicts;
		}
	}

	private final Map<Long, List<long[]>> adj = new HashMap<Long, List<long[]>>(); // node -> [neighbor, delta]

	/** Add a verified relative-depth edge ({@code to} is {@code deltaDepth} levels below {@code from}). */
	public void addEdge(long from, long to, int deltaDepth) {
		neighbors(from).add(new long[] {to, deltaDepth});
		neighbors(to).add(new long[] {from, -deltaDepth});
	}

	private List<long[]> neighbors(long node) {
		List<long[]> l = adj.get(node);
		if (l == null) {
			l = new ArrayList<long[]>();
			adj.put(node, l);
		}
		return l;
	}

	/**
	 * Assign absolute cave levels starting from {@code seedNode} fixed at {@code seedAbsoluteLevel}
	 * (must be 1..5), spreading through the relative edges (§6.13).
	 */
	public Result propagate(long seedNode, int seedAbsoluteLevel) {
		Map<Long, Integer> assigned = new HashMap<Long, Integer>();
		List<Conflict> conflicts = new ArrayList<Conflict>();
		if (seedAbsoluteLevel < MIN_LEVEL || seedAbsoluteLevel > MAX_LEVEL) {
			conflicts.add(new Conflict(seedNode, seedAbsoluteLevel, null, "out_of_range"));
			return new Result(assigned, conflicts);
		}
		assigned.put(seedNode, seedAbsoluteLevel);
		ArrayDeque<Long> queue = new ArrayDeque<Long>();
		queue.add(seedNode);
		while (!queue.isEmpty()) {
			long node = queue.poll();
			int base = assigned.get(node);
			List<long[]> edges = adj.get(node);
			if (edges == null)
				continue;
			for (long[] e : edges) {
				long target = e[0];
				int candidate = base + (int) e[1];
				if (candidate < MIN_LEVEL || candidate > MAX_LEVEL) {
					conflicts.add(new Conflict(target, candidate, assigned.get(target), "out_of_range"));
					continue;
				}
				Integer existing = assigned.get(target);
				if (existing == null) {
					assigned.put(target, candidate);
					queue.add(target);
				} else if (existing.intValue() != candidate) {
					conflicts.add(new Conflict(target, candidate, existing, "mismatch"));
				}
			}
		}
		return new Result(assigned, conflicts);
	}
}
