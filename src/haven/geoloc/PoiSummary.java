package haven.geoloc;

/**
 * Read-only summary of a POI for the Master Map "Marks" mode browser/inspector (groups-tags
 * handoff §4.1/§11). Carries the effective group (user override first, else catalog default) and
 * a comma-joined tag slug list so the UI can show and filter by group/tag without extra queries.
 */
public final class PoiSummary {
	public final long id;
	public final String label;       // display name, else a name derived from the resource
	public final String resource;
	public final int layerId;
	public final Integer ferineX, ferineY; // null when the POI is not yet globally anchored
	public final String groupName;   // effective group display name, or null
	public final String groupSlug;   // effective group slug, or null
	public final String tags;        // comma-joined tag slugs, or ""
	public final String privacy;
	public final boolean exportable;

	public PoiSummary(long id, String label, String resource, int layerId, Integer ferineX, Integer ferineY,
	                  String groupName, String groupSlug, String tags, String privacy, boolean exportable) {
		this.id = id;
		this.label = label;
		this.resource = resource;
		this.layerId = layerId;
		this.ferineX = ferineX;
		this.ferineY = ferineY;
		this.groupName = groupName;
		this.groupSlug = groupSlug;
		this.tags = (tags == null) ? "" : tags;
		this.privacy = privacy;
		this.exportable = exportable;
	}

	/** Lower-cased haystack of label + resource + group + tags for the global quick search. */
	public String searchText() {
		StringBuilder b = new StringBuilder();
		if (label != null) b.append(label).append(' ');
		if (resource != null) b.append(resource).append(' ');
		if (groupName != null) b.append(groupName).append(' ');
		b.append(tags);
		return b.toString().toLowerCase();
	}
}
