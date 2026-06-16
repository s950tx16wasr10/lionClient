package haven;

/**
 * Pure world&lt;-&gt;screen projection for the Master Map viewport. Holds the pan center
 * ({@code viewCx, viewCy} in world tile units), the {@code zoom}, the per-tile pixel base
 * ({@code tileSize}), and the viewport rectangle in logical/widget pixels. No GL, no Widget — so
 * the renderer's geometry is unit-testable.
 *
 * <p>World units are TILES (one grid cell = one unit). The screen center pixel is the middle of
 * the viewport; a world coord maps to {@code center + (world - viewCenter) * tilePx}.
 *
 * <p>Tile edges are computed via {@link RectI#screenEdge} so that adjacent cells share the exact
 * same integer boundary (no seams, no overlaps), at any zoom.
 */
public final class MapTransform {
	public final double viewCx, viewCy;   // view center, world tile units
	public final double zoom;
	public final int tileSize;            // base px per tile at zoom 1.0
	public final int vx, vy, vw, vh;      // viewport rect, logical/widget px

	public MapTransform(double viewCx, double viewCy, double zoom, int tileSize, int vx, int vy, int vw, int vh) {
		this.viewCx = viewCx;
		this.viewCy = viewCy;
		this.zoom = zoom;
		this.tileSize = tileSize;
		this.vx = vx;
		this.vy = vy;
		this.vw = vw;
		this.vh = vh;
	}

	/** On-screen pixel size of one world tile. */
	public double tilePx() {
		return (tileSize * zoom);
	}

	/** Screen pixel the viewport center maps to (x). */
	public double centerX() {
		return (vx + vw / 2.0);
	}

	/** Screen pixel the viewport center maps to (y). */
	public double centerY() {
		return (vy + vh / 2.0);
	}

	/** World tile x -> screen x (rounded). Use {@link #tileEdgeX} for tile boundaries. */
	public int worldToScreenX(double wx) {
		return (RectI.screenEdge(wx, viewCx, centerX(), tilePx()));
	}

	/** World tile y -> screen y (rounded). */
	public int worldToScreenY(double wy) {
		return (RectI.screenEdge(wy, viewCy, centerY(), tilePx()));
	}

	/** Tile boundary at world x -> a single shared screen integer (seam-free). */
	public int tileEdgeX(double worldEdge) {
		return (RectI.screenEdge(worldEdge, viewCx, centerX(), tilePx()));
	}

	/** Tile boundary at world y -> a single shared screen integer (seam-free). */
	public int tileEdgeY(double worldEdge) {
		return (RectI.screenEdge(worldEdge, viewCy, centerY(), tilePx()));
	}

	/** Screen x -> world tile x (fractional). Inverse of {@link #worldToScreenX} (pre-rounding). */
	public double screenToWorldX(double sx) {
		double t = tilePx();
		return (t <= 0 ? viewCx : viewCx + (sx - centerX()) / t);
	}

	/** Screen y -> world tile y (fractional). */
	public double screenToWorldY(double sy) {
		double t = tilePx();
		return (t <= 0 ? viewCy : viewCy + (sy - centerY()) / t);
	}

	/** The on-screen rect a world tile cell (cgx,cgy) occupies, using shared edges so neighbours abut. */
	public RectI tileRect(int cgx, int cgy) {
		int sx0 = tileEdgeX(cgx),  sx1 = tileEdgeX(cgx + 1);
		int sy0 = tileEdgeY(cgy),  sy1 = tileEdgeY(cgy + 1);
		return (new RectI(sx0, sy0, sx1 - sx0, sy1 - sy0));
	}

	/** Viewport bounds as a RectI (logical/widget px). */
	public RectI viewport() {
		return (new RectI(vx, vy, vw, vh));
	}

	/** True if the cell's screen rect lies entirely outside the viewport (so it can be skipped). */
	public boolean cellOutside(int cgx, int cgy) {
		RectI r = tileRect(cgx, cgy);
		return (r.x1() <= vx || r.x0() >= vx + vw || r.y1() <= vy || r.y0() >= vy + vh);
	}
}
