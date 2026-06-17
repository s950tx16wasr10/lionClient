package haven.alerts;

/**
 * Unified alert categories: nearby players (unknown/red), combat aggro, and beasts/forage.
 * They share one seen-set and one volume.
 *
 * <p>Death and timer alerts are intentionally absent: LionClient exposes no death-pose
 * signal and has no Timer class, so there is no event to fire them from.
 */
public enum AlertType {
	PLAYER_UNKNOWN, PLAYER_RED, AGGRO, TROLL, BEAR, RAM, BLUEBELL, FLOTSAM, PEARL;
}
