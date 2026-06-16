package haven.geoloc;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

/**
 * SQLite-backed {@link MasterMapStore} (revised basemap-optional plan, Phase A).
 *
 * <p>Lives outside any volatile build/release directory — default
 * {@code ~/.lionclient/maps/master_map.sqlite} (override with {@code -Dlionclient.mapdb}).
 * One JDBC connection, every method synchronized, so the observation worker and UI share
 * it safely. The global map is built only via non-destructive revisions; disagreeing
 * permanent terrain produces a conflict row rather than an overwrite.
 *
 * <p>Cliff columns exist but stay empty: the legacy {@code geoloc.dat} is water-only, so
 * cliffs only become meaningful once a cliff-aware basemap index exists.
 */
public final class SQLiteMasterMapStore implements MasterMapStore {
	/** Target schema version; owned by {@link SQLiteSchemaMigrator} via {@code PRAGMA user_version}. */
	public static final int SCHEMA_VERSION = SQLiteSchemaMigrator.TARGET_VERSION;
	/** Max water-hash Hamming distance still considered "same permanent terrain". */
	private static final int WATER_MATCH_TOLERANCE = 10;

	private final Connection conn;

	public SQLiteMasterMapStore() throws SQLException {
		this(defaultDbFile());
	}

	public SQLiteMasterMapStore(File dbFile) throws SQLException {
		File parent = dbFile.getParentFile();
		if (parent != null)
			parent.mkdirs();
		conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
		try (Statement st = conn.createStatement()) {
			st.execute("PRAGMA journal_mode=WAL");
			st.execute("PRAGMA synchronous=NORMAL");
			st.execute("PRAGMA foreign_keys=ON");
			st.execute("PRAGMA busy_timeout=5000");
		}
		migrate();
	}

	public static File defaultDbFile() {
		String override = System.getProperty("lionclient.mapdb");
		if (override != null && !override.isEmpty())
			return new File(override);
		return new File(System.getProperty("user.home"), ".lionclient/maps/master_map.sqlite");
	}

	/**
	 * Bring the schema up to date via the real {@code PRAGMA user_version} migrator. The
	 * connection is shared, so guard it; migrations are transactional and preserve existing
	 * rows (failures roll back and propagate — the DB is never reset or deleted).
	 */
	private void migrate() throws SQLException {
		synchronized (this) {
			new SQLiteSchemaMigrator(conn).migrate();
		}
	}

