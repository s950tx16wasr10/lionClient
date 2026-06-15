package haven.geoloc;

import haven.Coord;

/**
 * Pure teleport / position-discontinuity decision (master-map report §9). Given the player's
 * previous and current position + layer (and whether a travel action is pending), decides
 * whether continuity is broken and, if so, why — so a new {@code map_position_segment} should
 * begin. No client state, no I/O: trivially unit-testable; thresholds are tunable.
 *
 * <p>Signals (report §9.4): an explicit pending travel action followed by any move, a player
 * coordinate jump beyond the normal-movement threshold, and a layer transition
 * (surface&harr;cave, or between cave layers). Grid-adjacency and loading/black-screen signals
 * are folded into the coordinate-jump test for now.
 */
public final class SegmentDiscontinuity {
	// Start reasons (§9.2).
	public static final String LOGIN = "login";
	public static final String TELEPORT_DETECTED = "teleport_detected";
	public static final String LAYER_CHANGED = "layer_changed";
	public static final String MANUAL_SPLIT = "manual_split";
	public static final String ANCHOR_RESET = "anchor_reset";
	public static final String UNKNOWN_DISCONTINUITY = "unknown_discontinuity";

	// End reasons (§9.3).
	public static final String LOGOUT = "logout";
	public static final String ANCHOR_LOST = "anchor_lost";
	public static final String CLIENT_SHUTDOWN = "client_shutdown";

	/** Player tile-coord jump beyond this (Chebyshev distance) is treated as a teleport (§9.4). */
	public static final int DEFAULT_JUMP_THRESHOLD_TILES = 64;

	private SegmentDiscontinuity() {
	}

	/**
	 * Decide whether moving from {@code (prevTile, prevLayer)} to {@code (curTile, curLayer)}
	 * breaks position continuity.
	 *
	 * @param prevTile       player tile coord of the last sample, or null if none yet
	 * @param prevLayer      layer of the last sample ({@link MapLayer})
	 * @param curTile        player tile coord now (null = unknown, treated as no decision)
	 * @param curLayer       layer now
	 * @param pendingTeleport true if the user selected a travel destination and we await the move
	 * @param jumpThreshold  Chebyshev tile distance above which a move is a teleport
	 * @return the new segment's start reason, or {@code null} to continue the current segment
	 */
	public static String detect(Coord prevTile, int prevLayer, Coord curTile, int curLayer,
	                            boolean pendingTeleport, int jumpThreshold) {
		if (curTile == null || prevTile == null)
			return null; // no baseline / unknown position -> no decision
		if (curLayer != prevLayer)
			return LAYER_CHANGED;
		int cheb = Math.max(Math.abs(curTile.x - prevTile.x), Math.abs(curTile.y - prevTile.y));
		if (pendingTeleport && cheb > 0)
			return TELEPORT_DETECTED; // confirmed travel action + any movement
		if (cheb > jumpThreshold)
			return TELEPORT_DETECTED; // unexplained large jump
		return null;
	}
}
