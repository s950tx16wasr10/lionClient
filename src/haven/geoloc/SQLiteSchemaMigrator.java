package haven.geoloc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Real, {@code PRAGMA user_version}-driven schema migrator for the master map
 * (Master Implementation Report, Phase 1). Replaces the old "{@code CREATE TABLE IF
 * NOT EXISTS} only" approach, which could not add columns, rebuild primary keys, or
 * preserve existing data across schema changes.
 *
 * <p>Each version step runs in its own transaction: on success the work and the new
 * {@code user_version} commit together; on any error the whole step rolls back, the DB
 * is left at the previous version, and the failure is surfaced (the caller stops — the
 * report forbids resetting or deleting the DB). Existing rows are preserved; table
 * rebuilds copy data and verify row counts before dropping the old table.
 *
 * <p>Version map:
 * <ul>
 *   <li>v1 — current Phase A baseline (the original 8 tables + indexes + metadata seeds).
 *       Idempotent {@code CREATE IF NOT EXISTS}, so DBs already carrying that schema (with
 *       {@code user_version == 0}) are simply stamped, not rebuilt.</li>
 *   <li>v2 — historical stamp (Phase A's {@code SCHEMA_VERSION = 2}); no schema delta.</li>
 *   <li>v3 — additive feature tables: layers, position segments, local islands, POIs,
 *       claims, travel, manual pins (+ their indexes).</li>
 *   <li>v4 — additive columns on {@code observed_tiles} / {@code map_sessions}
 *       (layer/segment/island) guarded by {@link #columnExists}.</li>
 *   <li>v5 — rebuild {@code global_tiles} and {@code global_tile_revisions} to carry
 *       {@code layer_id} (existing rows copied at {@code layer_id = 0}).</li>
 *   <li>v6 — layer-aware {@code tile_conflicts} (report §8.5; omitted from the §4 list).</li>
 *   <li>v7 — relabel layer 99 "Non-Surface Unknown" + add interior/cellar layers (probe handoff §2).</li>
 *   <li>v8 — segment environment classification columns + segment_environment_observations (handoff §4).</li>
 *   <li>v9 — cave-layer relative/absolute graph: cave_layer_nodes + cave_layer_edges (handoff §6).</li>
 *   <li>v10 — groups/tags/labels/search retrieval layer: map_groups, map_tags, per-type tag joins,
 *       group columns, map_labels, map_search_entries + seeded default groups and system tags
 *       (groups-tags-labels handoff §5-9).</li>
 *   <li>v11 — {@code pois.hidden} column; hide existing runestone/hearth Auto-POIs from the map
 *       (corrected UI handoff §8.3).</li>
 * </ul>
 */
final class SQLiteSchemaMigrator {
	/** Highest schema version this build knows how to produce. */
	static final int TARGET_VERSION = 11;

	private final Connection db;

	SQLiteSchemaMigrator(Connection db) {
		this.db = db;
	}

	/** Bring the database up to {@link #TARGET_VERSION}. Throws (after rollback) on failure. */
	void migrate() throws SQLException {
		int version = getUserVersion();
		if (version > TARGET_VERSION)
			return; // DB written by a newer build; do not touch it.
		if (version < 1) step(1);
		if (version < 2) step(2);
		if (version < 3) step(3);
		if (version < 4) step(4);
		if (version < 5) step(5);
		if (version < 6) step(6);
		if (version < 7) step(7);
		if (version < 8) step(8);
		if (version < 9) step(9);
		if (version < 10) step(10);
		if (version < 11) step(11);
		setMetadata("schema_version", String.valueOf(getUserVersion()));
	}

	private void step(int target) throws SQLException {
		boolean oldAuto = db.getAutoCommit();
		db.setAutoCommit(false);
		try {
			switch (target) {
				case 1: migrateToV1(); break;
				case 2: migrateToV2(); break;
				case 3: migrateToV3(); break;
				case 4: migrateToV4(); break;
				case 5: migrateToV5(); break;
				case 6: migrateToV6(); break;
				case 7: migrateToV7(); break;
				case 8: migrateToV8(); break;
				case 9: migrateToV9(); break;
				case 10: migrateToV10(); break;
				case 11: migrateToV11(); break;
				default: throw new SQLException("unknown migration target v" + target);
			}
			setUserVersion(target);
			db.commit();
		} catch (SQLException e) {
			try {
				db.rollback();
			} catch (SQLException ignore) {
				// keep the original failure
			}
			throw new SQLException("master-map schema migration to v" + target + " failed (rolled back); DB left intact", e);
		} finally {
			db.setAutoCommit(oldAuto);
		}
	}

	// ---- v1: current Phase A baseline -------------------------------------------------

	private void migrateToV1() throws SQLException {
		exec("CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
		exec("CREATE TABLE IF NOT EXISTS map_sessions (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_uuid TEXT NOT NULL UNIQUE, " +
			"account_label TEXT, character_name TEXT, world_id TEXT NOT NULL DEFAULT 'legacy', " +
			"started_at INTEGER NOT NULL, ended_at INTEGER, " +
			"anchor_status TEXT NOT NULL DEFAULT 'unanchored', anchor_confidence REAL NOT NULL DEFAULT 0.0, " +
			"anchor_offset_x INTEGER, anchor_offset_y INTEGER, anchor_source TEXT, " +
			"anchor_locked INTEGER NOT NULL DEFAULT 0)");
		exec("CREATE TABLE IF NOT EXISTS tile_images (" +
			"sha256 TEXT PRIMARY KEY, tile_data BLOB NOT NULL, format TEXT NOT NULL DEFAULT 'png', " +
			"width INTEGER NOT NULL, height INTEGER NOT NULL, created_at INTEGER NOT NULL)");
		exec("CREATE TABLE IF NOT EXISTS observed_tiles (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, " +
			"session_x INTEGER NOT NULL, session_y INTEGER NOT NULL, grid_name TEXT, image_sha256 TEXT NOT NULL, " +
			"water_weight INTEGER NOT NULL DEFAULT 0, water_hash INTEGER, " +
			"cliff_weight INTEGER NOT NULL DEFAULT 0, cliff_hash INTEGER, " +
			"feature_richness REAL NOT NULL DEFAULT 0.0, algorithm_version INTEGER NOT NULL DEFAULT 2, " +
			"ferine_x INTEGER, ferine_y INTEGER, anchor_confidence REAL NOT NULL DEFAULT 0.0, " +
			"committed INTEGER NOT NULL DEFAULT 0, first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL)");
		exec("CREATE TABLE IF NOT EXISTS global_tile_revisions (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
			"image_sha256 TEXT NOT NULL, confidence REAL NOT NULL, source_session_id INTEGER, " +
			"source_observed_tile_id INTEGER, water_hash INTEGER, water_weight INTEGER, " +
			"created_at INTEGER NOT NULL, selected INTEGER NOT NULL DEFAULT 0)");
		exec("CREATE TABLE IF NOT EXISTS global_tiles (" +
			"ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, selected_revision_id INTEGER NOT NULL, " +
			"first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL, PRIMARY KEY(ferine_x, ferine_y))");
		exec("CREATE TABLE IF NOT EXISTS session_anchor_candidates (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, offset_x INTEGER NOT NULL, " +
			"offset_y INTEGER NOT NULL, confidence REAL NOT NULL, supporting_tiles INTEGER NOT NULL, " +
			"conflicting_tiles INTEGER NOT NULL, score REAL NOT NULL, source TEXT NOT NULL, " +
			"status TEXT NOT NULL DEFAULT 'candidate', created_at INTEGER NOT NULL)");
		exec("CREATE TABLE IF NOT EXISTS tile_conflicts (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
			"existing_revision_id INTEGER, incoming_observed_tile_id INTEGER, existing_sha256 TEXT, " +
			"incoming_sha256 TEXT NOT NULL, existing_confidence REAL, incoming_confidence REAL NOT NULL, " +
			"source_session_id INTEGER, reason TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'unresolved', " +
			"created_at INTEGER NOT NULL)");
		exec("CREATE INDEX IF NOT EXISTS idx_observed_session_coord ON observed_tiles(session_id, session_x, session_y)");
		exec("CREATE INDEX IF NOT EXISTS idx_observed_ferine_coord ON observed_tiles(ferine_x, ferine_y)");
		exec("CREATE INDEX IF NOT EXISTS idx_revisions_coord ON global_tile_revisions(ferine_x, ferine_y)");

		seedMetadata("coordinate_system", "ferine-legacy-tile-v1");
		seedMetadata("basemap_required", "false");
		seedMetadata("basemap_mode", "none");
		seedMetadata("canonical_anchor_features", "water"); // becomes "water,cliff" with a basemap
		seedMetadata("legacy_hash_algorithm_version", String.valueOf(TileFingerprint.ALGO_LEGACY));
		seedMetadata("permanent_fingerprint_algorithm_version", String.valueOf(PermanentTerrainFingerprint.ALGORITHM_VERSION));
	}

	// ---- v2: historical stamp (no schema delta) ---------------------------------------

	private void migrateToV2() throws SQLException {
		// Phase A shipped SCHEMA_VERSION=2 with the same tables created in v1. No change.
	}

	// ---- v3: additive feature tables --------------------------------------------------

	private void migrateToV3() throws SQLException {
		exec("CREATE TABLE IF NOT EXISTS map_layers (" +
			"id INTEGER PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL, depth INTEGER, " +
			"globally_commit_allowed INTEGER NOT NULL DEFAULT 1)");
		exec("INSERT OR IGNORE INTO map_layers(id, name, kind, depth, globally_commit_allowed) VALUES" +
			"(0,'Surface','surface',0,1)," +
			"(1,'Cave Level 1','cave',1,1)," +
			"(2,'Cave Level 2','cave',2,1)," +
			"(3,'Cave Level 3','cave',3,1)," +
			"(4,'Cave Level 4','cave',4,1)," +
			"(5,'Cave Level 5','cave',5,1)," +
			"(99,'Cave Unknown','cave_unknown',NULL,0)");

		exec("CREATE TABLE IF NOT EXISTS map_position_segments (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, segment_index INTEGER NOT NULL, " +
			"started_at INTEGER NOT NULL, ended_at INTEGER, start_reason TEXT NOT NULL, end_reason TEXT, " +
			"layer_id INTEGER NOT NULL DEFAULT 0, anchor_status TEXT NOT NULL DEFAULT 'unanchored', " +
			"anchor_confidence REAL NOT NULL DEFAULT 0.0, anchor_source TEXT, local_island_id INTEGER, " +
			"island_offset_x INTEGER, island_offset_y INTEGER, ferine_origin_x INTEGER, ferine_origin_y INTEGER, " +
			"notes TEXT, UNIQUE(session_id, segment_index))");

		exec("CREATE TABLE IF NOT EXISTS local_session_islands (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, layer_id INTEGER NOT NULL DEFAULT 0, " +
			"created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'unanchored', " +
			"anchor_status TEXT NOT NULL DEFAULT 'none', anchor_confidence REAL NOT NULL DEFAULT 0.0, " +
			"ferine_origin_x INTEGER, ferine_origin_y INTEGER, notes TEXT)");
		exec("CREATE TABLE IF NOT EXISTS session_island_link (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, segment_id INTEGER, " +
			"island_id INTEGER NOT NULL, offset_x INTEGER NOT NULL DEFAULT 0, offset_y INTEGER NOT NULL DEFAULT 0, " +
			"confidence REAL NOT NULL DEFAULT 0.0, source TEXT NOT NULL, created_at INTEGER NOT NULL, " +
			"UNIQUE(session_id, segment_id, island_id))");
		exec("CREATE TABLE IF NOT EXISTS local_match_candidates (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, segment_id INTEGER, " +
			"candidate_island_id INTEGER NOT NULL, offset_x INTEGER NOT NULL, offset_y INTEGER NOT NULL, " +
			"confidence REAL NOT NULL, supporting_grids INTEGER NOT NULL DEFAULT 0, " +
			"supporting_tiles INTEGER NOT NULL DEFAULT 0, conflicting_tiles INTEGER NOT NULL DEFAULT 0, " +
			"source TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'candidate', created_at INTEGER NOT NULL)");

		exec("CREATE TABLE IF NOT EXISTS pois (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, stable_key TEXT NOT NULL UNIQUE, catalog_id TEXT, " +
			"resource_name TEXT NOT NULL, display_name TEXT, layer_id INTEGER NOT NULL DEFAULT 0, " +
			"ferine_x INTEGER, ferine_y INTEGER, local_island_id INTEGER, island_x INTEGER, island_y INTEGER, " +
			"segment_id INTEGER, segment_x INTEGER, segment_y INTEGER, first_seen_at INTEGER NOT NULL, " +
			"last_seen_at INTEGER NOT NULL, last_seen_session_id INTEGER, last_seen_segment_id INTEGER, " +
			"confidence REAL NOT NULL DEFAULT 0.0, status TEXT NOT NULL DEFAULT 'observed', " +
			"privacy_class TEXT NOT NULL DEFAULT 'public', exportable INTEGER NOT NULL DEFAULT 1, " +
			"source TEXT NOT NULL DEFAULT 'auto')");
		exec("CREATE TABLE IF NOT EXISTS poi_observations (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, poi_id INTEGER, session_id INTEGER NOT NULL, segment_id INTEGER, " +
			"layer_id INTEGER NOT NULL DEFAULT 0, resource_name TEXT NOT NULL, all_resource_names TEXT, tooltip TEXT, " +
			"local_x INTEGER, local_y INTEGER, island_id INTEGER, island_x INTEGER, island_y INTEGER, " +
			"ferine_x INTEGER, ferine_y INTEGER, neg_bc_x INTEGER, neg_bc_y INTEGER, neg_bs_x INTEGER, neg_bs_y INTEGER, " +
			"observed_at INTEGER NOT NULL, confidence REAL NOT NULL DEFAULT 0.0, source TEXT NOT NULL)");

		exec("CREATE TABLE IF NOT EXISTS claim_regions (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, stable_key TEXT UNIQUE, owner_label TEXT, " +
			"owner_type TEXT NOT NULL DEFAULT 'unknown', layer_id INTEGER NOT NULL DEFAULT 0, " +
			"first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL, confidence REAL NOT NULL DEFAULT 0.0, " +
			"status TEXT NOT NULL DEFAULT 'observed', privacy_class TEXT NOT NULL DEFAULT 'private', " +
			"exportable INTEGER NOT NULL DEFAULT 0)");
		exec("CREATE TABLE IF NOT EXISTS claim_owner_observations (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, claim_region_id INTEGER, session_id INTEGER NOT NULL, " +
			"segment_id INTEGER, layer_id INTEGER NOT NULL DEFAULT 0, owner_label TEXT NOT NULL, " +
			"owner_type TEXT NOT NULL DEFAULT 'unknown', overlay_mask INTEGER, local_x INTEGER, local_y INTEGER, " +
			"island_id INTEGER, island_x INTEGER, island_y INTEGER, ferine_x INTEGER, ferine_y INTEGER, " +
			"observed_at INTEGER NOT NULL, confidence REAL NOT NULL DEFAULT 0.0, source TEXT NOT NULL)");
		exec("CREATE TABLE IF NOT EXISTS claim_region_tiles (" +
			"claim_region_id INTEGER NOT NULL, layer_id INTEGER NOT NULL DEFAULT 0, ferine_x INTEGER, ferine_y INTEGER, " +
			"local_island_id INTEGER, island_x INTEGER, island_y INTEGER, segment_id INTEGER, segment_x INTEGER, " +
			"segment_y INTEGER, observed_at INTEGER NOT NULL, source TEXT NOT NULL, " +
			"PRIMARY KEY(claim_region_id, layer_id, ferine_x, ferine_y, local_island_id, island_x, island_y, segment_id, segment_x, segment_y))");
		exec("CREATE TABLE IF NOT EXISTS claim_objects (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, claim_region_id INTEGER, poi_id INTEGER, resource_name TEXT NOT NULL, " +
			"object_type TEXT NOT NULL, owner_label TEXT, owner_confidence REAL NOT NULL DEFAULT 0.0, owner_source TEXT, " +
			"layer_id INTEGER NOT NULL DEFAULT 0, ferine_x INTEGER, ferine_y INTEGER, local_island_id INTEGER, " +
			"island_x INTEGER, island_y INTEGER, segment_id INTEGER, segment_x INTEGER, segment_y INTEGER, " +
			"observed_at INTEGER NOT NULL, privacy_class TEXT NOT NULL DEFAULT 'private', exportable INTEGER NOT NULL DEFAULT 0)");

		exec("CREATE TABLE IF NOT EXISTS travel_nodes (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, stable_key TEXT NOT NULL UNIQUE, poi_id INTEGER, " +
			"node_type TEXT NOT NULL, display_name TEXT, resource_name TEXT, layer_id INTEGER NOT NULL DEFAULT 0, " +
			"ferine_x INTEGER, ferine_y INTEGER, local_island_id INTEGER, island_x INTEGER, island_y INTEGER, " +
			"segment_id INTEGER, segment_x INTEGER, segment_y INTEGER, first_seen_at INTEGER NOT NULL, " +
			"last_seen_at INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'observed', " +
			"privacy_class TEXT NOT NULL DEFAULT 'public', exportable INTEGER NOT NULL DEFAULT 1)");
		exec("CREATE TABLE IF NOT EXISTS travel_edges (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, from_node_id INTEGER NOT NULL, to_node_id INTEGER, " +
			"destination_label TEXT, edge_type TEXT NOT NULL, source TEXT NOT NULL, confidence REAL NOT NULL DEFAULT 0.0, " +
			"first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'observed', " +
			"exportable INTEGER NOT NULL DEFAULT 1)");
		exec("CREATE TABLE IF NOT EXISTS travel_edge_observations (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, edge_id INTEGER, from_node_id INTEGER NOT NULL, " +
			"destination_label TEXT, widget_type TEXT, session_id INTEGER NOT NULL, segment_id INTEGER, " +
			"observed_at INTEGER NOT NULL, source TEXT NOT NULL, confidence REAL NOT NULL DEFAULT 0.0)");

		exec("CREATE TABLE IF NOT EXISTS pin_groups (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, parent_id INTEGER, name TEXT NOT NULL, color INTEGER, " +
			"icon_id TEXT, visible INTEGER NOT NULL DEFAULT 1, exportable INTEGER NOT NULL DEFAULT 1)");
		exec("CREATE TABLE IF NOT EXISTS manual_pins (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, description TEXT, group_id INTEGER, " +
			"layer_id INTEGER NOT NULL DEFAULT 0, ferine_x INTEGER, ferine_y INTEGER, local_island_id INTEGER, " +
			"island_x INTEGER, island_y INTEGER, segment_id INTEGER, segment_x INTEGER, segment_y INTEGER, " +
			"source_poi_id INTEGER, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, " +
			"privacy_class TEXT NOT NULL DEFAULT 'user', exportable INTEGER NOT NULL DEFAULT 1)");
		exec("CREATE TABLE IF NOT EXISTS pin_tags (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, color INTEGER)");
		exec("CREATE TABLE IF NOT EXISTS manual_pin_tags (" +
			"pin_id INTEGER NOT NULL, tag_id INTEGER NOT NULL, PRIMARY KEY(pin_id, tag_id))");

		exec("CREATE INDEX IF NOT EXISTS idx_pois_global ON pois(layer_id, ferine_x, ferine_y)");
		exec("CREATE INDEX IF NOT EXISTS idx_pois_local ON pois(local_island_id, layer_id, island_x, island_y)");
		exec("CREATE INDEX IF NOT EXISTS idx_claim_tiles_global ON claim_region_tiles(layer_id, ferine_x, ferine_y)");
		exec("CREATE INDEX IF NOT EXISTS idx_travel_nodes_global ON travel_nodes(layer_id, ferine_x, ferine_y)");
		exec("CREATE INDEX IF NOT EXISTS idx_segments_session ON map_position_segments(session_id, segment_index)");
		exec("CREATE INDEX IF NOT EXISTS idx_poi_obs_poi ON poi_observations(poi_id)");
	}

	// ---- v4: additive columns ---------------------------------------------------------

	private void migrateToV4() throws SQLException {
		addColumn("observed_tiles", "layer_id", "INTEGER NOT NULL DEFAULT 0");
		addColumn("observed_tiles", "segment_id", "INTEGER");
		addColumn("observed_tiles", "local_island_id", "INTEGER");
		addColumn("observed_tiles", "island_x", "INTEGER");
		addColumn("observed_tiles", "island_y", "INTEGER");
		addColumn("map_sessions", "active_segment_id", "INTEGER");
		addColumn("map_sessions", "island_id", "INTEGER");

		exec("CREATE INDEX IF NOT EXISTS idx_observed_gridname ON observed_tiles(grid_name)");
		exec("CREATE INDEX IF NOT EXISTS idx_observed_segment ON observed_tiles(segment_id)");
		exec("CREATE INDEX IF NOT EXISTS idx_observed_layer_ferine ON observed_tiles(layer_id, ferine_x, ferine_y)");
	}

	// ---- v5: layer-aware global tile rebuild ------------------------------------------

	private void migrateToV5() throws SQLException {
		// Already rebuilt? (defensive — a prior partial run cannot leave this half-done
		// because the whole step is transactional, but guard anyway.)
		if (columnExists("global_tiles", "layer_id") && columnExists("global_tile_revisions", "layer_id"))
			return;

		// --- global_tile_revisions (preserve ids so global_tiles.selected_revision_id stays valid) ---
		long revCount = count("global_tile_revisions");
		exec("CREATE TABLE global_tile_revisions_new (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, layer_id INTEGER NOT NULL DEFAULT 0, " +
			"ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, image_sha256 TEXT, confidence REAL, " +
			"source_session_id INTEGER, source_segment_id INTEGER, source_observed_tile_id INTEGER, " +
			"water_hash INTEGER, water_weight INTEGER, cliff_hash INTEGER, cliff_weight INTEGER, " +
			"created_at INTEGER, selected INTEGER NOT NULL DEFAULT 0)");
		exec("INSERT INTO global_tile_revisions_new " +
			"(id, layer_id, ferine_x, ferine_y, image_sha256, confidence, source_session_id, source_segment_id, " +
			" source_observed_tile_id, water_hash, water_weight, cliff_hash, cliff_weight, created_at, selected) " +
			"SELECT id, 0, ferine_x, ferine_y, image_sha256, confidence, source_session_id, NULL, " +
			" source_observed_tile_id, water_hash, water_weight, NULL, NULL, created_at, selected " +
			"FROM global_tile_revisions");
		verifyCount("global_tile_revisions_new", revCount, "global_tile_revisions");
		exec("DROP TABLE global_tile_revisions");
		exec("ALTER TABLE global_tile_revisions_new RENAME TO global_tile_revisions");
		exec("CREATE INDEX IF NOT EXISTS idx_revisions_coord ON global_tile_revisions(layer_id, ferine_x, ferine_y)");

		// --- global_tiles ---
		long tileCount = count("global_tiles");
		exec("CREATE TABLE global_tiles_new (" +
			"layer_id INTEGER NOT NULL DEFAULT 0, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
			"selected_revision_id INTEGER, first_seen_at INTEGER, last_seen_at INTEGER, " +
			"PRIMARY KEY(layer_id, ferine_x, ferine_y))");
		exec("INSERT INTO global_tiles_new (layer_id, ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at) " +
			"SELECT 0, ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at FROM global_tiles");
		verifyCount("global_tiles_new", tileCount, "global_tiles");
		exec("DROP TABLE global_tiles");
		exec("ALTER TABLE global_tiles_new RENAME TO global_tiles");
	}

	// ---- v6: layer-aware tile_conflicts -----------------------------------------------

	private void migrateToV6() throws SQLException {
		// Report §8.5 requires every spatial table to carry layer_id; tile_conflicts (which
		// stores ferine_x/y) was omitted from the §4 migration list. Add it with Phase 3.
		addColumn("tile_conflicts", "layer_id", "INTEGER NOT NULL DEFAULT 0");
		exec("CREATE INDEX IF NOT EXISTS idx_conflicts_coord ON tile_conflicts(layer_id, ferine_x, ferine_y)");
	}

	// ---- v7: non-surface relabel + interior/cellar layers -----------------------------

	private void migrateToV7() throws SQLException {
		// Live probing showed mnm==null is not always cave (interiors are too). Layer 99 is now
		// "Non-Surface Unknown"; add distinct, non-committable interior/cellar layers (handoff §2).
		exec("UPDATE map_layers SET name='Non-Surface Unknown', kind='non_surface_unknown', " +
			"depth=NULL, globally_commit_allowed=0 WHERE id=99");
		exec("INSERT OR IGNORE INTO map_layers(id, name, kind, depth, globally_commit_allowed) VALUES" +
			"(80,'Interior Unknown','interior_unknown',NULL,0)," +
			"(81,'Interior Ground','interior',0,0)," +
			"(82,'Interior Upper','interior',1,0)," +
			"(83,'Cellar','cellar',-1,0)");
	}

	// ---- v8: segment environment classification ---------------------------------------

	private void migrateToV8() throws SQLException {
		addColumn("map_position_segments", "environment_kind", "TEXT");
		addColumn("map_position_segments", "environment_confidence", "REAL NOT NULL DEFAULT 0.0");
		addColumn("map_position_segments", "environment_source", "TEXT");
		exec("CREATE TABLE IF NOT EXISTS segment_environment_observations (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, segment_id INTEGER NOT NULL, " +
			"observed_at INTEGER NOT NULL, evidence_type TEXT NOT NULL, evidence_value TEXT, resource_name TEXT, " +
			"tile_sample_x INTEGER, tile_sample_y INTEGER, confidence REAL NOT NULL DEFAULT 0.0, notes TEXT)");
		exec("CREATE INDEX IF NOT EXISTS idx_segenv_segment ON segment_environment_observations(segment_id)");
	}

	// ---- v9: cave-layer relative/absolute graph ---------------------------------------

	private void migrateToV9() throws SQLException {
		exec("CREATE TABLE IF NOT EXISTS cave_layer_nodes (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, local_island_id INTEGER, segment_id INTEGER, " +
			"relative_group_id INTEGER, relative_depth INTEGER, absolute_layer_id INTEGER, " +
			"confidence REAL NOT NULL DEFAULT 0.0, source TEXT NOT NULL, created_at INTEGER NOT NULL, " +
			"updated_at INTEGER NOT NULL)");
		exec("CREATE TABLE IF NOT EXISTS cave_layer_edges (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, from_node_id INTEGER NOT NULL, to_node_id INTEGER NOT NULL, " +
			"delta_depth INTEGER NOT NULL, transition_type TEXT NOT NULL, source_resource TEXT, source_poi_id INTEGER, " +
			"confidence REAL NOT NULL DEFAULT 0.0, observed_at INTEGER NOT NULL, session_id INTEGER, segment_id INTEGER, " +
			"notes TEXT)");
		exec("CREATE INDEX IF NOT EXISTS idx_cave_nodes_segment ON cave_layer_nodes(segment_id)");
		exec("CREATE INDEX IF NOT EXISTS idx_cave_edges_from ON cave_layer_edges(from_node_id)");
	}

	// ---- v10: groups / tags / labels / search retrieval layer (groups-tags handoff §5-9) ---

	private void migrateToV10() throws SQLException {
		// Generic curated groups (folders) — apply across POIs, pins, claims, travel (not pins-only).
		exec("CREATE TABLE IF NOT EXISTS map_groups (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, parent_id INTEGER, name TEXT NOT NULL, " +
			"slug TEXT NOT NULL UNIQUE, icon_id TEXT, color INTEGER, sort_order INTEGER NOT NULL DEFAULT 0, " +
			"visible INTEGER NOT NULL DEFAULT 1, exportable_default INTEGER NOT NULL DEFAULT 1, " +
			"privacy_default TEXT NOT NULL DEFAULT 'public')");
		// Canonical cross-cutting tag definitions (system + user).
		exec("CREATE TABLE IF NOT EXISTS map_tags (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, slug TEXT NOT NULL UNIQUE, " +
			"color INTEGER, icon_id TEXT, system_tag INTEGER NOT NULL DEFAULT 0)");

		// Per-type tag joins (handoff §5.4 — explicit joins, no polymorphic table). v3 already
		// shipped pin_tags as a *definitions* table + manual_pin_tags as the pin join, so the pin
		// join keeps its existing name and merely gains `source`; the rest follow the handoff names.
		exec("CREATE TABLE IF NOT EXISTS poi_tags (" +
			"poi_id INTEGER NOT NULL, tag_id INTEGER NOT NULL, source TEXT NOT NULL DEFAULT 'user', " +
			"PRIMARY KEY(poi_id, tag_id))");
		exec("CREATE TABLE IF NOT EXISTS travel_node_tags (" +
			"travel_node_id INTEGER NOT NULL, tag_id INTEGER NOT NULL, source TEXT NOT NULL DEFAULT 'user', " +
			"PRIMARY KEY(travel_node_id, tag_id))");
		exec("CREATE TABLE IF NOT EXISTS claim_region_tags (" +
			"claim_region_id INTEGER NOT NULL, tag_id INTEGER NOT NULL, source TEXT NOT NULL DEFAULT 'user', " +
			"PRIMARY KEY(claim_region_id, tag_id))");
		exec("CREATE TABLE IF NOT EXISTS claim_object_tags (" +
			"claim_object_id INTEGER NOT NULL, tag_id INTEGER NOT NULL, source TEXT NOT NULL DEFAULT 'user', " +
			"PRIMARY KEY(claim_object_id, tag_id))");
		addColumn("manual_pin_tags", "source", "TEXT NOT NULL DEFAULT 'user'");

		// Group assignment columns. POIs use the precise catalog/user split so Auto-POI catalog
		// defaults never clobber a user override (handoff §5.3, §10); others get a single group_id.
		addColumn("pois", "catalog_group_id", "INTEGER");
		addColumn("pois", "user_group_id", "INTEGER");
		addColumn("travel_nodes", "group_id", "INTEGER");
		addColumn("claim_regions", "group_id", "INTEGER");
		addColumn("claim_objects", "group_id", "INTEGER");
		// manual_pins already carries group_id (v3); it references map_groups going forward.

		// Labels / aliases / searchable names (handoff §6).
		exec("CREATE TABLE IF NOT EXISTS map_labels (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, item_type TEXT NOT NULL, item_id INTEGER NOT NULL, " +
			"label TEXT NOT NULL, normalized_label TEXT NOT NULL, label_kind TEXT NOT NULL DEFAULT 'display', " +
			"source TEXT NOT NULL DEFAULT 'user', created_at INTEGER NOT NULL)");
		exec("CREATE INDEX IF NOT EXISTS idx_map_labels_item ON map_labels(item_type, item_id)");
		exec("CREATE INDEX IF NOT EXISTS idx_map_labels_norm ON map_labels(normalized_label)");

		// Simple search index (handoff §7 — LIKE for now, FTS later).
		exec("CREATE TABLE IF NOT EXISTS map_search_entries (" +
			"id INTEGER PRIMARY KEY AUTOINCREMENT, item_type TEXT NOT NULL, item_id INTEGER NOT NULL, " +
			"layer_id INTEGER, group_id INTEGER, search_text TEXT NOT NULL, normalized_text TEXT NOT NULL, " +
			"privacy_class TEXT NOT NULL DEFAULT 'public', exportable INTEGER NOT NULL DEFAULT 1, " +
			"updated_at INTEGER NOT NULL)");
		exec("CREATE INDEX IF NOT EXISTS idx_search_norm ON map_search_entries(normalized_text)");
		exec("CREATE INDEX IF NOT EXISTS idx_search_item ON map_search_entries(item_type, item_id)");
		exec("CREATE INDEX IF NOT EXISTS idx_poi_tags_tag ON poi_tags(tag_id)");
		exec("CREATE INDEX IF NOT EXISTS idx_travel_node_tags_tag ON travel_node_tags(tag_id)");

		seedDefaultGroups();
		seedSystemTags();
	}

	// ---- v11: hide hearth/runestone Auto-POIs from the map (corrected UI handoff §8.3) ----------

	private void migrateToV11() throws SQLException {
		addColumn("pois", "hidden", "INTEGER NOT NULL DEFAULT 0");
		if (tableExists("pois")) {
			exec("UPDATE pois SET hidden=1, exportable=0 " +
				"WHERE resource_name IN ('gfx/terobjs/runestone','gfx/terobjs/hearth','gfx/terobjs/hearth-play')");
		}
	}

	/** Seed the curated default groups (handoff §8). Idempotent via slug uniqueness. */
	private void seedDefaultGroups() throws SQLException {
		String[][] groups = {
			{"Mines", "mines"}, {"Caves", "caves"}, {"Travel", "travel"}, {"Claims", "claims"},
			{"Resources", "resources"}, {"Private", "private"}, {"User Pins", "user-pins"},
			{"Villages", "villages"}, {"Roads", "roads"}, {"Review", "review"}
		};
		try (PreparedStatement ps = db.prepareStatement(
				"INSERT OR IGNORE INTO map_groups(name, slug, sort_order, privacy_default) VALUES(?,?,?,?)")) {
			for (int i = 0; i < groups.length; i++) {
				ps.setString(1, groups[i][0]);
				ps.setString(2, groups[i][1]);
				ps.setInt(3, i);
				ps.setString(4, groups[i][1].equals("private") ? "private" : "public");
				ps.executeUpdate();
			}
		}
	}

	/** Seed the system tags (handoff §9), all with {@code system_tag = 1}. Idempotent via slug uniqueness. */
	private void seedSystemTags() throws SQLException {
		String[] tags = {
			"private", "export-off", "unresolved", "needs-review", "high-value", "dangerous",
			"surface", "cave", "interior", "non-surface-unknown", "foreign", "own", "unknown-owner",
			"auto-detected", "manual", "travel-node", "claim-object", "label-only", "stale", "missing", "conflicted"
		};
		try (PreparedStatement ps = db.prepareStatement(
				"INSERT OR IGNORE INTO map_tags(name, slug, system_tag) VALUES(?,?,1)")) {
			for (String t : tags) {
				ps.setString(1, t);
				ps.setString(2, t);
				ps.executeUpdate();
			}
		}
	}

	// ---- helpers ----------------------------------------------------------------------

	int getUserVersion() throws SQLException {
		try (Statement st = db.createStatement();
		     ResultSet rs = st.executeQuery("PRAGMA user_version")) {
			return rs.next() ? rs.getInt(1) : 0;
		}
	}

	private void setUserVersion(int version) throws SQLException {
		try (Statement st = db.createStatement()) {
			st.execute("PRAGMA user_version = " + version); // version is an int constant; safe to inline
		}
	}

	boolean tableExists(String table) throws SQLException {
		try (PreparedStatement ps = db.prepareStatement(
				"SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
			ps.setString(1, table);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
	}

	boolean columnExists(String table, String column) throws SQLException {
		// PRAGMA table_info() does not accept a bound parameter; the table name here is
		// always a code constant, never user input.
		try (Statement st = db.createStatement();
		     ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
			while (rs.next()) {
				if (column.equalsIgnoreCase(rs.getString("name")))
					return true;
			}
			return false;
		}
	}

	void exec(String sql) throws SQLException {
		try (Statement st = db.createStatement()) {
			st.execute(sql);
		}
	}

	private void addColumn(String table, String column, String typeAndConstraints) throws SQLException {
		if (!columnExists(table, column))
			exec("ALTER TABLE " + table + " ADD COLUMN " + column + " " + typeAndConstraints);
	}

	private long count(String table) throws SQLException {
		try (Statement st = db.createStatement();
		     ResultSet rs = st.executeQuery("SELECT count(*) FROM " + table)) {
			return rs.next() ? rs.getLong(1) : 0;
		}
	}

	private void verifyCount(String table, long expected, String label) throws SQLException {
		long got = count(table);
		if (got != expected)
			throw new SQLException("row-count mismatch rebuilding " + label + ": expected " + expected + ", copied " + got);
	}

	void setMetadata(String key, String value) throws SQLException {
		try (PreparedStatement ps = db.prepareStatement(
				"INSERT INTO metadata(key, value) VALUES(?, ?) " +
				"ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
			ps.setString(1, key);
			ps.setString(2, value);
			ps.executeUpdate();
		}
	}

	private void seedMetadata(String key, String value) throws SQLException {
		try (PreparedStatement ps = db.prepareStatement("INSERT OR IGNORE INTO metadata(key, value) VALUES(?, ?)")) {
			ps.setString(1, key);
			ps.setString(2, value);
			ps.executeUpdate();
		}
	}

	String getMetadata(String key) throws SQLException {
		try (PreparedStatement ps = db.prepareStatement("SELECT value FROM metadata WHERE key=?")) {
			ps.setString(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? rs.getString(1) : null;
			}
		}
	}
}
