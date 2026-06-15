package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Tests for the layer model (report §8) and that the code constants match the seeded map_layers. */
public class MapLayerTest {
	private File dbFile;

	@Before
	public void setUp() throws Exception {
		dbFile = File.createTempFile("mastermap-layer-test", ".sqlite");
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
	public void gridNameClassifiesSurfaceVsNonSurface() {
		assertEquals(MapLayer.SURFACE, MapLayer.fromGridName("rolling-hills"));
		assertEquals(MapLayer.NON_SURFACE_UNKNOWN, MapLayer.fromGridName(null));
	}

	@Test
	public void onlySurfaceAndCavesAreGloballyCommittable() {
		assertTrue(MapLayer.isGloballyCommitAllowed(MapLayer.SURFACE));
		assertTrue(MapLayer.isGloballyCommitAllowed(MapLayer.CAVE_3));
		assertFalse(MapLayer.isGloballyCommitAllowed(MapLayer.NON_SURFACE_UNKNOWN));
		assertFalse(MapLayer.isGloballyCommitAllowed(MapLayer.INTERIOR_GROUND));
		assertFalse(MapLayer.isGloballyCommitAllowed(MapLayer.INTERIOR_UPPER));
		assertFalse(MapLayer.isGloballyCommitAllowed(MapLayer.CELLAR));
	}

	@Test
	public void layerClassification() {
		assertTrue(MapLayer.isSurface(MapLayer.SURFACE));
		assertFalse(MapLayer.isNonSurface(MapLayer.SURFACE));
		assertTrue(MapLayer.isNonSurface(MapLayer.NON_SURFACE_UNKNOWN));
		assertTrue(MapLayer.isNonSurface(MapLayer.CAVE_1));
		assertTrue(MapLayer.isNonSurface(MapLayer.INTERIOR_GROUND));
		assertTrue(MapLayer.isKnownCaveLevel(MapLayer.CAVE_5));
		assertFalse(MapLayer.isKnownCaveLevel(MapLayer.NON_SURFACE_UNKNOWN));
		assertTrue(MapLayer.isInterior(MapLayer.INTERIOR_UPPER));
		assertFalse(MapLayer.isInterior(MapLayer.CELLAR));
		assertTrue(MapLayer.isCellar(MapLayer.CELLAR));
	}

	/** The code model must stay in lock-step with the seeded map_layers rows (report §4.2). */
	@Test
	public void codeModelMatchesSeededRows() throws Exception {
		try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath())) {
			new SQLiteSchemaMigrator(c).migrate();
			int rows = 0;
			try (Statement st = c.createStatement();
			     ResultSet rs = st.executeQuery("SELECT id, name, kind, globally_commit_allowed FROM map_layers ORDER BY id")) {
				while (rs.next()) {
					rows++;
					int id = rs.getInt(1);
					assertEquals("name for layer " + id, MapLayer.name(id), rs.getString(2));
					assertEquals("kind for layer " + id, MapLayer.kind(id), rs.getString(3));
					assertEquals("commit-allowed for layer " + id, MapLayer.isGloballyCommitAllowed(id) ? 1 : 0, rs.getInt(4));
				}
			}
			assertEquals(11, rows); // surface + 5 caves + 3 interior + cellar + non-surface-unknown
		}
	}
}
