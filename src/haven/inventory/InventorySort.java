package haven.inventory;

/**
 * Pure, headless-testable quality ordering for same-resource inventory actions.
 *
 * <p>Extracted from {@code Inventory}'s inline comparators so the ordering can be unit
 * tested without constructing live {@code Item} widgets. The result has the same sign as
 * the legacy {@code q1 - q2} / {@code q2 - q1} comparisons but is overflow-safe.
 */
public final class InventorySort {
	private InventorySort() {
	}

	/**
	 * Compare two item qualities under {@code mode}.
	 *
	 * @return negative if {@code qa} should sort before {@code qb}, positive if after, 0 if
	 *         equal under the mode. {@link InventorySortMode#NONE} always returns 0.
	 */
	public static int compare(int qa, int qb, InventorySortMode mode) {
		switch (mode) {
		case QUALITY_ASC:
			return Integer.compare(qa, qb);
		case QUALITY_DESC:
			return Integer.compare(qb, qa);
		case NONE:
		default:
			return 0;
		}
	}
}
