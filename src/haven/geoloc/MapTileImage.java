package haven.geoloc;

/**
 * A stored map tile: its coordinate (Ferine for global tiles, session-grid for session tiles), the
 * simplified PNG bytes, the confidence it was anchored with, and the grid map-name hash ({@code mnm}).
 * The mnm lets the viewer fetch the DETAILED server-rendered terrain tile for the same grid while
 * the database keeps only the simplified image.
 */
public final class MapTileImage {
	public final int ferineX, ferineY;
	public final byte[] png;
	public final double confidence;
	public final String mnm; // grid map-name hash (observed_tiles.grid_name); null if unknown

	public MapTileImage(int ferineX, int ferineY, byte[] png, double confidence) {
		this(ferineX, ferineY, png, confidence, null);
	}

	public MapTileImage(int ferineX, int ferineY, byte[] png, double confidence, String mnm) {
		this.ferineX = ferineX;
		this.ferineY = ferineY;
		this.png = png;
		this.confidence = confidence;
		this.mnm = mnm;
	}
}
