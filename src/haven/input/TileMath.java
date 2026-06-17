package haven.input;

import haven.Coord;

/** Pure tile-snapping math for the assign-to-tile precision mode (no UI dependencies). */
public final class TileMath {
	private TileMath() {
	}

	/** Snap a map coordinate to the centre of the tile that contains it. Negative-safe. */
	public static Coord snap(Coord c, int tile) {
		int half = tile / 2;
		return new Coord(Math.floorDiv(c.x, tile) * tile + half, Math.floorDiv(c.y, tile) * tile + half);
	}
}
