package haven;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import org.junit.Test;

import haven.inventory.InventorySort;
import haven.inventory.InventorySortMode;

/** Pure tests for same-resource inventory quality ordering (the helper Inventory delegates to). */
public class InventorySameItemTest {
	private static Comparator<Integer> by(final InventorySortMode mode) {
		return new Comparator<Integer>() {
			public int compare(Integer a, Integer b) {
				return InventorySort.compare(a, b, mode);
			}
		};
	}

	@Test
	public void ascendingOrdersLowToHigh() {
		assertTrue(InventorySort.compare(5, 10, InventorySortMode.QUALITY_ASC) < 0);
		assertTrue(InventorySort.compare(10, 5, InventorySortMode.QUALITY_ASC) > 0);
		assertEquals(0, InventorySort.compare(7, 7, InventorySortMode.QUALITY_ASC));
	}

	@Test
	public void descendingOrdersHighToLow() {
		assertTrue(InventorySort.compare(10, 5, InventorySortMode.QUALITY_DESC) < 0);
		assertTrue(InventorySort.compare(5, 10, InventorySortMode.QUALITY_DESC) > 0);
	}

	@Test
	public void noneKeepsOrder() {
		assertEquals(0, InventorySort.compare(3, 99, InventorySortMode.NONE));
	}

	@Test
	public void sortsAscending() {
		List<Integer> qs = new ArrayList<Integer>(Arrays.asList(30, 10, 20, 10));
		Collections.sort(qs, by(InventorySortMode.QUALITY_ASC));
		assertEquals(Arrays.asList(10, 10, 20, 30), qs);
	}

	@Test
	public void sortsDescending() {
		List<Integer> qs = new ArrayList<Integer>(Arrays.asList(30, 10, 20));
		Collections.sort(qs, by(InventorySortMode.QUALITY_DESC));
		assertEquals(Arrays.asList(30, 20, 10), qs);
	}

	@Test
	public void missingQualityZeroSortsFirstAscending() {
		// Item.q defaults to 0 for unparsed items; ascending must place them first, not crash.
		List<Integer> qs = new ArrayList<Integer>(Arrays.asList(15, 0, 5));
		Collections.sort(qs, by(InventorySortMode.QUALITY_ASC));
		assertEquals(Arrays.asList(0, 5, 15), qs);
	}
}
