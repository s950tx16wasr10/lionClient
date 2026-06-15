package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Tests for the position-segment store API (report §9). */
public class MapSegmentStoreTest {
	private File dbFile;

	@Before
	public void setUp() throws Exception {
		dbFile = File.createTempFile("mastermap-segment-test", ".sqlite");
		dbFile.delete();
	}

	@After
	public void tearDown() {
		if (dbFile != null) {
			dbFile.delete();
			new File(dbFile.getPath() + "-wal").delete();
			new File(dbFile.getPath() + "-shm").delete();
		}
	}

	@Test
	public void segmentLifecyclePersists() throws Exception {
		long seg1, seg2;
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			long sid = store.startSession("acct", "char");
			seg1 = store.startSegment(sid, 1, MapLayer.SURFACE, SegmentDiscontinuity.LOGIN);
			store.setSessionActiveSegment(sid, seg1);
			assertTrue(seg1 > 0);
			store.setSegmentAnchor(seg1, "anchored", 10, -5, 0.9, "heartbeat_v1");
			store.endSegment(seg1, SegmentDiscontinuity.LAYER_CHANGED);
			seg2 = store.startSegment(sid, 2, MapLayer.NON_SURFACE_UNKNOWN, SegmentDiscontinuity.LAYER_CHANGED);
			store.setSessionActiveSegment(sid, seg2);
			assertTrue(seg2 > seg1);
		}
		try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
		     Statement st = c.createStatement()) {
			try (ResultSet rs = st.executeQuery("SELECT count(*) FROM map_position_segments")) {
				rs.next();
				assertEquals(2, rs.getInt(1));
			}
			try (ResultSet rs = st.executeQuery(
					"SELECT anchor_status, ferine_origin_x, ferine_origin_y, end_reason, layer_id " +
					"FROM map_position_segments WHERE segment_index=1")) {
				rs.next();
				assertEquals("anchored", rs.getString(1));
				assertEquals(10, rs.getInt(2));
				assertEquals(-5, rs.getInt(3));
				assertEquals(SegmentDiscontinuity.LAYER_CHANGED, rs.getString(4));
				assertEquals(MapLayer.SURFACE, rs.getInt(5));
			}
			try (ResultSet rs = st.executeQuery(
					"SELECT anchor_status, layer_id, ended_at FROM map_position_segments WHERE segment_index=2")) {
				rs.next();
				assertEquals("unanchored", rs.getString(1));
				assertEquals(MapLayer.NON_SURFACE_UNKNOWN, rs.getInt(2));
				rs.getLong(3);
				assertTrue("segment 2 still open", rs.wasNull());
			}
			try (ResultSet rs = st.executeQuery("SELECT active_segment_id FROM map_sessions")) {
				rs.next();
				assertEquals(seg2, rs.getLong(1));
			}
		}
	}

	@Test
	public void duplicateSegmentIndexRejected() throws Exception {
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			long sid = store.startSession("a", "b");
			store.startSegment(sid, 1, MapLayer.SURFACE, SegmentDiscontinuity.LOGIN);
			try {
				store.startSegment(sid, 1, MapLayer.SURFACE, SegmentDiscontinuity.LOGIN);
				fail("expected UNIQUE(session_id, segment_index) violation");
			} catch (RuntimeException expected) {
				// startSegment wraps the SQLException
			}
		}
	}
}
