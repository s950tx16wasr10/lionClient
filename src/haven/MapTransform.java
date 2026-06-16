package haven;

/**
 * World&lt;-&gt;screen projection for the Master Map viewport, modelled as ONE g.scale canvas — the
 * exact technique the in-game {@link MiniMap} uses to pan its tiles as a single surface. The terrain
 * tiles are NOT placed as independently-scaled destination rects (that resamples every detailed tile
 * per frame, so the surface shimmers/"swims" while panning); instead {@link MapSceneRenderer} draws
 * every tile at its NATIVE pixel size inside a child {@code GOut} under one {@code glScale} matrix,
 * and a sub-tile {@code glTranslate} gives smooth sub-pixel pan at high zoom.
 *
 * <p>The canvas parameters are computed here once and shared so the OVERLAYS (claims, markers, grid
 * lines, you-are-here) and the click/hover hit-tests project to the very same place the canvas draws
 * the tiles:
 *
 * <ul>
 *   <li>{@link #nativeTileSize()} = the tile texture's pixel width (e.g. 100);</li>
 *   <li>{@link #scale()} = on-screen px per native px = {@code zoom} (so {@code tilePx = scale *
 *       nativeTileSize});</li>
 *   <li>{@link #hszX()}/{@link #hszY()} = the descaled (in native px) viewport size — {@code
 *       round(vw/scale)} — which is what the {@code glScale}d child {@code GOut} spans;</li>
 *   <li>{@link #tcX()}/{@link #tcY()} = floor of the view-centre in native px, with {@link #fracX()}
 *       /{@link #fracY()} the sub-tile remainder fed to {@code glTranslate}.</li>
 * </ul>
 *
 * <p>A tile whose integer grid corner is {@code (fx,fy)} is drawn NATIVE at the child-{@code GOut}
 * logical position {@code (fx*nativeTileSize - tcX + hszX/2, fy*nativeTileSize - tcY + hszY/2)} (see
 * {@link #tileDrawX(int)}/{@link #tileDrawY(int)}). The on-screen mapping below is the algebraic image
 * of that same position, so overlays land within ~1px of the tile pixels at every zoom.
 *
 * <p>No GL, no Widget — pure unit-testable geometry.
 */
public final class MapTransform {
	public final double viewCx, viewCy;   // view center, world grid units
	public final double zoom;
	public final int tileSize;            // base px per grid at zoom 1.0 (the tile image width = native size)
	public final int vx, vy, vw, vh;      // viewport rect, logical/widget px

	// ---- one-canvas params (the SAME numbers MapSceneRenderer feeds glScale/glTranslate) ----
	private final int nativeTileSize;     // tile tex pixel width; tiles are drawn at this native size
	private final double scale;           // on-screen px per native px (== zoom, guarded > 0)
	private final int hszX, hszY;         // descaled viewport span (native px) the glScaled GOut covers
	private final long tcX, tcY;          // floor(view-centre in native px)
	private final double fracX, fracY;    // sub-tile remainder -> glTranslate for smooth pan
	private final double centerScreenX, centerScreenY; // screen px the view centre maps to (canvas centre)
	private final double tpx;             // on-screen px per world grid (== scale * nativeTileSize)

	public MapTransform(double viewCx, double viewCy, double zoom, int tileSize, int vx, int vy, int vw, int vh) {
		this.viewCx = viewCx;
		this.viewCy = viewCy;
		this.zoom = zoom;
		this.tileSize = tileSize;
		this.vx = vx;
		this.vy = vy;
		this.vw = vw;
		this.vh = vh;

		this.nativeTileSize = Math.max(1, tileSize);
		// scale = tilePx / nativeTileSize = (tileSize*zoom)/tileSize = zoom; guard > 0 so the canvas is
		// always invertible (matches MapSceneRenderer's Math.max guard).
		this.scale = Math.max(0.02, zoom);
		this.tpx = scale * nativeTileSize;
		// descaled viewport span in native px — what the glScaled child GOut covers (rounded, so the
		// canvas centre is NOT exactly vx+vw/2; derive everything from this so overlays match the tiles).
		this.hszX = Math.max(1, (int) Math.round(vw / scale));
		this.hszY = Math.max(1, (int) Math.round(vh / scale));
		// view centre in native px, split into an integer tile-corner reference (tc) and a sub-tile
		// remainder (frac); tc keeps the per-tile draw positions exact integers, frac is the smooth pan.
		double ctx = viewCx * nativeTileSize, cty = viewCy * nativeTileSize;
		this.tcX = (long) Math.floor(ctx);
		this.tcY = (long) Math.floor(cty);
		this.fracX = ctx - tcX;
		this.fracY = cty - tcY;
		// The view centre lands at child-GOut logical (hsz/2) after the -frac translate, which the
		// minimap reclip-trick maps to device (vx + scale*(hsz/2)). The canvas draws tile corners with
		// INTEGER hsz/2 (see tileDrawX/tileDrawY), so the overlay centre MUST use the SAME integer hsz/2
		// — not the true half hsz/2.0 — or overlays drift from the tiles by scale*0.5px whenever hsz is
		// odd (up to ~4px at the max zoom). Integer hsz/2 makes overlay == canvas exactly at every parity.
		this.centerScreenX = vx + scale * (hszX / 2);
		this.centerScreenY = vy + scale * (hszY / 2);
	}

	// ---- canvas params (shared with the renderer + the contract test) -----------------

