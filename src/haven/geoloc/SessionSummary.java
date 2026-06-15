package haven.geoloc;

/**
 * Read-only summary of a local map session for the Master Map "Sessions" mode. Lets the player
 * browse their own recorded sessions even when none are anchored into a global map (groups-tags
 * handoff context: local data must remain reachable without a global session).
 */
public final class SessionSummary {
	public final long id;
	public final String characterName;
	public final String accountLabel;
	public final long startedAt;
	public final Long endedAt;     // null while the session is still open
	public final int tileCount;    // observed tiles recorded in the session
	public final boolean anchored; // resolved to the global map at least once

	public SessionSummary(long id, String characterName, String accountLabel, long startedAt, Long endedAt,
	                      int tileCount, boolean anchored) {
		this.id = id;
		this.characterName = characterName;
		this.accountLabel = accountLabel;
		this.startedAt = startedAt;
		this.endedAt = endedAt;
		this.tileCount = tileCount;
		this.anchored = anchored;
	}
}
