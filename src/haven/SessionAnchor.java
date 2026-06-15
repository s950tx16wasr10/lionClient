package haven;

/**
 * Immutable resolved <em>session grid-tile &rarr; Ferine grid-tile</em> offset produced by
 * the master-map anchor resolver (master-map report §6). A pure value type: it is safe to
 * publish across threads through a single {@code volatile} reference, and the coordinate
 * transform has no dependencies, so it is unit-testable in isolation.
 *
 * <pre>
 *   ferineTile  = sessionTile + (offX, offY)
 *   sessionTile = ferineTile  - (offX, offY)
 * </pre>
 */
final class SessionAnchor {
	final int offX, offY;
	final double confidence;
	final String source;

	SessionAnchor(int offX, int offY, double confidence, String source) {
		this.offX = offX;
		this.offY = offY;
		this.confidence = confidence;
		this.source = source;
	}

	/** Map a session grid-tile coord to its Ferine grid-tile coord. */
	Coord toFerine(Coord sessionTile) {
		return sessionTile.add(offX, offY);
	}

	/** Inverse of {@link #toFerine}: map a Ferine grid-tile coord back to the session frame. */
	Coord toSession(Coord ferineTile) {
		return ferineTile.sub(offX, offY);
	}

	@Override
	public String toString() {
		return "SessionAnchor[off=(" + offX + "," + offY + ") conf=" + confidence + " src=" + source + "]";
	}
}
