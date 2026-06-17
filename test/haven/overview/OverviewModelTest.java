package haven.overview;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** Pure tests for overview filtering + sorting. */
public class OverviewModelTest {
	private static OverviewEntry e(String name, boolean known, boolean hostile, int group, int dist) {
		return new OverviewEntry(dist, name, known, hostile, group, dist, null);
	}

	@Test
	public void sortClosest() {
		List<OverviewEntry> in = Arrays.asList(e("a", true, false, 1, 30), e("b", true, false, 1, 10),
				e("c", true, false, 1, 20));
		List<OverviewEntry> out = OverviewModel.arrange(in, OverviewSort.CLOSEST, false, true);
		assertEquals(10, out.get(0).distanceTiles);
		assertEquals(20, out.get(1).distanceTiles);
		assertEquals(30, out.get(2).distanceTiles);
	}

	@Test
	public void sortFurthest() {
		List<OverviewEntry> in = Arrays.asList(e("a", true, false, 1, 30), e("b", true, false, 1, 10));
		List<OverviewEntry> out = OverviewModel.arrange(in, OverviewSort.FURTHEST, false, true);
		assertEquals(30, out.get(0).distanceTiles);
		assertEquals(10, out.get(1).distanceTiles);
	}

	@Test
	public void sortAlphabeticalIgnoresCase() {
		List<OverviewEntry> in = Arrays.asList(e("Charlie", true, false, 1, 1), e("alice", true, false, 1, 2),
				e("Bob", true, false, 1, 3));
		List<OverviewEntry> out = OverviewModel.arrange(in, OverviewSort.ALPHABETICAL, false, true);
		assertEquals("alice", out.get(0).displayName);
		assertEquals("Bob", out.get(1).displayName);
		assertEquals("Charlie", out.get(2).displayName);
	}

	@Test
	public void hostileOnlyKeepsOnlyRed() {
		List<OverviewEntry> in = Arrays.asList(e("friend", true, false, 1, 1), e("enemy", true, true, 2, 2));
		List<OverviewEntry> out = OverviewModel.arrange(in, OverviewSort.CLOSEST, true, true);
		assertEquals(1, out.size());
		assertEquals("enemy", out.get(0).displayName);
	}

	@Test
	public void hideUnknownDropsUnknowns() {
		List<OverviewEntry> in = Arrays.asList(e("known", true, false, 1, 1), e(null, false, false, -1, 2));
		List<OverviewEntry> out = OverviewModel.arrange(in, OverviewSort.CLOSEST, false, false);
		assertEquals(1, out.size());
		assertEquals("known", out.get(0).displayName);
	}

	@Test
	public void showUnknownKeepsThem() {
		List<OverviewEntry> in = Arrays.asList(e("known", true, false, 1, 1), e(null, false, false, -1, 2));
		List<OverviewEntry> out = OverviewModel.arrange(in, OverviewSort.CLOSEST, false, true);
		assertEquals(2, out.size());
	}
}
