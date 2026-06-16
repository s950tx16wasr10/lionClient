package haven;

/**
 * World&lt;-&gt;screen projection for the Master Map viewport, modelled as ONE rigid integer canvas
 * (the way the in-game MiniMap pans its tiles as a single surface, not as independently-placed
 * quads). It holds an integer per-grid pixel size ({@code tilePx}) and an integer screen
 * {@code origin} = the pixel that world grid (0,0) maps to. Every tile then lands at
 * {@code origin + grid*tilePx} with the EXACT SAME integer {@code tilePx} width, so:
 *
 * <ul>
 *   <li>adjacent tiles share the exact same boundary ({@code origin+(x+1)*tilePx}) — no seams, no
 *       overlaps, and crucially no per-tile &plusmn;1px width wobble that makes the map shimmer/
 *       "resize" while panning;</li>
 *   <li>panning only moves {@code origin} (one rounding for the whole canvas), so the surface
 *       translates as one rigid unit in 1px steps — no jitter;</li>
 *   <li>zooming only changes {@code tilePx}, so the whole canvas rescales uniformly.</li>
 * </ul>
 *
 * <p>No GL, no Widget — pure unit-testable geometry. Tiles are drawn by blitting each grid texture
 * into its {@link #tileRect}; {@code Tex.crender} clips the oversized edge tiles to the viewport so
 * the content always reaches the frame (no breathing margin) without any GL scissor or scale matrix.
 */
public final class MapTransform {
	public final double viewCx, viewCy;   // view center, world grid units
	public final double zoom;
	public final int tileSize;            // base px per grid at zoom 1.0 (the tile image width)
	public final int vx, vy, vw, vh;      // viewport rect, logical/widget px

	private final int tpx;                // integer px per grid unit (uniform across the whole canvas)
	private final int originX, originY;   // screen px that world grid (0,0) maps to (single rounding)

	public MapTransform(double viewCx, double viewCy, double zoom, int tileSize, int vx, int vy, int vw, int vh) {
		this.viewCx = viewCx;
		this.viewCy = viewCy;
		this.zoom = zoom;
		this.tileSize = tileSize;
		this.vx = vx;
		this.vy = vy;
		this.vw = vw;
		this.vh = vh;
		this.tpx = Math.max(1, (int) Math.round(tileSize * zoom));
		// One rounding for the entire canvas: where grid (0,0) sits on screen. All tile/edge/marker
		// positions derive from this, so the whole surface moves rigidly when viewCx/viewCy change.
		this.originX = (int) Math.round(centerX() - viewCx * tpx);
		this.originY = (int) Math.round(centerY() - viewCy * tpx);
	}

	/** On-screen pixel size of one world grid (integer; uniform for every tile). */
	public double tilePx() {
		return (tpx);
	}

	/** Screen pixel the viewport center maps to (x). */
	public double centerX() {
		return (vx + vw / 2.0);
	}

	/** Screen pixel the viewport center maps to (y). */
	public double centerY() {
		return (vy + vh / 2.0);
	}

	/** World grid x -> screen x. Integer grid coords land exactly on {@code origin + x*tilePx}. */
	public int worldToScreenX(double wx) {
		return (originX + (int) Math.round(wx * tpx));
	}

	/** World grid y -> screen y. */
	public int worldToScreenY(double wy) {
		return (originY + (int) Math.round(wy * tpx));
	}

	/** Tile boundary at world x -> a single shared screen integer (seam-free, uniform spacing). */
	public int tileEdgeX(double worldEdge) {
		return (originX + (int) Math.round(worldEdge * tpx));
	}

	/** Tile boundary at world y -> a single shared screen integer. */
	public int tileEdgeY(double worldEdge) {
		return (originY + (int) Math.round(worldEdge * tpx));
	}

	/** Screen x -> world grid x (fractional). Inverse of the canvas mapping. */
	public double screenToWorldX(double sx) {
		return ((sx - originX) / (double) tpx);
	}

	/** Screen y -> world grid y (fractional). */
	public double screenToWorldY(double sy) {
		return ((sy - originY) / (double) tpx);
	}

	/**
	 * The on-screen rect a world grid cell (cgx,cgy) occupies: {@code origin + grid*tilePx} with the
	 * uniform integer {@code tilePx} size, so neighbours abut exactly and no tile ever changes width.
	 */
	public RectI tileRect(int cgx, int cgy) {
		return (new RectI(originX + cgx * tpx, originY + cgy * tpx, tpx, tpx));
	}

	/** Viewport bounds as a RectI (logical/widget px). */
	public RectI viewport() {
		return (new RectI(vx, vy, vw, vh));
	}

	/** True if the cell's screen rect lies entirely outside the viewport (so it can be skipped). */
	public boolean cellOutside(int cgx, int cgy) {
		int x0 = originX + cgx * tpx, y0 = originY + cgy * tpx;
		return (x0 + tpx <= vx || x0 >= vx + vw || y0 + tpx <= vy || y0 >= vy + vh);
	}
}
