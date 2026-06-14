package haven.geoloc;

/** A stored global tile: its Ferine coordinate, the PNG bytes, and the confidence it was anchored with. */
public final class MapTileImage {
	public final int ferineX, ferineY;
	public final byte[] png;
	public final double confidence;

	public MapTileImage(int ferineX, int ferineY, byte[] png, double confidence) {
		this.ferineX = ferineX;
		this.ferineY = ferineY;
		this.png = png;
		this.confidence = confidence;
	}
}
