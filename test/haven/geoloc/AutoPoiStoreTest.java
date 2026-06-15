package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Tests for the Auto-POI store path: upsert-by-stable-key + observation history (report §12). */
public class AutoPoiStoreTest {
	private File dbFile;

	@Before
	public void setUp() throws Exception {
		dbFile = File.createTempFile("mastermap-poi-test", ".sqlite");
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

	private static AutoPoiObservation obs(String key, Integer fx, Integer fy, String res, String catId,
	                                      boolean exportable, String privacy, double conf, long t) {
		AutoPoiObservation o = new AutoPoiObservation();
		o.stableKey = key;
		o.catalogId = catId;
		o.resourceName = res;
		o.displayName = "X";
		o.subsystem = AutoPoiCatalog.AUTO_POI;
		o.privacyClass = privacy;
		o.exportable = exportable;
		o.layerId = MapLayer.SURFACE;
		o.sessionId = 1;
		o.segmentId = 1;
		o.segX = 10;
		o.segY = 20;
		o.ferineX = fx;
		o.ferineY = fy;
		o.observedAt = t;
		o.confidence = conf;
		o.source = "auto";
		return o;
	}

	@Test
	public void upsertMergesByStableKeyAndAppendsObservations() throws Exception {
		long id1;
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			store.startSession("a", "b");
			String key = AutoPoiKeys.global(0, 500, 600, "gfx/terobjs/well", "well");
			id1 = store.recordAutoPoi(obs(key, 500, 600, "gfx/terobjs/well", "well", true, "public", 0.7, 1000));
			long id2 = store.recordAutoPoi(obs(key, 500, 600, "gfx/terobjs/well", "well", true, "public", 0.9, 2000));
			assertEquals("same stable key -> one POI", id1, id2);
			String key2 = AutoPoiKeys.global(0, 501, 600, "gfx/terobjs/well", "well");
			long id3 = store.recordAutoPoi(obs(key2, 501, 600, "gfx/terobjs/well", "well", true, "public", 0.7, 3000));
			assertNotEquals(id1, id3);
		}
		try (Connection c = open(); Statement st = c.createStatement()) {
			try (ResultSet rs = st.executeQuery("SELECT count(*) FROM pois")) {
				rs.next();
				assertEquals(2, rs.getInt(1));
			}
			try (ResultSet rs = st.executeQuery("SELECT count(*) FROM poi_observations")) {
				rs.next();
				assertEquals(3, rs.getInt(1));
			}
			try (ResultSet rs = st.executeQuery("SELECT confidence, last_seen_at FROM pois WHERE id=" + id1)) {
				rs.next();
				assertEquals(0.9, rs.getDouble(1), 1e-9); // confidence merged to max
				assertEquals(2000, rs.getLong(2));         // last_seen bumped
			}
		}
	}

	@Test
	public void privatePoiStoredNotExportable() throws Exception {
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			store.startSession("a", "b");
			String key = AutoPoiKeys.global(0, 1, 1, "gfx/terobjs/hearth", "hearth");
			store.recordAutoPoi(obs(key, 1, 1, "gfx/terobjs/hearth", "hearth", false, "private", 0.7, 1000));
		}
		try (Connection c = open(); Statement st = c.createStatement();
		     ResultSet rs = st.executeQuery("SELECT exportable, privacy_class FROM pois")) {
			rs.next();
			assertEquals(0, rs.getInt(1));
			assertEquals("private", rs.getString(2));
		}
	}

	@Test
	public void provisionalSegmentPoiHasNoFerine() throws Exception {
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			store.startSession("a", "b");
			String key = AutoPoiKeys.segment(1, 0, 10, 20, "gfx/terobjs/minehole", "minehole");
			store.recordAutoPoi(obs(key, null, null, "gfx/terobjs/minehole", "minehole", true, "public", 0.4, 1000));
		}
		try (Connection c = open(); Statement st = c.createStatement();
		     ResultSet rs = st.executeQuery("SELECT ferine_x, ferine_y FROM pois")) {
			rs.next();
			rs.getInt(1);
			boolean fxNull = rs.wasNull();
			rs.getInt(2);
			boolean fyNull = rs.wasNull();
			org.junit.Assert.assertEquals(true, fxNull);
			org.junit.Assert.assertEquals(true, fyNull);
		}
	}

	@Test
	public void autoPoiReceivesCatalogGroupAndTagsPreservingUserOverride() throws Exception {
		long id;
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			store.startSession("a", "b");
			String key = AutoPoiKeys.global(0, 7, 8, "gfx/terobjs/well", "well");
			id = store.recordAutoPoi(obs(key, 7, 8, "gfx/terobjs/well", "well", true, "public", 0.7, 1000));
		}
		try (Connection c = open(); Statement st = c.createStatement()) {
			// catalog_group_id resolved to the 'resources' group; user_group_id left untouched.
			try (ResultSet rs = st.executeQuery(
					"SELECT (SELECT slug FROM map_groups WHERE id=p.catalog_group_id), p.user_group_id FROM pois p WHERE p.id=" + id)) {
				rs.next();
				assertEquals("resources", rs.getString(1));
				rs.getLong(2);
				org.junit.Assert.assertTrue("user_group_id stays null", rs.wasNull());
			}
			// catalog tags applied with source='catalog' (well, auto-detected).
			try (ResultSet rs = st.executeQuery(
					"SELECT count(*) FROM poi_tags pt JOIN map_tags t ON t.id=pt.tag_id " +
					"WHERE pt.poi_id=" + id + " AND pt.source='catalog' AND t.slug IN ('well','auto-detected')")) {
				rs.next();
				assertEquals(2, rs.getInt(1));
			}
		}
		// Re-observation must not duplicate tag rows (idempotent INSERT OR IGNORE).
		try (SQLiteMasterMapStore store = new SQLiteMasterMapStore(dbFile)) {
			store.startSession("a", "b");
			String key = AutoPoiKeys.global(0, 7, 8, "gfx/terobjs/well", "well");
			store.recordAutoPoi(obs(key, 7, 8, "gfx/terobjs/well", "well", true, "public", 0.7, 2000));
		}
		try (Connection c = open(); Statement st = c.createStatement();
		     ResultSet rs = st.executeQuery("SELECT count(*) FROM poi_tags WHERE poi_id=" + id)) {
			rs.next();
			assertEquals(2, rs.getInt(1));
		}
	}

	private Connection open() throws Exception {
		return DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
	}
}
