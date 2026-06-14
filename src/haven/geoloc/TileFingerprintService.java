package haven.geoloc;

import java.awt.image.BufferedImage;

/**
 * Produces tile fingerprints.
 *
 * <p>{@link #fingerprintLegacy} reuses the legacy Anemone pipeline ({@link Geoloc#preprocessMapTile}
 * + {@link Geoloc#getHash}) so its hash matches the reframed {@code geoloc.dat} (algorithm_version=1)
 * — do not change it; that's how live anchoring still works.
 *
 * <p>{@link #fingerprintPermanent} produces the permanent-terrain fingerprint (algorithm_version=2):
 * a deterministic blue-mask + {@link PHash64} water hash plus a feature-richness score. Cliff data is
 * left empty until a basemap supplies it.
 */
public final class TileFingerprintService {
	private TileFingerprintService() {}

	/** Legacy water-only fingerprint (algorithm_version=1) — comparable to the reframed geoloc.dat. */
	public static TileFingerprint fingerprintLegacy(BufferedImage tile) {
		MapTileData m = Geoloc.getHash(Geoloc.preprocessMapTile(tile));
		return new TileFingerprint(TileFingerprint.ALGO_LEGACY, m.weight, m.hash);
	}

	/** Permanent-terrain fingerprint (algorithm_version=2): water hash + richness; cliff empty for now. */
	public static PermanentTerrainFingerprint fingerprintPermanent(BufferedImage tile) {
		BufferedImage masked = BlueMaskPreprocessor.process(tile);
		int waterWeight = BlueMaskPreprocessor.weight(masked);
		long waterHash = PHash64.hash(masked);
		return new PermanentTerrainFingerprint(waterWeight, waterHash, 0, 0L, richness(waterWeight));
	}

	/**
	 * Feature richness in [0,1], peaking around a 50/50 water/land mix (shorelines, river/cliff
	 * bends) and low for uniform tiles (open sea or dry inland). Such mixed tiles are the most
	 * anchorable, so the anchor resolver can prefer them.
	 */
	private static double richness(int waterWeight) {
		double total = BlueMaskPreprocessor.SIZE * (double) BlueMaskPreprocessor.SIZE;
		double f = Math.max(0.0, Math.min(1.0, waterWeight / total));
		return 4.0 * f * (1.0 - f);
	}
}