	@Override
	public synchronized long startSession(String accountLabel, String characterName) {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO map_sessions(session_uuid, account_label, character_name, world_id, started_at) " +
				"VALUES(?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
			ps.setString(1, UUID.randomUUID().toString());
			ps.setString(2, accountLabel);
			ps.setString(3, characterName);
			ps.setString(4, "legacy");
			ps.setLong(5, now());
			ps.executeUpdate();
			try (ResultSet keys = ps.getGeneratedKeys()) {
				return keys.next() ? keys.getLong(1) : -1;
			}
		} catch (SQLException e) {
			throw new RuntimeException("startSession failed", e);
		}
	}

	@Override
	public synchronized void endSession(long sessionId) {
		try (PreparedStatement ps = conn.prepareStatement("UPDATE map_sessions SET ended_at=? WHERE id=?")) {
			ps.setLong(1, now());
			ps.setLong(2, sessionId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("endSession failed", e);
		}
	}

	@Override
	public synchronized long startSegment(long sessionId, int segmentIndex, int layerId, String startReason) {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO map_position_segments(session_id, segment_index, started_at, start_reason, layer_id, anchor_status) " +
				"VALUES(?,?,?,?,?, 'unanchored')", Statement.RETURN_GENERATED_KEYS)) {
			ps.setLong(1, sessionId);
			ps.setInt(2, segmentIndex);
			ps.setLong(3, now());
			ps.setString(4, startReason);
			ps.setInt(5, layerId);
			ps.executeUpdate();
			try (ResultSet keys = ps.getGeneratedKeys()) {
				return keys.next() ? keys.getLong(1) : -1;
			}
		} catch (SQLException e) {
			throw new RuntimeException("startSegment failed", e);
		}
	}

	@Override
	public synchronized void endSegment(long segmentId, String endReason) {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE map_position_segments SET ended_at=?, end_reason=? WHERE id=? AND ended_at IS NULL")) {
			ps.setLong(1, now());
			ps.setString(2, endReason);
			ps.setLong(3, segmentId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("endSegment failed", e);
		}
	}

	@Override
	public synchronized void setSegmentLayer(long segmentId, int layerId) {
		try (PreparedStatement ps = conn.prepareStatement("UPDATE map_position_segments SET layer_id=? WHERE id=?")) {
			ps.setInt(1, layerId);
			ps.setLong(2, segmentId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("setSegmentLayer failed", e);
		}
	}

	@Override
	public synchronized void setSegmentEnvironment(long segmentId, String environmentKind, double confidence,
	                                               String source, int layerId) {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE map_position_segments SET environment_kind=?, environment_confidence=?, " +
				"environment_source=?, layer_id=? WHERE id=?")) {
			ps.setString(1, environmentKind);
			ps.setDouble(2, confidence);
			ps.setString(3, source);
			ps.setInt(4, layerId);
			ps.setLong(5, segmentId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("setSegmentEnvironment failed", e);
		}
	}

	@Override
	public synchronized void addEnvironmentObservation(long sessionId, long segmentId, String evidenceType,
	                                                   String evidenceValue, String resourceName, Integer tileSampleX,
	                                                   Integer tileSampleY, double confidence, String notes) {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO segment_environment_observations(session_id, segment_id, observed_at, evidence_type, " +
				"evidence_value, resource_name, tile_sample_x, tile_sample_y, confidence, notes) VALUES(?,?,?,?,?,?,?,?,?,?)")) {
			ps.setLong(1, sessionId);
			ps.setLong(2, segmentId);
			ps.setLong(3, now());
			ps.setString(4, evidenceType);
			ps.setString(5, evidenceValue);
			ps.setString(6, resourceName);
			setIntOrNull(ps, 7, tileSampleX);
			setIntOrNull(ps, 8, tileSampleY);
			ps.setDouble(9, confidence);
			ps.setString(10, notes);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("addEnvironmentObservation failed", e);
		}
	}

	@Override
	public synchronized void setSegmentAnchor(long segmentId, String status, Integer offsetX, Integer offsetY,
	                                          double confidence, String source) {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE map_position_segments SET anchor_status=?, anchor_confidence=?, anchor_source=?, " +
				"ferine_origin_x=?, ferine_origin_y=? WHERE id=?")) {
			ps.setString(1, status);
			ps.setDouble(2, confidence);
			ps.setString(3, source);
			if (offsetX == null) ps.setNull(4, java.sql.Types.INTEGER); else ps.setInt(4, offsetX);
			if (offsetY == null) ps.setNull(5, java.sql.Types.INTEGER); else ps.setInt(5, offsetY);
			ps.setLong(6, segmentId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("setSegmentAnchor failed", e);
		}
	}

	@Override
	public synchronized void setSessionActiveSegment(long sessionId, long segmentId) {
		try (PreparedStatement ps = conn.prepareStatement("UPDATE map_sessions SET active_segment_id=? WHERE id=?")) {
			ps.setLong(1, segmentId);
			ps.setLong(2, sessionId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("setSessionActiveSegment failed", e);
		}
	}

	@Override
	public synchronized void setSessionAnchor(long sessionId, String status, Integer offsetX, Integer offsetY,
	                                          double confidence, String source, boolean locked) {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE map_sessions SET anchor_status=?, anchor_offset_x=?, anchor_offset_y=?, " +
				"anchor_confidence=?, anchor_source=?, anchor_locked=? WHERE id=?")) {
			ps.setString(1, status);
			if (offsetX == null) ps.setNull(2, java.sql.Types.INTEGER); else ps.setInt(2, offsetX);
			if (offsetY == null) ps.setNull(3, java.sql.Types.INTEGER); else ps.setInt(3, offsetY);
			ps.setDouble(4, confidence);
			ps.setString(5, source);
			ps.setInt(6, locked ? 1 : 0);
			ps.setLong(7, sessionId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("setSessionAnchor failed", e);
		}
	}

	@Override
	public synchronized SavedTile saveObservedTile(long sessionId, long segmentId, int layerId, String gridName, int sessionX, int sessionY,
	                                               BufferedImage image, PermanentTerrainFingerprint fp) {
		try {
			byte[] png = pngBytes(image);
			String sha = sha256Hex(png);
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT OR IGNORE INTO tile_images(sha256, tile_data, format, width, height, created_at) VALUES(?,?,?,?,?,?)")) {
				ps.setString(1, sha);
				ps.setBytes(2, png);
				ps.setString(3, "png");
				ps.setInt(4, image.getWidth());
				ps.setInt(5, image.getHeight());
				ps.setLong(6, now());
				ps.executeUpdate();
			}
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT INTO observed_tiles(session_id, segment_id, layer_id, grid_name, session_x, session_y, image_sha256, " +
					"water_weight, water_hash, cliff_weight, cliff_hash, feature_richness, algorithm_version, " +
					"first_seen_at, last_seen_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
				long t = now();
				ps.setLong(1, sessionId);
				if (segmentId < 0) ps.setNull(2, java.sql.Types.INTEGER); else ps.setLong(2, segmentId);
				ps.setInt(3, layerId);
				ps.setString(4, gridName);
				ps.setInt(5, sessionX);
				ps.setInt(6, sessionY);
				ps.setString(7, sha);
				ps.setInt(8, fp == null ? 0 : fp.waterWeight);
				if (fp == null) ps.setNull(9, java.sql.Types.INTEGER); else ps.setLong(9, fp.waterHash);
				ps.setInt(10, fp == null ? 0 : fp.cliffWeight);
				if (fp == null || fp.cliffWeight == 0) ps.setNull(11, java.sql.Types.INTEGER); else ps.setLong(11, fp.cliffHash);
				ps.setDouble(12, fp == null ? 0.0 : fp.featureRichness);
				ps.setInt(13, PermanentTerrainFingerprint.ALGORITHM_VERSION);
				ps.setLong(14, t);
				ps.setLong(15, t);
				ps.executeUpdate();
				try (ResultSet keys = ps.getGeneratedKeys()) {
					return new SavedTile(keys.next() ? keys.getLong(1) : -1, sha);
				}
			}
		} catch (SQLException | IOException e) {
			throw new RuntimeException("saveObservedTile failed", e);
		}
	}

	@Override
	public synchronized long addAnchorCandidate(long sessionId, int offsetX, int offsetY, double confidence,
	                                            int supportingTiles, int conflictingTiles, double score,
	                                            String source, String status) {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO session_anchor_candidates(session_id, offset_x, offset_y, confidence, " +
				"supporting_tiles, conflicting_tiles, score, source, status, created_at) VALUES(?,?,?,?,?,?,?,?,?,?)",
				Statement.RETURN_GENERATED_KEYS)) {
			ps.setLong(1, sessionId);
			ps.setInt(2, offsetX);
			ps.setInt(3, offsetY);
			ps.setDouble(4, confidence);
			ps.setInt(5, supportingTiles);
			ps.setInt(6, conflictingTiles);
			ps.setDouble(7, score);
			ps.setString(8, source);
			ps.setString(9, status);
			ps.setLong(10, now());
			ps.executeUpdate();
			try (ResultSet keys = ps.getGeneratedKeys()) {
				return keys.next() ? keys.getLong(1) : -1;
			}
		} catch (SQLException e) {
			throw new RuntimeException("addAnchorCandidate failed", e);
		}
	}

	@Override
	public synchronized void commitObservedTile(long observedId, int layerId, int ferineX, int ferineY, double confidence,
	                                            long waterHash, int waterWeight, String imageSha256, long sessionId) {
		try {
			// Mark the observation anchored + committed (record the resolved layer/coord).
			try (PreparedStatement ps = conn.prepareStatement(
					"UPDATE observed_tiles SET layer_id=?, ferine_x=?, ferine_y=?, anchor_confidence=?, committed=1, last_seen_at=? WHERE id=?")) {
				ps.setInt(1, layerId);
				ps.setInt(2, ferineX);
				ps.setInt(3, ferineY);
				ps.setDouble(4, confidence);
				ps.setLong(5, now());
				ps.setLong(6, observedId);
				ps.executeUpdate();
			}
			// Look up the currently-selected global revision at this (layer, coord).
			String existingSha = null;
			long existingWaterHash = 0;
			boolean existingWaterHashSet = false;
			double existingConf = 0;
			long existingRevId = -1;
			try (PreparedStatement ps = conn.prepareStatement(
					"SELECT g.selected_revision_id, r.image_sha256, r.water_hash, r.confidence " +
					"FROM global_tiles g JOIN global_tile_revisions r ON r.id=g.selected_revision_id " +
					"WHERE g.layer_id=? AND g.ferine_x=? AND g.ferine_y=?")) {
				ps.setInt(1, layerId);
				ps.setInt(2, ferineX);
				ps.setInt(3, ferineY);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next()) {
						existingRevId = rs.getLong(1);
						existingSha = rs.getString(2);
						existingWaterHash = rs.getLong(3);
						existingWaterHashSet = !rs.wasNull();
						existingConf = rs.getDouble(4);
					}
				}
			}
			if (existingSha == null) {
				long revId = insertRevision(layerId, ferineX, ferineY, imageSha256, confidence, sessionId, observedId, waterHash, waterWeight, true);
				try (PreparedStatement ps = conn.prepareStatement(
						"INSERT INTO global_tiles(layer_id, ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at) VALUES(?,?,?,?,?,?)")) {
					long t = now();
					ps.setInt(1, layerId);
					ps.setInt(2, ferineX);
					ps.setInt(3, ferineY);
					ps.setLong(4, revId);
					ps.setLong(5, t);
					ps.setLong(6, t);
					ps.executeUpdate();
				}
				return;
			}
			if (existingSha.equals(imageSha256)) {
				touchGlobal(layerId, ferineX, ferineY);
				return; // identical image, nothing to do but bump last_seen
			}
			// Different image at the same coord. Same permanent terrain -> revision; else conflict.
			boolean permanentMatch = existingWaterHashSet && (Long.bitCount(existingWaterHash ^ waterHash) <= WATER_MATCH_TOLERANCE);
			if (permanentMatch) {
				boolean select = confidence >= existingConf;
				long revId = insertRevision(layerId, ferineX, ferineY, imageSha256, confidence, sessionId, observedId, waterHash, waterWeight, select);
				if (select) {
					try (PreparedStatement ps = conn.prepareStatement(
							"UPDATE global_tiles SET selected_revision_id=?, last_seen_at=? WHERE layer_id=? AND ferine_x=? AND ferine_y=?")) {
						ps.setLong(1, revId);
						ps.setLong(2, now());
						ps.setInt(3, layerId);
						ps.setInt(4, ferineX);
						ps.setInt(5, ferineY);
						ps.executeUpdate();
					}
				} else {
					touchGlobal(layerId, ferineX, ferineY);
				}
			} else {
				try (PreparedStatement ps = conn.prepareStatement(
						"INSERT INTO tile_conflicts(layer_id, ferine_x, ferine_y, existing_revision_id, incoming_observed_tile_id, " +
						"existing_sha256, incoming_sha256, existing_confidence, incoming_confidence, source_session_id, " +
						"reason, status, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
					ps.setInt(1, layerId);
					ps.setInt(2, ferineX);
					ps.setInt(3, ferineY);
					ps.setLong(4, existingRevId);
					ps.setLong(5, observedId);
					ps.setString(6, existingSha);
					ps.setString(7, imageSha256);
					ps.setDouble(8, existingConf);
					ps.setDouble(9, confidence);
					ps.setLong(10, sessionId);
					ps.setString(11, "permanent_feature_conflict");
					ps.setString(12, "unresolved");
					ps.setLong(13, now());
					ps.executeUpdate();
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("commitObservedTile failed", e);
		}
	}

	private long insertRevision(int layerId, int fx, int fy, String sha, double conf, long sessionId, long observedId,
	                            long waterHash, int waterWeight, boolean selected) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO global_tile_revisions(layer_id, ferine_x, ferine_y, image_sha256, confidence, source_session_id, " +
				"source_observed_tile_id, water_hash, water_weight, created_at, selected) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
				Statement.RETURN_GENERATED_KEYS)) {
			ps.setInt(1, layerId);
			ps.setInt(2, fx);
			ps.setInt(3, fy);
			ps.setString(4, sha);
			ps.setDouble(5, conf);
			ps.setLong(6, sessionId);
			ps.setLong(7, observedId);
			ps.setLong(8, waterHash);
			ps.setInt(9, waterWeight);
			ps.setLong(10, now());
			ps.setInt(11, selected ? 1 : 0);
			ps.executeUpdate();
			try (ResultSet keys = ps.getGeneratedKeys()) {
				return keys.next() ? keys.getLong(1) : -1;
			}
		}
	}

	private void touchGlobal(int layerId, int fx, int fy) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE global_tiles SET last_seen_at=? WHERE layer_id=? AND ferine_x=? AND ferine_y=?")) {
			ps.setLong(1, now());
			ps.setInt(2, layerId);
			ps.setInt(3, fx);
			ps.setInt(4, fy);
			ps.executeUpdate();
		}
	}

	@Override
	public synchronized List<MapTileImage> loadGlobalTilesInRange(int layerId, int minX, int minY, int maxX, int maxY) {
		List<MapTileImage> out = new ArrayList<MapTileImage>();
		try (PreparedStatement ps = conn.prepareStatement(
				"SELECT g.ferine_x, g.ferine_y, t.tile_data, r.confidence, o.grid_name FROM global_tiles g " +
				"JOIN global_tile_revisions r ON r.id=g.selected_revision_id " +
				"JOIN tile_images t ON t.sha256=r.image_sha256 " +
				"LEFT JOIN observed_tiles o ON o.id=r.source_observed_tile_id " +
				"WHERE g.layer_id=? AND g.ferine_x BETWEEN ? AND ? AND g.ferine_y BETWEEN ? AND ?")) {
			ps.setInt(1, layerId);
			ps.setInt(2, minX);
			ps.setInt(3, maxX);
			ps.setInt(4, minY);
			ps.setInt(5, maxY);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next())
					out.add(new MapTileImage(rs.getInt(1), rs.getInt(2), rs.getBytes(3), rs.getDouble(4), rs.getString(5)));
			}
		} catch (SQLException e) {
			throw new RuntimeException("loadGlobalTilesInRange failed", e);
		}
		return out;
	}

	@Override
	public synchronized List<SessionSummary> listSessions() {
		List<SessionSummary> out = new ArrayList<SessionSummary>();
		try (PreparedStatement ps = conn.prepareStatement(
				"SELECT s.id, s.character_name, s.account_label, s.started_at, s.ended_at, s.anchor_status, " +
				"(SELECT count(*) FROM observed_tiles o WHERE o.session_id=s.id) AS tiles " +
				"FROM map_sessions s ORDER BY s.started_at DESC")) {
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					long ended = rs.getLong(5);
					boolean wasEnded = !rs.wasNull();
					String anchorStatus = rs.getString(6);
					boolean anchored = anchorStatus != null && !"unanchored".equalsIgnoreCase(anchorStatus) && !"none".equalsIgnoreCase(anchorStatus);
					out.add(new SessionSummary(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4),
							wasEnded ? Long.valueOf(ended) : null, rs.getInt(7), anchored));
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("listSessions failed", e);
		}
		return out;
	}

	@Override
	public synchronized List<PoiSummary> listPois() {
		List<PoiSummary> out = new ArrayList<PoiSummary>();
		try (PreparedStatement ps = conn.prepareStatement(
				"SELECT p.id, p.display_name, p.resource_name, p.layer_id, p.ferine_x, p.ferine_y, " +
				"COALESCE(ug.name, cg.name) AS gname, COALESCE(ug.slug, cg.slug) AS gslug, " +
				"p.privacy_class, p.exportable, " +
				"(SELECT group_concat(t.slug, ',') FROM poi_tags pt JOIN map_tags t ON t.id=pt.tag_id WHERE pt.poi_id=p.id) AS tags " +
				"FROM pois p LEFT JOIN map_groups ug ON ug.id=p.user_group_id LEFT JOIN map_groups cg ON cg.id=p.catalog_group_id " +
				"WHERE COALESCE(p.hidden,0)=0 ORDER BY p.last_seen_at DESC")) {
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					int fx = rs.getInt(5); boolean fxNull = rs.wasNull();
					int fy = rs.getInt(6); boolean fyNull = rs.wasNull();
					String label = rs.getString(2);
					if (label == null || label.isEmpty()) {
						String res = rs.getString(3);
						label = (res == null) ? "POI" : res.substring(res.lastIndexOf('/') + 1);
					}
					out.add(new PoiSummary(rs.getLong(1), label, rs.getString(3), rs.getInt(4),
							fxNull ? null : Integer.valueOf(fx), fyNull ? null : Integer.valueOf(fy),
							rs.getString(7), rs.getString(8), rs.getString(11), rs.getString(9), rs.getInt(10) != 0));
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("listPois failed", e);
		}
		return out;
	}

	@Override
	public synchronized List<MapTileImage> loadSessionTilesInRange(long sessionId, int layerId, int minX, int minY, int maxX, int maxY) {
		List<MapTileImage> out = new ArrayList<MapTileImage>();
		// Newest observation wins per session-grid coord (a coord may be re-observed within a session).
		try (PreparedStatement ps = conn.prepareStatement(
				"SELECT o.session_x, o.session_y, t.tile_data, o.anchor_confidence, o.grid_name, MAX(o.last_seen_at) " +
				"FROM observed_tiles o JOIN tile_images t ON t.sha256=o.image_sha256 " +
				"WHERE o.session_id=? AND o.layer_id=? AND o.session_x BETWEEN ? AND ? AND o.session_y BETWEEN ? AND ? " +
				"GROUP BY o.session_x, o.session_y")) {
			ps.setLong(1, sessionId);
			ps.setInt(2, layerId);
			ps.setInt(3, minX);
			ps.setInt(4, maxX);
			ps.setInt(5, minY);
			ps.setInt(6, maxY);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next())
					out.add(new MapTileImage(rs.getInt(1), rs.getInt(2), rs.getBytes(3), rs.getDouble(4), rs.getString(5)));
			}
		} catch (SQLException e) {
			throw new RuntimeException("loadSessionTilesInRange failed", e);
		}
		return out;
	}

	@Override
	public synchronized long recordAutoPoi(AutoPoiObservation o) {
		try {
			long t = o.observedAt;
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT INTO pois(stable_key, catalog_id, resource_name, display_name, layer_id, ferine_x, ferine_y, " +
					"local_island_id, island_x, island_y, segment_id, segment_x, segment_y, first_seen_at, last_seen_at, " +
					"last_seen_session_id, last_seen_segment_id, confidence, status, privacy_class, exportable, source) " +
					"VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'observed', ?, ?, ?) " +
					"ON CONFLICT(stable_key) DO UPDATE SET " +
					"last_seen_at=excluded.last_seen_at, last_seen_session_id=excluded.last_seen_session_id, " +
					"last_seen_segment_id=excluded.last_seen_segment_id, " +
					"confidence=max(pois.confidence, excluded.confidence), status='observed', " +
					"ferine_x=COALESCE(pois.ferine_x, excluded.ferine_x), ferine_y=COALESCE(pois.ferine_y, excluded.ferine_y), " +
					"local_island_id=COALESCE(pois.local_island_id, excluded.local_island_id), " +
					"island_x=COALESCE(pois.island_x, excluded.island_x), island_y=COALESCE(pois.island_y, excluded.island_y)")) {
				int i = 1;
				ps.setString(i++, o.stableKey);
				ps.setString(i++, o.catalogId);
				ps.setString(i++, o.resourceName);
				ps.setString(i++, o.displayName);
				ps.setInt(i++, o.layerId);
				setIntOrNull(ps, i++, o.ferineX);
				setIntOrNull(ps, i++, o.ferineY);
				setIntOrNull(ps, i++, o.islandId);
				setIntOrNull(ps, i++, o.islandX);
				setIntOrNull(ps, i++, o.islandY);
				if (o.segmentId < 0) ps.setNull(i++, java.sql.Types.INTEGER); else ps.setLong(i++, o.segmentId);
				ps.setInt(i++, o.segX);
				ps.setInt(i++, o.segY);
				ps.setLong(i++, t);
				ps.setLong(i++, t);
				ps.setLong(i++, o.sessionId);
				if (o.segmentId < 0) ps.setNull(i++, java.sql.Types.INTEGER); else ps.setLong(i++, o.segmentId);
				ps.setDouble(i++, o.confidence);
				ps.setString(i++, o.privacyClass);
				ps.setInt(i++, o.exportable ? 1 : 0);
				ps.setString(i++, o.source);
				ps.executeUpdate();
			}
			long poiId;
			try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM pois WHERE stable_key=?")) {
				ps.setString(1, o.stableKey);
				try (ResultSet rs = ps.executeQuery()) {
					poiId = rs.next() ? rs.getLong(1) : -1;
				}
			}
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT INTO poi_observations(poi_id, session_id, segment_id, layer_id, resource_name, all_resource_names, " +
					"tooltip, local_x, local_y, island_id, island_x, island_y, ferine_x, ferine_y, neg_bc_x, neg_bc_y, " +
					"neg_bs_x, neg_bs_y, observed_at, confidence, source) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
				int i = 1;
				ps.setLong(i++, poiId);
				ps.setLong(i++, o.sessionId);
				if (o.segmentId < 0) ps.setNull(i++, java.sql.Types.INTEGER); else ps.setLong(i++, o.segmentId);
				ps.setInt(i++, o.layerId);
				ps.setString(i++, o.resourceName);
				ps.setString(i++, o.allResourceNames);
				ps.setString(i++, o.tooltip);
				ps.setInt(i++, o.segX);
				ps.setInt(i++, o.segY);
				setIntOrNull(ps, i++, o.islandId);
				setIntOrNull(ps, i++, o.islandX);
				setIntOrNull(ps, i++, o.islandY);
				setIntOrNull(ps, i++, o.ferineX);
				setIntOrNull(ps, i++, o.ferineY);
				setIntOrNull(ps, i++, o.negBcX);
				setIntOrNull(ps, i++, o.negBcY);
				setIntOrNull(ps, i++, o.negBsX);
				setIntOrNull(ps, i++, o.negBsY);
				ps.setLong(i++, t);
				ps.setDouble(i++, o.confidence);
				ps.setString(i++, o.source);
				ps.executeUpdate();
			}
			applyAutoPoiDefaults(poiId, o.resourceName, o.allResourceNames);
			return poiId;
		} catch (SQLException e) {
			throw new RuntimeException("recordAutoPoi failed", e);
		}
	}

	/**
	 * Assign an Auto-POI its catalog default group + tags (handoff §10), preserving user edits:
	 * only {@code catalog_group_id} is set (never {@code user_group_id}) and tag rows are inserted
	 * with {@code source='catalog'} via INSERT OR IGNORE, so user-applied tags and a user group
	 * override are never touched. Best-effort — failures never break core POI recording.
	 */
	private void applyAutoPoiDefaults(long poiId, String resname, String allResnames) {
		try {
			AutoPoiCatalog.Defaults d = AutoPoiCatalog.defaultsFor(resname, splitResNames(allResnames));
			if (d == null)
				return;
			if (d.groupSlug != null) {
				Long gid = groupIdBySlug(d.groupSlug);
				if (gid != null) {
					try (PreparedStatement ps = conn.prepareStatement("UPDATE pois SET catalog_group_id=? WHERE id=?")) {
						ps.setLong(1, gid);
						ps.setLong(2, poiId);
						ps.executeUpdate();
					}
				}
			}
			if (d.tagSlugs != null) {
				for (String slug : d.tagSlugs) {
					long tid = ensureTag(slug);
					if (tid < 0)
						continue;
					try (PreparedStatement ps = conn.prepareStatement(
							"INSERT OR IGNORE INTO poi_tags(poi_id, tag_id, source) VALUES(?,?, 'catalog')")) {
						ps.setLong(1, poiId);
						ps.setLong(2, tid);
						ps.executeUpdate();
					}
				}
			}
		} catch (SQLException ignore) {
			// best-effort: a defaults failure must never break core Auto-POI recording
		}
	}

	private Long groupIdBySlug(String slug) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM map_groups WHERE slug=?")) {
			ps.setString(1, slug);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? Long.valueOf(rs.getLong(1)) : null;
			}
		}
	}

	/** Upsert a tag by slug (new tags are non-system; seeded system tags keep system_tag=1). */
	private long ensureTag(String slug) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO map_tags(name, slug, system_tag) VALUES(?,?,0)")) {
			ps.setString(1, slug);
			ps.setString(2, slug);
			ps.executeUpdate();
		}
		try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM map_tags WHERE slug=?")) {
			ps.setString(1, slug);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? rs.getLong(1) : -1;
			}
		}
	}

	private static String[] splitResNames(String all) {
		if (all == null || all.isEmpty())
			return null;
		return all.split("[,\\s]+");
	}

	private static void setIntOrNull(PreparedStatement ps, int idx, Integer v) throws SQLException {
		if (v == null) ps.setNull(idx, java.sql.Types.INTEGER); else ps.setInt(idx, v.intValue());
	}

	@Override
	public synchronized String getMetadata(String key) {
		try (PreparedStatement ps = conn.prepareStatement("SELECT value FROM metadata WHERE key=?")) {
			ps.setString(1, key);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? rs.getString(1) : null;
			}
		} catch (SQLException e) {
			throw new RuntimeException("getMetadata failed", e);
		}
	}

	@Override
	public synchronized void close() {
		try {
			conn.close();
		} catch (SQLException e) {
			// best effort
		}
	}

	private static long now() {
		return System.currentTimeMillis();
	}

	private static byte[] pngBytes(BufferedImage img) throws IOException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "png", baos);
		return baos.toByteArray();
	}

	public static String sha256Hex(byte[] data) {
		try {
			byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
			StringBuilder sb = new StringBuilder(d.length * 2);
			for (byte b : d)
				sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
			return sb.toString();
		} catch (Exception e) {
			throw new RuntimeException("sha256 failed", e);
		}
	}
}
