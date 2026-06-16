package haven.geoloc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tests for the Auto-POI catalog and key builders (report §12–13). */
public class AutoPoiCatalogTest {
	@Test
	public void matchesPrimaryResource() {
		AutoPoiCatalog.Entry e = AutoPoiCatalog.match("gfx/terobjs/mining/minehole", null);
		assertNotNull(e);
		assertEquals("minehole", e.catalogId);
		assertEquals(AutoPoiCatalog.AUTO_POI, e.subsystem);
		assertEquals(AutoPoiCatalog.PUBLIC, e.privacyClass);
		assertTrue(e.autoDetectDefault);
		assertTrue(e.exportableDefault);
	}

	@Test
	public void matchesLayeredResourceName() {
		AutoPoiCatalog.Entry e = AutoPoiCatalog.match("gfx/borka/body", new String[] {"gfx/terobjs/well"});
		assertNotNull(e);
		assertEquals("well", e.catalogId);
	}

	@Test
	public void privateClaimObjectsDetectedButNotExportable() {
		String[] priv = {"gfx/terobjs/claim", "gfx/terobjs/vclaim", "gfx/terobjs/cstatue", "gfx/terobjs/vstand"};
		for (String res : priv) {
			AutoPoiCatalog.Entry e = AutoPoiCatalog.byResource(res);
			assertNotNull(res, e);
			assertTrue(res + " should be private", e.isPrivate());
			assertFalse(res + " should not export by default", e.exportableDefault);
			assertTrue(res + " should be detected by default", e.autoDetectDefault);
		}
	}

	@Test
	public void runestoneAndHearthNotAutoDetectedByDefault() {
		// Corrected handoff §8: runestone + hearth/hearth-play are manual-pin only, off by default.
		for (String res : new String[] {"gfx/terobjs/runestone", "gfx/terobjs/hearth", "gfx/terobjs/hearth-play"}) {
			AutoPoiCatalog.Entry e = AutoPoiCatalog.byResource(res);
			assertNotNull(res, e);
			assertFalse(res + " must NOT be auto-detected by default", e.autoDetectDefault);
			assertNull(res + " must not match the default-on scan", AutoPoiCatalog.matchAutoDetect(res, null));
		}
		// hearth stays private + non-exportable even though it is no longer auto-detected.
		assertTrue(AutoPoiCatalog.byResource("gfx/terobjs/hearth").isPrivate());
		assertFalse(AutoPoiCatalog.byResource("gfx/terobjs/hearth").exportableDefault);
	}

	@Test
	public void roadsignIsProbeGatedOff() {
		AutoPoiCatalog.Entry e = AutoPoiCatalog.byResource("gfx/terobjs/items/roadsign");
		assertNotNull(e);
		assertEquals(AutoPoiCatalog.TRAVEL_NODE, e.subsystem);
		assertFalse("roadsign auto-detect is B6-gated", e.autoDetectDefault);
		assertNull(AutoPoiCatalog.matchAutoDetect("gfx/terobjs/items/roadsign", null));
	}

	@Test
	public void deprecatedCharterStoneAbsent() {
		assertNull(AutoPoiCatalog.byResource("gfx/terobjs/cstone"));
	}

	@Test
	public void milestoneNotHardcoded() {
		assertNull(AutoPoiCatalog.byResource("gfx/terobjs/milestone"));
	}

	@Test
	public void noMatchReturnsNull() {
		assertNull(AutoPoiCatalog.match("gfx/borka/body", new String[] {"gfx/kritter/rabbit"}));
		assertNull(AutoPoiCatalog.match(null, null));
	}

	@Test
	public void autoPoiDefaultsMapResourceToGroupAndTags() {
		AutoPoiCatalog.Defaults mh = AutoPoiCatalog.defaultsFor("gfx/terobjs/mining/minehole", null);
		assertEquals("mines", mh.groupSlug);
		assertTrue(java.util.Arrays.asList(mh.tagSlugs).contains("cave"));
		assertTrue(java.util.Arrays.asList(mh.tagSlugs).contains("entrance"));
		assertTrue(java.util.Arrays.asList(mh.tagSlugs).contains("auto-detected"));

		assertEquals("claims", AutoPoiCatalog.defaultsFor("gfx/terobjs/vclaim", null).groupSlug);
		assertEquals("private", AutoPoiCatalog.defaultsFor("gfx/terobjs/hearth", null).groupSlug);
		assertEquals("travel", AutoPoiCatalog.defaultsFor("gfx/terobjs/crossroads", null).groupSlug);
		assertEquals("resources", AutoPoiCatalog.defaultsFor("gfx/terobjs/well", null).groupSlug);
		assertTrue(java.util.Arrays.asList(AutoPoiCatalog.defaultsFor("gfx/terobjs/hearth", null).tagSlugs).contains("export-off"));

		// layered-name match works; uncatalogued resources have no defaults.
		assertEquals("resources", AutoPoiCatalog.defaultsFor(null, new String[] {"gfx/terobjs/well"}).groupSlug);
		assertNull(AutoPoiCatalog.defaultsFor("gfx/kritter/rabbit", null));
	}

	@Test
	public void keysAreStableAndLayerAndSpaceDistinct() {
		String g = AutoPoiKeys.global(0, 500, 600, "gfx/terobjs/well", "well");
		assertEquals(g, AutoPoiKeys.global(0, 500, 600, "gfx/terobjs/well", "well"));
		assertNotEquals(g, AutoPoiKeys.global(1, 500, 600, "gfx/terobjs/well", "well")); // layer distinct
		assertNotEquals(g, AutoPoiKeys.global(0, 501, 600, "gfx/terobjs/well", "well")); // coord distinct
		assertNotEquals(AutoPoiKeys.island(3, 0, 1, 2, "r", "c"), AutoPoiKeys.segment(3, 0, 1, 2, "r", "c"));
	}
}
