package haven;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Unit tests for the master-map anchor transform (report §6.4). {@link SessionAnchor} is the
 * pure offset logic behind {@code GeolocManager.sessionTileToFerine} / {@code ferineTileToSession};
 * the manager's public accessor is a thin null-guarded delegate over it (unanchored sessions
 * throw / return empty rather than leak a local coord — verified in-game per the handoff).
 */
public class SessionAnchorTest {
	@Test
	public void mapsSessionToFerineByOffset() {
		SessionAnchor a = new SessionAnchor(100, -50, 0.9, "heartbeat_v1");
		assertEquals(new Coord(110, -50), a.toFerine(new Coord(10, 0)));
		assertEquals(new Coord(100, -50), a.toFerine(new Coord(0, 0)));
	}

	@Test
	public void inverseRecoversSessionCoord() {
		SessionAnchor a = new SessionAnchor(7, -3, 0.8, "heartbeat_v1");
		Coord session = new Coord(42, 17);
		assertEquals(session, a.toSession(a.toFerine(session)));
	}

	@Test
	public void roundTripFromFerine() {
		SessionAnchor a = new SessionAnchor(-12, 34, 0.7, "ferine_index_v1");
		Coord ferine = new Coord(500, 600);
		assertEquals(ferine, a.toFerine(a.toSession(ferine)));
	}

	@Test
	public void carriesConfidenceAndSource() {
		SessionAnchor a = new SessionAnchor(1, 2, 0.85, "ferine_index_v1");
		assertEquals(0.85, a.confidence, 0.0);
		assertEquals("ferine_index_v1", a.source);
	}
}
