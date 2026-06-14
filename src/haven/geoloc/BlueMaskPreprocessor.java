package haven.geoloc;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * Isolates water/blue from a map tile: pixels outside the water hue band are turned
 * white, water pixels keep their colour. Output is a fixed-size ARGB image.
 *
 * <p>This is the canonical preprocessing for {@code algorithm_version=2} fingerprints.
 * It is fully deterministic (no AWT {@code Toolkit} dependency), so an offline Ferine
 * crawl and the live client produce identical fingerprints. The hue band mirrors the
 * legacy {@code Geoloc.preprocessMapTile} filter so the notion of "water" is unchanged.
 */
public final class BlueMaskPreprocessor {
	public static final int SIZE = 100;

	private BlueMaskPreprocessor() {}

	public static BufferedImage process(BufferedImage src) {
		return process(src, SIZE);
	}

	public static BufferedImage process(BufferedImage src, int size) {
		BufferedImage scaled = src;
		if (src.getWidth() != size || src.getHeight() != size) {
			scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = scaled.createGraphics();
			g.drawImage(src, 0, 0, size, size, null);
			g.dispose();
		}
		BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		final int white = Color.WHITE.getRGB();
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				int rgb = scaled.getRGB(x, y);
				float[] hsb = Color.RGBtoHSB((rgb >> 16) & 0xff, (rgb >> 8) & 0xff, rgb & 0xff, null);
				float hue = hsb[0];
				if (hue < 0.5f || hue > 0.8333333f || hue == 0.6666667f)
					out.setRGB(x, y, white);
				else
					out.setRGB(x, y, rgb);
			}
		}
		return out;
	}

	/** Count of non-white (water) pixels in a masked image — the "blue weight". */
	public static int weight(BufferedImage masked) {
		int n = 0, w = masked.getWidth(), h = masked.getHeight();
		for (int y = 0; y < h; y++)
			for (int x = 0; x < w; x++)
				if ((masked.getRGB(x, y) & 0xFFFFFF) != 0xFFFFFF)
					n++;
		return n;
	}
}
