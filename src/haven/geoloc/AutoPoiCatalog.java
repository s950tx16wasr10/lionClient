package haven.geoloc;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Catalog of world objects the Auto-POI system recognises (master-map report §12–13). Maps a
 * Seatribe resource name to its display name, owning subsystem, and privacy/export/auto-detect
 * defaults. Detection is resource-driven (never wiki-driven, report §12.5).
 *
 * <p>Notes from the recon/handoff: Charter Stone ({@code gfx/terobjs/cstone}) is DEPRECATED and
 * deliberately absent. "Milestone" is a real gameplay concept but its client resource is
 * unresolved, so it is NOT hardcoded here (report §0.11/§13.2); {@code gfx/terobjs/items/roadsign}
 * is the known road/travel-node resource and is included but auto-detect-off pending the B6 probe.
 */
public final class AutoPoiCatalog {
	// Subsystem owners (report §13.1).
	public static final String AUTO_POI = "auto_poi";
	public static final String TRAVEL_NODE = "travel_node";
	public static final String CLAIM_OBJECT = "claim_object";

	public static final String PUBLIC = "public";
	public static final String PRIVATE = "private";

	/** One catalog entry. Immutable. */
	public static final class Entry {
		public final String catalogId;
		public final String displayName;
		public final String resourceName;
		public final String subsystem;
		public final String privacyClass;
		public final boolean exportableDefault;
		public final boolean autoDetectDefault;

		Entry(String catalogId, String displayName, String resourceName, String subsystem,
		      String privacyClass, boolean exportableDefault, boolean autoDetectDefault) {
			this.catalogId = catalogId;
			this.displayName = displayName;
			this.resourceName = resourceName;
			this.subsystem = subsystem;
			this.privacyClass = privacyClass;
			this.exportableDefault = exportableDefault;
			this.autoDetectDefault = autoDetectDefault;
		}

		public boolean isPrivate() {
			return PRIVATE.equals(privacyClass);
		}
	}

	/** Default group slug + tag slugs an Auto-POI receives from the catalog (groups-tags handoff §10). */
	public static final class Defaults {
		public final String groupSlug;
		public final String[] tagSlugs;

		Defaults(String groupSlug, String... tagSlugs) {
			this.groupSlug = groupSlug;
			this.tagSlugs = tagSlugs;
		}
	}

	private static final Map<String, Entry> BY_RESOURCE;
	private static final Map<String, Defaults> DEFAULTS_BY_RESOURCE;

	static {
		Map<String, Entry> m = new LinkedHashMap<String, Entry>();
		// --- Public, auto-detected by default, exportable (report §12.8 first-enabled set). ---
		put(m, "minehole", "Mine Hole", "gfx/terobjs/mining/minehole", AUTO_POI, PUBLIC, true, true);
		put(m, "ladder", "Ladder", "gfx/terobjs/mining/ladder", AUTO_POI, PUBLIC, true, true);
		put(m, "cavein_n", "Cave Entrance (N)", "gfx/terobjs/ridges/cavein-n", AUTO_POI, PUBLIC, true, true);
		put(m, "cavein_w", "Cave Entrance (W)", "gfx/terobjs/ridges/cavein-w", AUTO_POI, PUBLIC, true, true);
		put(m, "caveout_n", "Cave Exit (N)", "gfx/terobjs/ridges/caveout-n", AUTO_POI, PUBLIC, true, true);
		put(m, "caveout_w", "Cave Exit (W)", "gfx/terobjs/ridges/caveout-w", AUTO_POI, PUBLIC, true, true);
		// Runestone: not auto-detected by default (corrected handoff §8.1) — manual-pin only.
		put(m, "runestone", "Runestone", "gfx/terobjs/runestone", AUTO_POI, PUBLIC, true, false);
		put(m, "well", "Well", "gfx/terobjs/well", AUTO_POI, PUBLIC, true, true);
		// Crossroads: travel node + POI; public but village-sensitive — export cautiously (kept on).
		put(m, "crossroads", "Crossroads", "gfx/terobjs/crossroads", TRAVEL_NODE, PUBLIC, true, true);

		// --- Public but off by default (utility / probe-gated). ---
		put(m, "minesupport", "Mine Support", "gfx/terobjs/mining/minesupport", AUTO_POI, PUBLIC, false, false);
		put(m, "roadsign", "Roadsign", "gfx/terobjs/items/roadsign", TRAVEL_NODE, PUBLIC, true, false); // B6 probe
		put(m, "sign", "Sign", "gfx/arch/sign", AUTO_POI, PUBLIC, false, false);

		// --- Private home objects: NOT auto-detected by default (corrected handoff §8.2) — private
		//     travel/home concept only, never exported, never shown as a public POI. Manual-pin only. ---
		put(m, "hearth", "Hearth", "gfx/terobjs/hearth", AUTO_POI, PRIVATE, false, false);
		put(m, "hearth_play", "Hearth (active)", "gfx/terobjs/hearth-play", AUTO_POI, PRIVATE, false, false);
		// --- Claim objects: detect on, export OFF by default (report §12.9). ---
		put(m, "claim", "Personal Claim", "gfx/terobjs/claim", CLAIM_OBJECT, PRIVATE, false, true);
		put(m, "vclaim", "Village Idol", "gfx/terobjs/vclaim", CLAIM_OBJECT, PRIVATE, false, true);
		put(m, "cstatue", "City Statue", "gfx/terobjs/cstatue", CLAIM_OBJECT, PRIVATE, false, true);
		put(m, "vstand", "Village Banner", "gfx/terobjs/vstand", CLAIM_OBJECT, PRIVATE, false, true);

		BY_RESOURCE = Collections.unmodifiableMap(m);

		// Default group + tags per resource (groups-tags handoff §10). User edits override these
		// (catalog_group_id vs user_group_id; poi_tags rows carry source='catalog').
		Map<String, Defaults> d = new LinkedHashMap<String, Defaults>();
		d.put("gfx/terobjs/mining/minehole", new Defaults("mines", "mine", "cave", "entrance", "auto-detected"));
		d.put("gfx/terobjs/mining/ladder", new Defaults("mines", "ladder", "cave-level-link", "auto-detected"));
		d.put("gfx/terobjs/mining/minesupport", new Defaults("mines", "mine-support", "auto-detected"));
		d.put("gfx/terobjs/ridges/cavein-n", new Defaults("caves", "cave", "entrance", "auto-detected"));
		d.put("gfx/terobjs/ridges/cavein-w", new Defaults("caves", "cave", "entrance", "auto-detected"));
		d.put("gfx/terobjs/ridges/caveout-n", new Defaults("caves", "cave", "exit", "auto-detected"));
		d.put("gfx/terobjs/ridges/caveout-w", new Defaults("caves", "cave", "exit", "auto-detected"));
		d.put("gfx/terobjs/crossroads", new Defaults("travel", "crossroads", "travel-node", "auto-detected"));
		d.put("gfx/terobjs/items/roadsign", new Defaults("travel", "roadsign", "travel-node", "unresolved", "auto-detected"));
		d.put("gfx/terobjs/vclaim", new Defaults("claims", "village", "claim-object", "private", "export-off", "auto-detected"));
		d.put("gfx/terobjs/vstand", new Defaults("claims", "village", "claim-object", "private", "export-off", "auto-detected"));
		d.put("gfx/terobjs/cstatue", new Defaults("claims", "village", "claim-object", "private", "export-off", "auto-detected"));
		d.put("gfx/terobjs/claim", new Defaults("claims", "own", "claim-object", "private", "export-off", "auto-detected"));
		d.put("gfx/terobjs/hearth", new Defaults("private", "hearth", "private", "export-off", "auto-detected"));
		d.put("gfx/terobjs/hearth-play", new Defaults("private", "hearth", "private", "export-off", "auto-detected"));
		d.put("gfx/terobjs/well", new Defaults("resources", "well", "auto-detected"));
		d.put("gfx/terobjs/runestone", new Defaults("resources", "runestone", "auto-detected"));
		DEFAULTS_BY_RESOURCE = Collections.unmodifiableMap(d);
	}

