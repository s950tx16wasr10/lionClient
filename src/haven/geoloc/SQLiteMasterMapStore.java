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
	public static final int SCHEMA_VERSION = 2;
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

	// NOTE: pre-release schema. Only CREATE-IF-NOT-EXISTS is done here; bumping
	// SCHEMA_VERSION on an existing DB needs ALTER migrations (added when there is real
	// user data). For now the test DB is disposable, so it is recreated on a version bump.
	private void migrate() throws SQLException {
		String[] ddl = {
			"CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
			"CREATE TABLE IF NOT EXISTS map_sessions (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, session_uuid TEXT NOT NULL UNIQUE, " +
				"account_label TEXT, character_name TEXT, world_id TEXT NOT NULL DEFAULT 'legacy', " +
				"started_at INTEGER NOT NULL, ended_at INTEGER, " +
				"anchor_status TEXT NOT NULL DEFAULT 'unanchored', anchor_confidence REAL NOT NULL DEFAULT 0.0, " +
				"anchor_offset_x INTEGER, anchor_offset_y INTEGER, anchor_source TEXT, " +
				"anchor_locked INTEGER NOT NULL DEFAULT 0)",
			"CREATE TABLE IF NOT EXISTS tile_images (" +
				"sha256 TEXT PRIMARY KEY, tile_data BLOB NOT NULL, format TEXT NOT NULL DEFAULT 'png', " +
				"width INTEGER NOT NULL, height INTEGER NOT NULL, created_at INTEGER NOT NULL)",
			"CREATE TABLE IF NOT EXISTS observed_tiles (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, " +
				"session_x INTEGER NOT NULL, session_y INTEGER NOT NULL, grid_name TEXT, image_sha256 TEXT NOT NULL, " +
				"water_weight INTEGER NOT NULL DEFAULT 0, water_hash INTEGER, " +
				"cliff_weight INTEGER NOT NULL DEFAULT 0, cliff_hash INTEGER, " +
				"feature_richness REAL NOT NULL DEFAULT 0.0, algorithm_version INTEGER NOT NULL DEFAULT 2, " +
				"ferine_x INTEGER, ferine_y INTEGER, anchor_confidence REAL NOT NULL DEFAULT 0.0, " +
				"committed INTEGER NOT NULL DEFAULT 0, first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL)",
			"CREATE TABLE IF NOT EXISTS global_tile_revisions (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
				"image_sha256 TEXT NOT NULL, confidence REAL NOT NULL, source_session_id INTEGER, " +
				"source_observed_tile_id INTEGER, water_hash INTEGER, water_weight INTEGER, " +
				"created_at INTEGER NOT NULL, selected INTEGER NOT NULL DEFAULT 0)",
			"CREATE TABLE IF NOT EXISTS global_tiles (" +
				"ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, selected_revision_id INTEGER NOT NULL, " +
				"first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL, PRIMARY KEY(ferine_x, ferine_y))",
			"CREATE TABLE IF NOT EXISTS session_anchor_candidates (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, offset_x INTEGER NOT NULL, " +
				"offset_y INTEGER NOT NULL, confidence REAL NOT NULL, supporting_tiles INTEGER NOT NULL, " +
				"conflicting_tiles INTEGER NOT NULL, score REAL NOT NULL, source TEXT NOT NULL, " +
				"status TEXT NOT NULL DEFAULT 'candidate', created_at INTEGER NOT NULL)",
			"CREATE TABLE IF NOT EXISTS tile_conflicts (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
				"existing_revision_id INTEGER, incoming_observed_tile_id INTEGER, existing_sha256 TEXT, " +
				"incoming_sha256 TEXT NOT NULL, existing_confidence REAL, incoming_confidence REAL NOT NULL, " +
				"source_session_id INTEGER, reason TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'unresolved', " +
				"created_at INTEGER NOT NULL)",
			"CREATE INDEX IF NOT EXISTS idx_observed_session_coord ON observed_tiles(session_id, session_x, session_y)",
			"CREATE INDEX IF NOT EXISTS idx_observed_ferine_coord ON observed_tiles(ferine_x, ferine_y)",
			"CREATE INDEX IF NOT EXISTS idx_revisions_coord ON global_tile_revisions(ferine_x, ferine_y)",
		};
		synchronized (this) {
			try (Statement st = conn.createStatement()) {
				for (String sql : ddl)
					st.execute(sql);
			}
			try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO metadata(key, value) VALUES(?, ?)")) {
				seed(ps, "schema_version", String.valueOf(SCHEMA_VERSION));
				seed(ps, "coordinate_system", "ferine-legacy-tile-v1");
				seed(ps, "basemap_required", "false");
				seed(ps, "basemap_mode", "none");
				seed(ps, "canonical_anchor_features", "water"); // becomes "water,cliff" with a basemap
				seed(ps, "legacy_hash_algorithm_version", String.valueOf(TileFingerprint.ALGO_LEGACY));
				seed(ps, "permanent_fingerprint_algorithm_version", String.valueOf(PermanentTerrainFingerprint.ALGORITHM_VERSION));
			}
		}
	}

	private static void seed(PreparedStatement ps, String k, String v) throws SQLException {
		ps.setString(1, k);
		ps.setString(2, v);
		ps.executeUpdate();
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
	public synchronized SavedTile saveObservedTile(long sessionId, String gridName, int sessionX, int sessionY,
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
					"INSERT INTO observed_tiles(session_id, grid_name, session_x, session_y, image_sha256, " +
					"water_weight, water_hash, cliff_weight, cliff_hash, feature_richness, algorithm_version, " +
					"first_seen_at, last_seen_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
				long t = now();
				ps.setLong(1, sessionId);
				ps.setString(2, gridName);
				ps.setInt(3, sessionX);
				ps.setInt(4, sessionY);
				ps.setString(5, sha);
				ps.setInt(6, fp == null ? 0 : fp.waterWeight);
				if (fp == null) ps.setNull(7, java.sql.Types.INTEGER); else ps.setLong(7, fp.waterHash);
				ps.setInt(8, fp == null ? 0 : fp.cliffWeight);
				if (fp == null || fp.cliffWeight == 0) ps.setNull(9, java.sql.Types.INTEGER); else ps.setLong(9, fp.cliffHash);
				ps.setDouble(10, fp == null ? 0.0 : fp.featureRichness);
				ps.setInt(11, PermanentTerrainFingerprint.ALGORITHM_VERSION);
				ps.setLong(12, t);
				ps.setLong(13, t);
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
	public synchronized void commitObservedTile(long observedId, int ferineX, int ferineY, double confidence,
	                                            long waterHash, int waterWeight, String imageSha256, long sessionId) {
		try {
			// Mark the observation anchored + committed.
			try (PreparedStatement ps = conn.prepareStatement(
					"UPDATE observed_tiles SET ferine_x=?, ferine_y=?, anchor_confidence=?, committed=1, last_seen_at=? WHERE id=?")) {
				ps.setInt(1, ferineX);
				ps.setInt(2, ferineY);
				ps.setDouble(3, confidence);
				ps.setLong(4, now());
				ps.setLong(5, observedId);
				ps.executeUpdate();
			}
			// Look up the currently-selected global revision at this coord.
			String existingSha = null;
			long existingWaterHash = 0;
			boolean existingWaterHashSet = false;
			double existingConf = 0;
			long existingRevId = -1;
			try (PreparedStatement ps = conn.prepareStatement(
					"SELECT g.selected_revision_id, r.image_sha256, r.water_hash, r.confidence " +
					"FROM global_tiles g JOIN global_tile_revisions r ON r.id=g.selected_revision_id " +
					"WHERE g.ferine_x=? AND g.ferine_y=?")) {
				ps.setInt(1, ferineX);
				ps.setInt(2, ferineY);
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
				long revId = insertRevision(ferineX, ferineY, imageSha256, confidence, sessionId, observedId, waterHash, waterWeight, true);
				try (PreparedStatement ps = conn.prepareStatement(
						"INSERT INTO global_tiles(ferine_x, ferine_y, selected_revision_id, first_seen_at, last_seen_at) VALUES(?,?,?,?,?)")) {
					long t = now();
					ps.setInt(1, ferineX);
					ps.setInt(2, ferineY);
					ps.setLong(3, revId);
					ps.setLong(4, t);
					ps.setLong(5, t);
					ps.executeUpdate();
				}
				return;
			}
			if (existingSha.equals(imageSha256)) {
				touchGlobal(ferineX, ferineY);
				return; // identical image, nothing to do but bump last_seen
			}
			// Different image at the same coord. Same permanent terrain -> revision; else conflict.
			boolean permanentMatch = existingWaterHashSet && (Long.bitCount(existingWaterHash ^ waterHash) <= WATER_MATCH_TOLERANCE);
			if (permanentMatch) {
				boolean select = confidence >= existingConf;
				long revId = insertRevision(ferineX, ferineY, imageSha256, confidence, sessionId, observedId, waterHash, waterWeight, select);
				if (select) {
					try (PreparedStatement ps = conn.prepareStatement(
							"UPDATE global_tiles SET selected_revision_id=?, last_seen_at=? WHERE ferine_x=? AND ferine_y=?")) {
						ps.setLong(1, revId);
						ps.setLong(2, now());
						ps.setInt(3, ferineX);
						ps.setInt(4, ferineY);
						ps.executeUpdate();
					}
				} else {
					touchGlobal(ferineX, ferineY);
				}
			} else {
				try (PreparedStatement ps = conn.prepareStatement(
						"INSERT INTO tile_conflicts(ferine_x, ferine_y, existing_revision_id, incoming_observed_tile_id, " +
						"existing_sha256, incoming_sha256, existing_confidence, incoming_confidence, source_session_id, " +
						"reason, status, created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")) {
					ps.setInt(1, ferineX);
					ps.setInt(2, ferineY);
					ps.setLong(3, existingRevId);
					ps.setLong(4, observedId);
					ps.setString(5, existingSha);
					ps.setString(6, imageSha256);
					ps.setDouble(7, existingConf);
					ps.setDouble(8, confidence);
					ps.setLong(9, sessionId);
					ps.setString(10, "permanent_feature_conflict");
					ps.setString(11, "unresolved");
					ps.setLong(12, now());
					ps.executeUpdate();
				}
			}
		} catch (SQLException e) {
			throw new RuntimeException("commitObservedTile failed", e);
		}
	}

	private long insertRevision(int fx, int fy, String sha, double conf, long sessionId, long observedId,
	                            long waterHash, int waterWeight, boolean selected) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO global_tile_revisions(ferine_x, ferine_y, image_sha256, confidence, source_session_id, " +
				"source_observed_tile_id, water_hash, water_weight, created_at, selected) VALUES(?,?,?,?,?,?,?,?,?,?)",
				Statement.RETURN_GENERATED_KEYS)) {
			ps.setInt(1, fx);
			ps.setInt(2, fy);
			ps.setString(3, sha);
			ps.setDouble(4, conf);
			ps.setLong(5, sessionId);
			ps.setLong(6, observedId);
			ps.setLong(7, waterHash);
			ps.setInt(8, waterWeight);
			ps.setLong(9, now());
			ps.setInt(10, selected ? 1 : 0);
			ps.executeUpdate();
			try (ResultSet keys = ps.getGeneratedKeys()) {
				return keys.next() ? keys.getLong(1) : -1;
			}
		}
	}

	private void touchGlobal(int fx, int fy) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE global_tiles SET last_seen_at=? WHERE ferine_x=? AND ferine_y=?")) {
			ps.setLong(1, now());
			ps.setInt(2, fx);
			ps.setInt(3, fy);
			ps.executeUpdate();
		}
	}

	@Override
	public synchronized List<MapTileImage> loadGlobalTilesInRange(int minX, int minY, int maxX, int maxY) {
		List<MapTileImage> out = new ArrayList<MapTileImage>();
		try (PreparedStatement ps = conn.prepareStatement(
				"SELECT g.ferine_x, g.ferine_y, t.tile_data, r.confidence FROM global_tiles g " +
				"JOIN global_tile_revisions r ON r.id=g.selected_revision_id " +
				"JOIN tile_images t ON t.sha256=r.image_sha256 " +
				"WHERE g.ferine_x BETWEEN ? AND ? AND g.ferine_y BETWEEN ? AND ?")) {
			ps.setInt(1, minX);
			ps.setInt(2, maxX);
			ps.setInt(3, minY);
			ps.setInt(4, maxY);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next())
					out.add(new MapTileImage(rs.getInt(1), rs.getInt(2), rs.getBytes(3), rs.getDouble(4)));
			}
		} catch (SQLException e) {
			throw new RuntimeException("loadGlobalTilesInRange failed", e);
		}
		return out;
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
