package haven.overview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Pure filtering + sorting of nearby-player entries (no UI dependencies, headless-testable). */
public final class OverviewModel {
	private OverviewModel() {
	}

	/** Filter (hostile-only / hide-unknown) then sort a snapshot. Returns a new list. */
	public static List<OverviewEntry> arrange(List<OverviewEntry> entries, OverviewSort sort, boolean hostileOnly,
			boolean showUnknown) {
		List<OverviewEntry> out = new ArrayList<OverviewEntry>();
		for (OverviewEntry e : entries) {
			if (hostileOnly && !e.hostile)
				continue;
			if (!showUnknown && !e.known)
				continue;
			out.add(e);
		}
		Collections.sort(out, comparator(sort));
		return out;
	}

	static Comparator<OverviewEntry> comparator(final OverviewSort sort) {
		return new Comparator<OverviewEntry>() {
			public int compare(OverviewEntry a, OverviewEntry b) {
				switch (sort) {
				case CLOSEST:
					return Integer.compare(a.distanceTiles, b.distanceTiles);
				case FURTHEST:
					return Integer.compare(b.distanceTiles, a.distanceTiles);
				case ALPHABETICAL:
					return name(a).compareToIgnoreCase(name(b));
				case KIN_GROUP:
					return Integer.compare(a.kinGroup, b.kinGroup);
				default:
					return 0;
				}
			}
		};
	}

	private static String name(OverviewEntry e) {
		return (e.displayName == null) ? "" : e.displayName;
	}
}