	private AutoPoiCatalog() {
	}

	private static void put(Map<String, Entry> m, String id, String name, String res, String subsystem,
	                        String privacy, boolean exportable, boolean autoDetect) {
		m.put(res, new Entry(id, name, res, subsystem, privacy, exportable, autoDetect));
	}

	/** Exact catalog entry for a resource name, or null. */
	public static Entry byResource(String resourceName) {
		return (resourceName == null) ? null : BY_RESOURCE.get(resourceName);
	}

	/**
	 * Match a gob by its primary resource name first, then any layered resource name (report
	 * §1.5/§12.5 — unlike the highlight render path, Auto-POI may match layered resources).
	 * Returns the catalog entry or null. Does not consider the auto-detect default; use
	 * {@link #matchAutoDetect} for the default-on scan.
	 */
	public static Entry match(String resname, String[] resnames) {
		Entry e = byResource(resname);
		if (e != null)
			return e;
		if (resnames != null) {
			for (String r : resnames) {
				e = byResource(r);
				if (e != null)
					return e;
			}
		}
		return null;
	}

	/** As {@link #match}, but only returns entries that are auto-detected by default. */
	public static Entry matchAutoDetect(String resname, String[] resnames) {
		Entry e = match(resname, resnames);
		return (e != null && e.autoDetectDefault) ? e : null;
	}

	/**
	 * Default group + tags for an Auto-POI (handoff §10). Matches the explicit per-resource table
	 * first (primary then layered resource names), else derives a sensible default from the entry's
	 * subsystem. Null only when the resource is not catalogued at all.
	 */
	public static Defaults defaultsFor(String resname, String[] resnames) {
		if (resname != null) {
			Defaults d = DEFAULTS_BY_RESOURCE.get(resname);
			if (d != null)
				return d;
		}
		if (resnames != null) {
			for (String r : resnames) {
				Defaults d = DEFAULTS_BY_RESOURCE.get(r);
				if (d != null)
					return d;
			}
		}
		Entry e = match(resname, resnames);
		if (e == null)
			return null;
		if (TRAVEL_NODE.equals(e.subsystem))
			return new Defaults("travel", "travel-node", "auto-detected");
		if (CLAIM_OBJECT.equals(e.subsystem))
			return new Defaults("claims", "claim-object", "auto-detected");
		return new Defaults("resources", "auto-detected");
	}

	/** Number of catalogued resources (for tests). */
	public static int size() {
		return BY_RESOURCE.size();
	}
}