	/** Tile texture pixel width; terrain tiles are drawn at this NATIVE size (never a scaled dest rect). */
	public int nativeTileSize() { return (nativeTileSize); }

	/** On-screen px per native px applied as the single {@code glScale} matrix (== zoom, guarded). */
	public double scale() { return (scale); }

	/** Descaled viewport width in native px — the x-span of the {@code glScale}d child GOut. */
	public int hszX() { return (hszX); }

	/** Descaled viewport height in native px — the y-span of the {@code glScale}d child GOut. */
	public int hszY() { return (hszY); }

	/** Integer tile-corner reference: {@code floor(viewCx*nativeTileSize)} (native px). */
	public long tcX() { return (tcX); }

	/** Integer tile-corner reference: {@code floor(viewCy*nativeTileSize)} (native px). */
	public long tcY() { return (tcY); }

	/** Sub-tile pan remainder fed to {@code glTranslate} (native px, x). */
	public double fracX() { return (fracX); }

	/** Sub-tile pan remainder fed to {@code glTranslate} (native px, y). */
	public double fracY() { return (fracY); }

	/**
	 * Child-{@code GOut} logical x where tile column {@code fx}'s native blit starts:
	 * {@code fx*nativeTileSize - tcX + hszX/2}. The renderer passes exactly this to {@code g.image(tex,
	 * pos)} with NO destination size, so the tile is drawn at native size. Integer-exact.
	 */
	public long tileDrawX(int fx) { return ((long) fx * nativeTileSize - tcX + hszX / 2); }

	/** Child-{@code GOut} logical y where tile row {@code fy}'s native blit starts. */
	public long tileDrawY(int fy) { return ((long) fy * nativeTileSize - tcY + hszY / 2); }

	/** On-screen pixel size of one world grid ({@code scale * nativeTileSize}; uniform for every tile). */
	public double tilePx() {
		return (tpx);
	}

	/** Screen pixel the viewport center maps to (x) — the canvas centre {@code vx + scale*(hszX/2)} with
	 *  INTEGER {@code hszX/2} (matching {@link #tileDrawX(int)}), so overlays sit exactly on the tiles. */
	public double centerX() {
		return (centerScreenX);
	}

	/** Screen pixel the viewport center maps to (y) — the canvas centre {@code vy + scale*(hszY/2)} with
	 *  INTEGER {@code hszY/2} (matching {@link #tileDrawY(int)}). */
	public double centerY() {
		return (centerScreenY);
	}

	/**
	 * World grid x -> screen x. This is the rounded algebraic image of where the canvas draws the
	 * content for world-x {@code wx}: child-GOut logical {@code wx*nativeTileSize - tcX + hszX/2}, then
	 * {@code -fracX} translate and {@code scale}, i.e. {@code vx + scale*(that - fracX)} which reduces to
	 * {@code centerX + (wx - viewCx)*tilePx}. So overlays sit on the same pixels as the tiles.
	 */
	public int worldToScreenX(double wx) {
		return ((int) Math.round(centerScreenX + (wx - viewCx) * tpx));
	}

	/** World grid y -> screen y. */
	public int worldToScreenY(double wy) {
		return ((int) Math.round(centerScreenY + (wy - viewCy) * tpx));
	}

	/** Tile boundary at world x -> a single shared screen integer (seam-free: both neighbours round the
	 *  same {@code worldEdge}, so they get the same int). */
	public int tileEdgeX(double worldEdge) {
		return ((int) Math.round(centerScreenX + (worldEdge - viewCx) * tpx));
	}

	/** Tile boundary at world y -> a single shared screen integer. */
	public int tileEdgeY(double worldEdge) {
		return ((int) Math.round(centerScreenY + (worldEdge - viewCy) * tpx));
	}

	/** Screen x -> world grid x (fractional). Exact inverse of the {@code centerX + (w-viewCx)*tilePx} map. */
	public double screenToWorldX(double sx) {
		return (viewCx + (sx - centerScreenX) / tpx);
	}

	/** Screen y -> world grid y (fractional). */
	public double screenToWorldY(double sy) {
		return (viewCy + (sy - centerScreenY) / tpx);
	}

	/**
	 * The on-screen rect a world grid cell (cgx,cgy) occupies, built from the shared {@link #tileEdgeX}
	 * /{@link #tileEdgeY} so neighbours abut exactly (no seams/overlaps). Used by the overlays/hit-tests;
	 * the terrain itself is drawn under the single canvas scale, not via this rect.
	 */
	public RectI tileRect(int cgx, int cgy) {
		int x0 = tileEdgeX(cgx), y0 = tileEdgeY(cgy);
		int x1 = tileEdgeX(cgx + 1), y1 = tileEdgeY(cgy + 1);
		return (new RectI(x0, y0, x1 - x0, y1 - y0));
	}

	/** Viewport bounds as a RectI (logical/widget px). */
	public RectI viewport() {
		return (new RectI(vx, vy, vw, vh));
	}

	/** True if the cell's screen rect lies entirely outside the viewport (so it can be skipped). */
	public boolean cellOutside(int cgx, int cgy) {
		int x0 = tileEdgeX(cgx), y0 = tileEdgeY(cgy);
		int x1 = tileEdgeX(cgx + 1), y1 = tileEdgeY(cgy + 1);
		return (x1 <= vx || x0 >= vx + vw || y1 <= vy || y0 >= vy + vh);
	}
}
