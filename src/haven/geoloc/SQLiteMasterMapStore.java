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
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

/**
 * SQLite-backed {@link MasterMapStore} (revised plan, Phase A).
 *
 * <p>The database lives outside any volatile build/release directory — by default at
 * {@code ~/.lionclient/maps/master_map.sqlite} (override with the system property
 * {@code lionclient.mapdb}). A single JDBC connection is used and every method is
 * synchronized, so the observation worker thread and UI thread can share one store
 * safely. SQLite is reached purely through {@code java.sql}; the xerial driver is
 * discovered from the runtime classpath.
 */
public final class SQLiteMasterMapStore implements MasterMapStore {
	public static final int SCHEMA_VERSION = 1;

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

	private void migrate() throws SQLException {
		String[] ddl = {
			"CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
			"CREATE TABLE IF NOT EXISTS map_sessions (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, session_uuid TEXT NOT NULL UNIQUE, " +
				"account_label TEXT, character_name TEXT, world_id TEXT NOT NULL DEFAULT 'legacy', " +
				"started_at INTEGER NOT NULL, ended_at INTEGER)",
			"CREATE TABLE IF NOT EXISTS tile_images (" +
				"sha256 TEXT PRIMARY KEY, png BLOB NOT NULL, width INTEGER NOT NULL, " +
				"height INTEGER NOT NULL, first_seen_at INTEGER NOT NULL)",
			"CREATE TABLE IF NOT EXISTS observed_tiles (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, session_id INTEGER NOT NULL, grid_name TEXT, " +
				"session_x INTEGER NOT NULL, session_y INTEGER NOT NULL, ferine_x INTEGER, ferine_y INTEGER, " +
				"confidence REAL NOT NULL DEFAULT 0.0, algorithm_version INTEGER, blue_weight INTEGER, " +
				"phash INTEGER, image_sha256 TEXT NOT NULL, first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL)",
			"CREATE TABLE IF NOT EXISTS global_tiles (" +
				"ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, best_image_sha256 TEXT NOT NULL, " +
				"best_confidence REAL NOT NULL, first_seen_at INTEGER NOT NULL, last_seen_at INTEGER NOT NULL, " +
				"source_session_id INTEGER, PRIMARY KEY(ferine_x, ferine_y))",
			"CREATE TABLE IF NOT EXISTS geoloc_index_tiles (" +
				"map_id TEXT NOT NULL, ferine_x INTEGER NOT NULL, ferine_y INTEGER NOT NULL, " +
				"algorithm_version INTEGER NOT NULL, blue_weight INTEGER NOT NULL, phash INTEGER NOT NULL, " +
				"source_url TEXT, image_sha256 TEXT, updated_at INTEGER, " +
				"PRIMARY KEY(map_id, ferine_x, ferine_y, algorithm_version))",
			"CREATE INDEX IF NOT EXISTS idx_geoloc_index_weight ON geoloc_index_tiles(map_id, algorithm_version, blue_weight)",
			"CREATE INDEX IF NOT EXISTS idx_observed_session_coord ON observed_tiles(session_id, session_x, session_y)",
			"CREATE INDEX IF NOT EXISTS idx_observed_ferine_coord ON observed_tiles(ferine_x, ferine_y)",
		};
		synchronized (this) {
			try (Statement st = conn.createStatement()) {
				for (String sql : ddl)
					st.execute(sql);
			}
			// Seed metadata without overwriting an existing database.
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT OR IGNORE INTO metadata(key, value) VALUES(?, ?)")) {
				seed(ps, "schema_version", String.valueOf(SCHEMA_VERSION));
				seed(ps, "canonical_coordinate_system", "ferine-legacy-tile-v1");
				seed(ps, "legacy_hash_algorithm_version", String.valueOf(TileFingerprint.ALGO_LEGACY));
				seed(ps, "canonical_hash_algorithm_version", String.valueOf(TileFingerprint.ALGO_PHASH64));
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
	public synchronized SavedTile saveObservedTile(long sessionId, String gridName, int sessionX, int sessionY,
	                                               BufferedImage image, TileFingerprint fp) {
		try {
			byte[] png = pngBytes(image);
			String sha = sha256Hex(png);
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT OR IGNORE INTO tile_images(sha256, png, width, height, first_seen_at) VALUES(?,?,?,?,?)")) {
				ps.setString(1, sha);
				ps.setBytes(2, png);
				ps.setInt(3, image.getWidth());
				ps.setInt(4, image.getHeight());
				ps.setLong(5, now());
				ps.executeUpdate();
			}
			try (PreparedStatement ps = conn.prepareStatement(
					"INSERT INTO observed_tiles(session_id, grid_name, session_x, session_y, " +
					"confidence, algorithm_version, blue_weight, phash, image_sha256, first_seen_at, last_seen_at) " +
					"VALUES(?,?,?,?,0.0,?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
				long t = now();
				ps.setLong(1, sessionId);
				ps.setString(2, gridName);
				ps.setInt(3, sessionX);
				ps.setInt(4, sessionY);
				if (fp == null) {
					ps.setNull(5, Types.INTEGER);
					ps.setNull(6, Types.INTEGER);
					ps.setNull(7, Types.INTEGER);
				} else {
					ps.setInt(5, fp.algorithmVersion);
					ps.setInt(6, fp.blueWeight);
					ps.setLong(7, fp.hash);
				}
				ps.setString(8, sha);
				ps.setLong(9, t);
				ps.setLong(10, t);
				ps.executeUpdate();
				try (ResultSet keys = ps.getGeneratedKeys()) {
					long id = keys.next() ? keys.getLong(1) : -1;
					return new SavedTile(id, sha);
				}
			}
		} catch (SQLException | IOException e) {
			throw new RuntimeException("saveObservedTile failed", e);
		}
	}

	@Override
	public synchronized void anchorObservedTile(long observedTileId, int ferineX, int ferineY, double confidence) {
		try (PreparedStatement ps = conn.prepareStatement(
				"UPDATE observed_tiles SET ferine_x=?, ferine_y=?, confidence=?, last_seen_at=? WHERE id=?")) {
			ps.setInt(1, ferineX);
			ps.setInt(2, ferineY);
			ps.setDouble(3, confidence);
			ps.setLong(4, now());
			ps.setLong(5, observedTileId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("anchorObservedTile failed", e);
		}
	}

	@Override
	public synchronized void upsertGlobalTile(int ferineX, int ferineY, String imageSha256, double confidence, long sessionId) {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO global_tiles(ferine_x, ferine_y, best_image_sha256, best_confidence, " +
				"first_seen_at, last_seen_at, source_session_id) VALUES(?,?,?,?,?,?,?) " +
				"ON CONFLICT(ferine_x, ferine_y) DO UPDATE SET " +
				"last_seen_at=excluded.last_seen_at, " +
				"best_image_sha256=CASE WHEN excluded.best_confidence>=global_tiles.best_confidence " +
				"THEN excluded.best_image_sha256 ELSE global_tiles.best_image_sha256 END, " +
				"best_confidence=MAX(global_tiles.best_confidence, excluded.best_confidence), " +
				"source_session_id=CASE WHEN excluded.best_confidence>=global_tiles.best_confidence " +
				"THEN excluded.source_session_id ELSE global_tiles.source_session_id END")) {
			long t = now();
			ps.setInt(1, ferineX);
			ps.setInt(2, ferineY);
			ps.setString(3, imageSha256);
			ps.setDouble(4, confidence);
			ps.setLong(5, t);
			ps.setLong(6, t);
			ps.setLong(7, sessionId);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("upsertGlobalTile failed", e);
		}
	}

	@Override
	public synchronized List<MapTileImage> loadGlobalTilesInRange(int minX, int minY, int maxX, int maxY) {
		List<MapTileImage> out = new ArrayList<MapTileImage>();
		try (PreparedStatement ps = conn.prepareStatement(
				"SELECT g.ferine_x, g.ferine_y, t.png, g.best_confidence FROM global_tiles g " +
				"JOIN tile_images t ON t.sha256=g.best_image_sha256 " +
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
	public synchronized void putIndexTile(String mapId, int ferineX, int ferineY, int algorithmVersion,
	                                      int blueWeight, long phash, String sourceUrl, String imageSha256) {
		try (PreparedStatement ps = conn.prepareStatement(
				"INSERT INTO geoloc_index_tiles(map_id, ferine_x, ferine_y, algorithm_version, blue_weight, " +
				"phash, source_url, image_sha256, updated_at) VALUES(?,?,?,?,?,?,?,?,?) " +
				"ON CONFLICT(map_id, ferine_x, ferine_y, algorithm_version) DO UPDATE SET " +
				"blue_weight=excluded.blue_weight, phash=excluded.phash, source_url=excluded.source_url, " +
				"image_sha256=excluded.image_sha256, updated_at=excluded.updated_at")) {
			ps.setString(1, mapId);
			ps.setInt(2, ferineX);
			ps.setInt(3, ferineY);
			ps.setInt(4, algorithmVersion);
			ps.setInt(5, blueWeight);
			ps.setLong(6, phash);
			ps.setString(7, sourceUrl);
			ps.setString(8, imageSha256);
			ps.setLong(9, now());
			ps.executeUpdate();
		} catch (SQLException e) {
			throw new RuntimeException("putIndexTile failed", e);
		}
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
