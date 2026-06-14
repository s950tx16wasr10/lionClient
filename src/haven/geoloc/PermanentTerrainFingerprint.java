package haven.geoloc;

/**
 * A permanent-terrain fingerprint (algorithm_version=2): the only features safe to
 * anchor on are indestructible ones. Today that means <b>water</b>; <b>cliffs</b> are
 * reserved for the basemap era and stay empty until a cliff-aware basemap index exists
 * (the legacy {@code geoloc.dat} is water-only, so there is nothing to match cliffs
 * against now).
 *
 * <p>Never compare these against algorithm_version=1 (legacy) hashes.
 */
public final class PermanentTerrainFingerprint {
	public static final int ALGORITHM_VERSION = 2;

	public final int waterWeight;
	public final long waterHash;
	public final int cliffWeight;   // 0 until a basemap supplies cliff data
	public final long cliffHash;    // 0 until a basemap supplies cliff data
	public final double featureRichness;

	public PermanentTerrainFingerprint(int waterWeight, long waterHash,
	                                   int cliffWeight, long cliffHash, double featureRichness) {
		this.waterWeight = waterWeight;
		this.waterHash = waterHash;
		this.cliffWeight = cliffWeight;
		this.cliffHash = cliffHash;
		this.featureRichness = featureRichness;
	}

	public int algorithmVersion() {
		return ALGORITHM_VERSION;
	}

	/** True if the tile has any indestructible feature to anchor on (water, for now). */
	public boolean hasPermanentFeatures() {
		return waterWeight > 0 || cliffWeight > 0;
	}

	public int waterDistance(long otherWaterHash) {
		return Long.bitCount(waterHash ^ otherWaterHash);
	}

	/**
	 * Whether two fingerprints describe the same permanent terrain at a coordinate
	 * (used to tell a benign visual change apart from a real location conflict).
	 * Water is compared now; cliff is folded in only when both sides carry it.
	 */
	public boolean samePermanentTerrain(long otherWaterHash, int otherWaterWeight, int tolerance) {
		return waterDistance(otherWaterHash) <= tolerance;
	}

	@Override
	public String toString() {
		return "perm(v2 water:w=" + waterWeight + ",h=" + Long.toHexString(waterHash)
				+ " cliff:w=" + cliffWeight + " rich=" + String.format("%.2f", featureRichness) + ")";
	}
}
