package haven.geoloc;

import java.awt.image.BufferedImage;

/**
 * Produces versioned tile fingerprints.
 *
 * <p>{@code v1} reuses the legacy Anemone pipeline ({@link Geoloc#preprocessMapTile}
 * + {@link Geoloc#getHash}) so its fingerprints match the reframed {@code geoloc.dat}
 * exactly — do not change it. {@code v2} uses the deterministic {@link BlueMaskPreprocessor}
 * + {@link PHash64}.
 */
public final class TileFingerprintService {
	private TileFingerprintService() {}

	/** Legacy fingerprint (algorithm_version=1) — comparable to the reframed geoloc.dat index. */
	public static TileFingerprint fingerprintLegacy(BufferedImage tile) {
		MapTileData m = Geoloc.getHash(Geoloc.preprocessMapTile(tile));
		return new TileFingerprint(TileFingerprint.ALGO_LEGACY, m.weight, m.hash);
	}

	/** Canonical fingerprint (algorithm_version=2) — blue-mask + 32x32 DCT pHash. */
	public static TileFingerprint fingerprintV2(BufferedImage tile) {
		BufferedImage masked = BlueMaskPreprocessor.process(tile);
		int weight = BlueMaskPreprocessor.weight(masked);
		long hash = PHash64.hash(masked);
		return new TileFingerprint(TileFingerprint.ALGO_PHASH64, weight, hash);
	}

	public static TileFingerprint fingerprint(int algorithmVersion, BufferedImage tile) {
		switch (algorithmVersion) {
			case TileFingerprint.ALGO_LEGACY:
				return fingerprintLegacy(tile);
			case TileFingerprint.ALGO_PHASH64:
				return fingerprintV2(tile);
			default:
				throw new IllegalArgumentException("unknown algorithm_version " + algorithmVersion);
		}
	}
}
