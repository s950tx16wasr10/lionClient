package haven.geoloc;

/**
 * A versioned tile fingerprint: a perceptual hash plus a blue-mask "weight"
 * (count of water pixels), tagged with the algorithm that produced it.
 *
 * <p>Algorithm versions are deliberately explicit because the legacy hash and the
 * new PHash64 are NOT comparable. Per the revised plan, every fingerprint, every
 * stored index row, and every match query must agree on a single algorithm version.
 *
 * <ul>
 *   <li>{@link #ALGO_LEGACY} (1): Anemone {@code PHash(8,8)} — ~49 usable bits;
 *       matches the reframed {@code geoloc.dat} (Ferine coordinate frame).</li>
 *   <li>{@link #ALGO_PHASH64} (2): proper 32x32 DCT pHash; canonical going forward,
 *       built from a Ferine crawl.</li>
 * </ul>
 */
public final class TileFingerprint {
	public static final int ALGO_LEGACY = 1;
	public static final int ALGO_PHASH64 = 2;

	public final int algorithmVersion;
	public final int blueWeight;
	public final long hash;

	public TileFingerprint(int algorithmVersion, int blueWeight, long hash) {
		this.algorithmVersion = algorithmVersion;
		this.blueWeight = blueWeight;
		this.hash = hash;
	}

	/** Hamming distance to another fingerprint of the SAME algorithm version. */
	public int distance(TileFingerprint o) {
		if (o == null || o.algorithmVersion != algorithmVersion)
			throw new IllegalArgumentException("refusing to compare fingerprints across algorithm versions");
		return Long.bitCount(hash ^ o.hash);
	}

	/** True if the tile contains any water — fingerprints of waterless tiles are not localizable. */
	public boolean hasWater() {
		return blueWeight > 0;
	}

	@Override
	public String toString() {
		return "fp(v" + algorithmVersion + " w=" + blueWeight + " h=" + Long.toHexString(hash) + ")";
	}
}
