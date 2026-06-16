package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Migrator acceptance tests (Master Implementation Report §3.6 / §22.1). Builds a DB shaped
 * like the current Phase A schema ({@code user_version == 0}, the original 8 tables, with
 * data), runs the migrator, and asserts the new schema lands while existing row counts are
 * preserved. Also covers a fresh DB and idempotent re-runs. Deterministic + headless-safe.
 */
public class SQLiteSchemaMigratorTest {
	private File dbFile;

	@Before
	public void setUp() throws Exception {
		dbFile = File.createTempFile("mastermap-migrator-test", ".sqlite");
		dbFile.delete(); // let SQLite create it fresh
	}

	@After
	public void tearDown() {
		if (dbFile != null) {
			dbFile.delete();
			new File(dbFile.getPath() + "-wal").delete();
			new File(dbFile.getPath() + "-shm").delete();
		}
	}

	private Connection open() throws SQLException {
		return DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
	}

	/** Recreate the pre-migrator Phase A schema (8 tables, user_version=0) with some data. */
	private void buildPhaseABaseline() throws SQLException {
		try (Connection c = open(); Statement st = c.createStatement()) {
			st.execute("CREATE TABLE metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
			st.execute("CREATE TABLE map_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, session_uuid TEXT NOT NULL UNIQUE, " +
				"account_label TEXT, character_name TEXT, world_id TEXT NOT NULL DEFAULT 'legacy', started_at INTEGER NOT NULL, " +
				"ended_at INTEGER, anchor_status TEXT NOT NULL DEFAULT 'unanchored', anchor_confidence REAL NOT NULL DEFAULT 0.0, " +
				"anchor_offset_x INTEGER, anchor_offset_y INTEGER, anchor_source TEXT, anchor_locked INTEGER NOT NULL DEFAULT 0)");
			st.execute("CREATE TABLE tile_images (sha256 TEXT PRIMARY KEY, tile_data BLOB NOT NULL, format TEXT NOT NULL DEFAULT 'png', " +
				"width INTEGER NOT NULL, height INTEGER NOT NULL, created_at INTEGER NOT NULL)");
			st.execute("CREATE TABLE observed_tiles (id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, " +
				"session_x INTEGER NOT NULL, session_y INTEGER NOT NULL, grid_name TEXT, image_sha256 TEXT NOT NULL, " +
				"water_weight INTEGER NOT NULL DEFAULT 0, water_hash INTEGER, cliff_weight INTEGER NOT NULL DEFAULT 0, cliff_hash INTEGER, " +
				"feature_richness REAL NOT NULL DEFAULT 0.0, algorithm_version INTEGER NOT NULL DEFAULT 2, ferine_x INTEGER, ferine_y INTEGER, " +
				"anchor_confidence REAL NOT NULL DEFAULT 0.0, committed INTEGER NOT NULL DEFAULT 0, first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL)");
			st.execute("CREATE TABLE global_tile_revisions (id INTEGER PRIMARY KEY AUTOINCREMENT, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
				"image_sha256 TEXT NOT NULL, confidence REAL NOT NULL, source_session_id INTEGER, source_observed_tile_id INTEGER, water_hash INTEGER, " +
				"water_weight INTEGER, created_at INTEGER NOT NULL, selected INTEGER NOT NULL DEFAULT 0)");
			st.execute("CREATE TABLE global_tiles (ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, selected_revision_id INTEGER NOT NULL, " +
				"first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL, PRIMARY KEY(ferine_x, ferine_y))");
			st.execute("CREATE TABLE session_anchor_candidates (id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, offset_x INTEGER NOT NULL, " +
				"offset_y INTEGER NOT NULL, confidence REAL NOT NULL, supporting_tiles INTEGER NOT NULL, conflicting_tiles INTEGER NOT NULL, score REAL NOT NULL, " +
				"source TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'candidate', created_at INTEGER NOT NULL)");
			st.execute("CREATE TABLE tile_conflicts (id INTEGER PRIMARY KEY AUTOINCREMENT, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
				"existing_revision_id INTEGER, incoming_observed_tile_id INTEGER, existing_sha256 TEXT, incoming_sha256 TEXT NOT NULL, existing_confidence REAL, " +
				"incoming_confidence REAL NOT NULL, source_session_id INTEGER, reason TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'unresolved', created_at INTEGER NOT NULL)");

			// Representative data: 1 session, 1 image, 3 observed tiles, 2 global revisions, 2 global tiles.
			st.execute("INSERT INTO map_sessions(session_uuid, started_at) VALUES('uuid-1', 1000)");
			st.execute("INSERT INTO tile_images(sha256, tile_data, width, height, created_at) VALUES('sha-a', x'00', 100, 100, 1000)");
			st.execute("INSERT INTO observed_tiles(session_id, session_x, session_y, grid_name, image_sha256, first_seen_at, last_seen_at) " +
				"VALUES(1, 0, 0, 'grid-a', 'sha-a', 1000, 1000)");
			st.execute("INSERT INTO observed_tiles(session_id, session_x, session_y, grid_name, image_sha256, first_seen_at, last_seen_at) " +
				"VALUES(1, 1, 0, 'grid-b', 'sha-a', 1000, 1000)");
			st.execute("INSERT INTO observed_tiles(session_id, session_x, session_y, grid_name, image_sha256, first_seen_at, last_seen_at) " +
				"VALUES(1, 0, 1, NULL, 'sha-a', 1000, 1000)"); // grid_name NULL = cave-like
			st.execute("INSERT INTO global_tile_revisions(ferine_x, ferine_y, image_sha256, confidence, water_hash, water_weight, created_at, selected) " +
				"VALUES(500, 600, 'sha-a', 0.7, 123456789, 40, 1000, 1)");
			st.execute("INSERT INTO global_tile_revisions(ferine_x, ferine_y, image_sha256, confidence, water_hash, water_weight, created_at, selected) " +
				"VALUES(501, 600, 'sha-a', 0.7, 987654321, 35, 1000, 1)");
			st.execute("INSERT INTO global_tiles(ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at) VALUES(500, 600, 1, 1000, 1000)");
			st.execute("INSERT INTO global_tiles(ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at) VALUES(501, 600, 2, 1000, 1000)");
			st.execute("PRAGMA user_version = 0");
		}
	}

	@Test
	public void migratesPhaseABaselinePreservingData() throws Exception {
		buildPhaseABaseline();
		try (Connection c = open()) {
			assertEquals(0, userVersion(c));
			new SQLiteSchemaMigrator(c).migrate();

			// Acceptance (report §3.6 / §22.1): version stamped, existing counts intact.
			assertEquals(SQLiteSchemaMigrator.TARGET_VERSION, userVersion(c));
			assertEquals(3, count(c, "observed_tiles"));
			assertEquals(2, count(c, "global_tiles"));
			assertEquals(2, count(c, "global_tile_revisions"));

			// New feature tables exist; layers seeded incl. Cave Unknown (id 99, commit-blocked).
			assertTrue(tableExists(c, "map_layers"));
			assertTrue(tableExists(c, "map_position_segments"));
			assertTrue(tableExists(c, "local_session_islands"));
			assertTrue(tableExists(c, "pois"));
			assertTrue(tableExists(c, "poi_observations"));
			assertTrue(tableExists(c, "claim_regions"));
			assertTrue(tableExists(c, "claim_region_tiles"));
			assertTrue(tableExists(c, "claim_objects"));
			assertTrue(tableExists(c, "travel_nodes"));
			assertTrue(tableExists(c, "travel_edges"));
			assertTrue(tableExists(c, "manual_pins"));
			assertEquals(11, count(c, "map_layers"));
			assertEquals(0, scalar(c, "SELECT globally_commit_allowed FROM map_layers WHERE id=99"));
			assertEquals(1, scalar(c, "SELECT globally_commit_allowed FROM map_layers WHERE id=0"));

			// v4 columns added (default surface layer for existing rows).
			assertTrue(hasColumn(c, "observed_tiles", "layer_id"));
			assertTrue(hasColumn(c, "observed_tiles", "segment_id"));
			assertTrue(hasColumn(c, "map_sessions", "active_segment_id"));
			assertEquals(3, scalar(c, "SELECT count(*) FROM observed_tiles WHERE layer_id=0"));

			// v5 rebuild: layer_id present, existing rows copied at layer 0, ids preserved.
			assertTrue(hasColumn(c, "global_tiles", "layer_id"));
			assertTrue(hasColumn(c, "global_tile_revisions", "layer_id"));
			assertTrue(hasColumn(c, "global_tile_revisions", "cliff_hash"));
			assertTrue(hasColumn(c, "global_tile_revisions", "source_segment_id"));
			assertTrue(hasColumn(c, "tile_conflicts", "layer_id")); // v6: report §8.5
			assertTrue(hasColumn(c, "map_position_segments", "environment_kind")); // v8
			assertTrue(tableExists(c, "segment_environment_observations"));         // v8
			assertTrue(tableExists(c, "cave_layer_nodes"));                         // v9
			assertTrue(tableExists(c, "cave_layer_edges"));                         // v9
			assertEquals(2, scalar(c, "SELECT count(*) FROM global_tiles WHERE layer_id=0"));
			assertEquals(500, scalar(c, "SELECT ferine_x FROM global_tiles WHERE selected_revision_id=1"));

			// Layer-aware PK: same ferine coord on a different layer is a distinct row.
			try (Statement st = c.createStatement()) {
				st.execute("INSERT INTO global_tiles(layer_id, ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at) " +
					"VALUES(1, 500, 600, 1, 2000, 2000)");
			}
			assertEquals(3, count(c, "global_tiles"));

			// AUTOINCREMENT still advances correctly after the rebuild (no id collision).
			try (Statement st = c.createStatement()) {
				st.execute("INSERT INTO global_tile_revisions(layer_id, ferine_x, ferine_y, image_sha256, confidence, created_at, selected) " +
					"VALUES(0, 502, 600, 'sha-a', 0.5, 3000, 0)");
			}
			assertTrue("new revision id must exceed copied max id (2)", scalar(c, "SELECT max(id) FROM global_tile_revisions") >= 3);
		}
	}

	@Test
	public void migratesV10GroupsTagsLabelsSearch() throws Exception {
		buildPhaseABaseline(); // also exercise the full v1->v10 chain over existing data
		try (Connection c = open()) {
			new SQLiteSchemaMigrator(c).migrate();
			assertEquals(SQLiteSchemaMigrator.TARGET_VERSION, userVersion(c));

			// New retrieval-layer tables (handoff §5-7).
			assertTrue(tableExists(c, "map_groups"));
			assertTrue(tableExists(c, "map_tags"));
			assertTrue(tableExists(c, "poi_tags"));
			assertTrue(tableExists(c, "travel_node_tags"));
			assertTrue(tableExists(c, "claim_region_tags"));
			assertTrue(tableExists(c, "claim_object_tags"));
			assertTrue(tableExists(c, "map_labels"));
			assertTrue(tableExists(c, "map_search_entries"));

			// Group columns across object types (handoff §5.3) — POIs use catalog/user split.
			assertTrue(hasColumn(c, "pois", "catalog_group_id"));
			assertTrue(hasColumn(c, "pois", "user_group_id"));
			assertTrue(hasColumn(c, "travel_nodes", "group_id"));
			assertTrue(hasColumn(c, "claim_regions", "group_id"));
			assertTrue(hasColumn(c, "claim_objects", "group_id"));
			assertTrue(hasColumn(c, "manual_pin_tags", "source"));

			// Seeds (handoff §8/§9).
			assertEquals(10, count(c, "map_groups"));
			assertEquals(21, count(c, "map_tags"));
			assertEquals(21, scalar(c, "SELECT count(*) FROM map_tags WHERE system_tag=1"));
			assertEquals(1, scalar(c, "SELECT count(*) FROM map_groups WHERE slug='mines'"));
			assertEquals(1, scalar(c, "SELECT count(*) FROM map_groups WHERE slug='private' AND privacy_default='private'"));
			assertEquals(1, scalar(c, "SELECT count(*) FROM map_tags WHERE slug='auto-detected'"));

			// Re-running must not duplicate seeds (idempotent).
			new SQLiteSchemaMigrator(c).migrate();
			assertEquals(10, count(c, "map_groups"));
			assertEquals(21, count(c, "map_tags"));
		}
	}

	@Test
	public void v11HidesHearthAndRunestonePois() throws Exception {
		try (Connection c = open()) {
			new SQLiteSchemaMigrator(c).migrate();
			assertTrue(hasColumn(c, "pois", "hidden"));
			try (Statement st = c.createStatement()) {
				st.execute("INSERT INTO pois(stable_key, resource_name, first_seen_at, last_seen_at) VALUES('k1','gfx/terobjs/runestone',1,1)");
				st.execute("INSERT INTO pois(stable_key, resource_name, first_seen_at, last_seen_at) VALUES('k2','gfx/terobjs/hearth',1,1)");
				st.execute("INSERT INTO pois(stable_key, resource_name, first_seen_at, last_seen_at) VALUES('k3','gfx/terobjs/well',1,1)");
				st.execute("PRAGMA user_version = 10"); // re-run only the v11 backfill step
			}
			new SQLiteSchemaMigrator(c).migrate();
			assertEquals(1, scalar(c, "SELECT hidden FROM pois WHERE stable_key='k1'"));     // runestone hidden
			assertEquals(1, scalar(c, "SELECT hidden FROM pois WHERE stable_key='k2'"));     // hearth hidden
			assertEquals(0, scalar(c, "SELECT hidden FROM pois WHERE stable_key='k3'"));     // well stays visible
			assertEquals(0, scalar(c, "SELECT exportable FROM pois WHERE stable_key='k1'")); // runestone export off
		}
	}

	@Test
	public void migratesFreshDatabase() throws Exception {
		try (Connection c = open()) {
			assertEquals(0, userVersion(c));
			new SQLiteSchemaMigrator(c).migrate();
			assertEquals(SQLiteSchemaMigrator.TARGET_VERSION, userVersion(c));
			assertTrue(tableExists(c, "observed_tiles"));
			assertTrue(tableExists(c, "global_tiles"));
			assertTrue(tableExists(c, "pois"));
			assertEquals(11, count(c, "map_layers"));
			assertTrue(hasColumn(c, "global_tiles", "layer_id"));
			assertEquals(0, count(c, "observed_tiles"));
		}
	}

	@Test
	public void reRunIsIdempotent() throws Exception {
		buildPhaseABaseline();
		try (Connection c = open()) {
			new SQLiteSchemaMigrator(c).migrate();
			assertEquals(SQLiteSchemaMigrator.TARGET_VERSION, userVersion(c));
			long observed = count(c, "observed_tiles");
			long globals = count(c, "global_tiles");
			// Second run must change nothing.
			new SQLiteSchemaMigrator(c).migrate();
			assertEquals(SQLiteSchemaMigrator.TARGET_VERSION, userVersion(c));
			assertEquals(observed, count(c, "observed_tiles"));
			assertEquals(globals, count(c, "global_tiles"));
		}
	}

	@Test
	public void helpersReportSchemaState() throws Exception {
		try (Connection c = open()) {
			SQLiteSchemaMigrator m = new SQLiteSchemaMigrator(c);
			m.migrate();
			assertTrue(m.tableExists("pois"));
			assertFalse(m.tableExists("no_such_table"));
			assertTrue(m.columnExists("global_tiles", "layer_id"));
			assertFalse(m.columnExists("global_tiles", "no_such_column"));
			m.setMetadata("probe_key", "probe_value");
			assertEquals("probe_value", m.getMetadata("probe_key"));
			assertEquals(String.valueOf(SQLiteSchemaMigrator.TARGET_VERSION), m.getMetadata("schema_version"));
		}
	}

	// ---- helpers ----

	private static int userVersion(Connection c) throws SQLException {
		try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("PRAGMA user_version")) {
			return rs.next() ? rs.getInt(1) : -1;
		}
	}

	private static long count(Connection c, String table) throws SQLException {
		return scalar(c, "SELECT count(*) FROM " + table);
	}

	private static long scalar(Connection c, String sql) throws SQLException {
		try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
			return rs.next() ? rs.getLong(1) : -1;
		}
	}

	private static boolean tableExists(Connection c, String table) throws SQLException {
		try (Statement st = c.createStatement();
		     ResultSet rs = st.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='" + table + "'")) {
			return rs.next();
		}
	}

	private static boolean hasColumn(Connection c, String table, String column) throws SQLException {
		try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
			while (rs.next()) {
				if (column.equalsIgnoreCase(rs.getString("name")))
					return true;
			}
			return false;
		}
	}
}
