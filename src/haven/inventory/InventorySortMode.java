package haven.inventory;

/** Sort order for same-resource inventory bulk actions (transfer/drop all of a kind). */
public enum InventorySortMode {
	/** Preserve existing order. */
	NONE,
	/** Lowest quality first. */
	QUALITY_ASC,
	/** Highest quality first. */
	QUALITY_DESC;
}
