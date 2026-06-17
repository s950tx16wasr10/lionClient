package haven.overview;

import haven.Coord;

/** Immutable snapshot of one nearby player for the overview list. */
public final class OverviewEntry {
	public final int gobId;
	public final String displayName; // null when unknown
	public final boolean known;
	public final boolean hostile;
	public final int kinGroup; // -1 when unknown
	public final int distanceTiles;
	public final Coord gobCoord; // may be null

	public OverviewEntry(int gobId, String displayName, boolean known, boolean hostile, int kinGroup, int distanceTiles,
			Coord gobCoord) {
		this.gobId = gobId;
		this.displayName = displayName;
		this.known = known;
		this.hostile = hostile;
		this.kinGroup = kinGroup;
		this.distanceTiles = distanceTiles;
		this.gobCoord = gobCoord;
	}

	/** Display label: the kin name when known, otherwise "Unknown". */
	public String label() {
		return ((known) && (displayName != null) && !displayName.isEmpty()) ? displayName : "Unknown";
	}
}
