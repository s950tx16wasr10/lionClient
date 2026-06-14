package haven.geoloc;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * Proper 64-bit DCT perceptual hash (algorithm_version=2).
 *
 * <p>Pipeline: resize to 32x32, compute a 32x32 DCT-II, keep the top-left 8x8
 * low-frequency block, drop ONLY the DC term, then set one bit per remaining
 * coefficient depending on whether it exceeds the block mean. That yields a 63-bit
 * hash carried in a {@code long}.
 *
 * <p>This replaces the legacy {@code PHash(8,8)}, which hashed an 8x8 image (not a
 * 32x32 DCT reduced to 8x8) and additionally skipped the entire first row and column
 * via {@code if (x != 0 && y != 0)}, wasting 15 of 64 bits. PHash64 is only ever used
 * for {@code algorithm_version=2}; it must never be compared against legacy hashes.
 */
public final class PHash64 {
	private static final int N = 32;   // DCT size
	private static final int K = 8;    // low-frequency block kept (8x8)

	/** Precomputed DCT-II basis: BASIS[u][x] = alpha(u) * cos((2x+1)*u*pi / 2N). */
	private static final double[][] BASIS = new double[N][N];
	static {
		for (int u = 0; u < N; u++) {
			double au = (u == 0) ? Math.sqrt(1.0 / N) : Math.sqrt(2.0 / N);
			for (int x = 0; x < N; x++)
				BASIS[u][x] = au * Math.cos(((2 * x + 1) * u * Math.PI) / (2.0 * N));
		}
	}

	private PHash64() {}

	public static long hash(BufferedImage img) {
		double[][] gray = grayscale(img);
		double[][] d = dct2(gray);
		double[] vals = new double[K * K - 1];
		int i = 0;
		double sum = 0;
		for (int a = 0; a < K; a++) {
			for (int b = 0; b < K; b++) {
				if (a == 0 && b == 0)
					continue; // skip DC only
				vals[i] = d[a][b];
				sum += vals[i];
				i++;
			}
		}
		double mean = sum / vals.length;
		long hash = 0L;
		for (int k = 0; k < vals.length; k++)
			if (vals[k] > mean)
				hash |= (1L << k);
		return hash;
	}

	public static int distance(long a, long b) {
		return Long.bitCount(a ^ b);
	}

	private static double[][] grayscale(BufferedImage src) {
		BufferedImage s = src;
		if (src.getWidth() != N || src.getHeight() != N) {
			s = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
			Graphics2D gr = s.createGraphics();
			gr.drawImage(src, 0, 0, N, N, null);
			gr.dispose();
		}
		double[][] g = new double[N][N];
		for (int y = 0; y < N; y++) {
			for (int x = 0; x < N; x++) {
				int rgb = s.getRGB(x, y);
				int r = (rgb >> 16) & 0xff, gg = (rgb >> 8) & 0xff, b = rgb & 0xff;
				g[y][x] = 0.299 * r + 0.587 * gg + 0.114 * b; // luminance
			}
		}
		return g;
	}

	/** Separable 2D DCT-II (rows then columns). Returns coefficients indexed [vertical][horizontal]. */
	private static double[][] dct2(double[][] g) {
		double[][] tmp = new double[N][N];
		for (int y = 0; y < N; y++)
			for (int u = 0; u < N; u++) {
				double s = 0;
				for (int x = 0; x < N; x++)
					s += g[y][x] * BASIS[u][x];
				tmp[y][u] = s;
			}
		double[][] out = new double[N][N];
		for (int u = 0; u < N; u++)
			for (int v = 0; v < N; v++) {
				double s = 0;
				for (int y = 0; y < N; y++)
					s += tmp[y][u] * BASIS[v][y];
				out[v][u] = s;
			}
		return out;
	}
}
