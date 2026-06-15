package haven.geoloc;

import java.util.ArrayList;
import java.util.List;

/**
 * Accumulated visible evidence about the current non-surface segment (live-probe handoff §4.4/§5).
 * The runtime collector folds in the tile type under the player and nearby gob resource names; the
 * pure {@link EnvironmentClassifier} reads the resulting flags. Each fold also records a raw
 * evidence row (type/value/resource) for {@code segment_environment_observations}.
 *
 * <p>Resource identities were resolved by scanning haven-res.jar (handoff §8.2): wood/stone/mine
 * floor tiles, cellar/inn stairs, and minehole/ladder cave transitions.
 */
public final class EnvironmentEvidence {
	// Resolved resources (haven-res.jar scan).
	public static final String TILE_FLOOR_WOOD = "gfx/tiles/floor-wood";
	public static final String TILE_FLOOR_STONE = "gfx/tiles/floor-stone";
	public static final String TILE_FLOOR_MINE = "gfx/tiles/floor-mine";
	public static final String GOB_STAIRS_CELLAR = "gfx/arch/stairs-cellar";
	public static final String GOB_DOOR_CELLAR = "gfx/arch/door-cellar";
	public static final String GOB_STAIRS_INN = "gfx/arch/stairs-inn";
	public static final String GOB_STAIRS_INN_DOWN = "gfx/arch/stairs-inn-d";
	public static final String GOB_MINEHOLE = "gfx/terobjs/mining/minehole";
	public static final String GOB_LADDER = "gfx/terobjs/mining/ladder";

	/** A recorded evidence item, persisted to segment_environment_observations. */
	public static final class Rec {
		public final String type;       // §4.5 evidence type
		public final String value;      // free text
		public final String resource;   // resource name, if any
		public final double confidence;

		Rec(String type, String value, String resource, double confidence) {
			this.type = type;
			this.value = value;
			this.resource = resource;
			this.confidence = confidence;
		}
	}

	public boolean mnmPresent;
	public boolean woodFloor;
	public boolean stoneFloor;
	public boolean mineFloor;
	public boolean stairUp;
	public boolean stairDown;
	public boolean cellarStructure;
	public boolean innStructure;
	public boolean caveTransition;
	public boolean enteredFromSurface;
	public boolean enteredFromInterior;

	private final List<Rec> records = new ArrayList<Rec>();

	public List<Rec> records() {
		return records;
	}

	/** Record the surface/non-surface signal from grid.mnm. */
	public void markMnm(boolean present) {
		mnmPresent = present;
		add(present ? "mnm_present" : "mnm_null", null, null, present ? 1.0 : 0.5);
	}

	/** How the segment was entered (used to disambiguate cellar vs cave; handoff §5.3). */
	public void markEntry(boolean fromSurface, boolean fromInterior) {
		enteredFromSurface = fromSurface;
		enteredFromInterior = fromInterior;
		if (fromSurface)
			add("entered_from_surface", null, null, 0.6);
		if (fromInterior)
			add("entered_from_interior", null, null, 0.6);
	}

	/** Fold the floor-tile resource name under the player into evidence. */
	public void addTile(String tileResource) {
		if (tileResource == null)
			return;
		if (tileResource.startsWith(TILE_FLOOR_WOOD)) {
			woodFloor = true;
			add("tile_visual_floor_wood", null, tileResource, 0.8);
		} else if (tileResource.startsWith(TILE_FLOOR_MINE)) {
			mineFloor = true;
			add("tile_visual_floor_mine", null, tileResource, 0.85);
		} else if (tileResource.startsWith(TILE_FLOOR_STONE)) {
			stoneFloor = true;
			add("tile_visual_floor_stone", null, tileResource, 0.6);
		}
	}

	/** Fold a nearby gob resource name into evidence. */
	public void addGob(String gobResource) {
		if (gobResource == null)
			return;
		if (gobResource.startsWith(GOB_STAIRS_CELLAR)) {
			cellarStructure = true;
			stairUp = true;
			add("contained_stair_up", "stairs-cellar", gobResource, 0.85);
		} else if (gobResource.startsWith(GOB_DOOR_CELLAR)) {
			// A cellar DOOR sits on the ground floor (the entrance to a cellar), not inside the
			// cellar — so it must NOT classify the current floor as a cellar. Record only.
			add("known_cellar_door", "door-cellar", gobResource, 0.4);
		} else if (gobResource.startsWith(GOB_STAIRS_INN_DOWN)) {
			innStructure = true;
			stairDown = true;
			add("contained_stair_down", "stairs-inn-d", gobResource, 0.8);
		} else if (gobResource.startsWith(GOB_STAIRS_INN)) {
			innStructure = true;
			stairUp = true;
			add("contained_stair_up", "stairs-inn", gobResource, 0.7);
		} else if (gobResource.startsWith(GOB_MINEHOLE) || gobResource.startsWith(GOB_LADDER)) {
			caveTransition = true;
			add("contained_minehole", gobResource.startsWith(GOB_LADDER) ? "ladder" : "minehole", gobResource, 0.85);
		}
	}

	private void add(String type, String value, String resource, double confidence) {
		records.add(new Rec(type, value, resource, confidence));
	}
}
