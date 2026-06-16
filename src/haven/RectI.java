package haven;

/**
 * Minimal integer rectangle (x, y, w, h) used by the Master Map viewport for clip bounds and
 * extent math. Top-left origin, in logical/widget pixels. Immutable.
 *
 * <p>This class also exposes the static <em>tile-edge</em> math the scene renderer uses to lay
 * adjacent tiles down with no seams: {@link #screenEdge(double, double, double)} computes a tile
 * boundary as a single rounded screen coordinate so that the right edge of tile <code>x</code>
 * is, by construction, the same integer as the left edge of tile <code>x+1</code> (and likewise
 * for vertical edges). Kept here (not buried in the renderer) so it is unit-testable without GL.
 */
public final class RectI {
	public final int x, y, w, h;

	public RectI(int x, int y, int w, int h) {
		this.x = x;
		this.y = y;
		this.w = w;
		this.h = h;
	}

	public int x0() { return (x); }
	public int y0() { return (y); }
	public int x1() { return (x + w); }
	public int y1() { return (y + h); }
	public boolean isEmpty() { return (w <= 0 || h <= 0); }

	/** Intersection of this rect with {@code o}; may be empty (w/h &lt;= 0). */
	public RectI intersect(RectI o) {
		int nx0 = Math.max(x, o.x), ny0 = Math.max(y, o.y);
		int nx1 = Math.min(x1(), o.x1()), ny1 = Math.min(y1(), o.y1());
		return (new RectI(nx0, ny0, nx1 - nx0, ny1 - ny0));
	}

	public boolean contains(Coord c) {
		return (c != null && c.x >= x && c.x < x + w && c.y >= y && c.y < y + h);
	}

	public boolean contains(int px, int py) {
		return (px >= x && px < x + w && py >= y && py < y + h);
	}

	/**
	 * Project a world tile boundary to a single integer screen coordinate. {@code worldEdge} is the
	 * tile boundary in world tile units; {@code center} is the screen pixel the {@code viewCenter}
	 * world coord maps to; {@code tilePx} is the on-screen size of one world tile in pixels.
	 *
	 * <p>Both neighbouring tiles ask for the SAME boundary value (e.g. tile x's right and tile
	 * x+1's left both call this with worldEdge = x+1), so the returned integer is identical for
	 * both — that is what guarantees zero-gap, zero-overlap seams. Always round (not floor on one
	 * side and ceil on the other).
	 */
	public static int screenEdge(double worldEdge, double worldCenter, double centerPx, double tilePx) {
		return ((int) Math.round(centerPx + (worldEdge - worldCenter) * tilePx));
	}

	public String toString() {
		return ("RectI[" + x + "," + y + " " + w + "x" + h + "]");
	}
}
