package haven;

import haven.geoloc.AutoPoiCatalog;
import haven.geoloc.AutoPoiKeys;
import haven.geoloc.AutoPoiObservation;
import haven.geoloc.MapLayer;
import haven.geoloc.MasterMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static haven.MCache.cmaps;
import static haven.MCache.tilesz;

/**
 * Per-session Auto-POI scanner (master-map report §12). Triggered on a render/ticker cadence
 * but throttled to a scan every couple of seconds (never per frame, §12.3). A scan iterates the
 * live object cache under its lock, matches gobs against {@link AutoPoiCatalog}, and builds
 * lightweight {@link AutoPoiObservation}s; the actual DB writes are handed to the master-map
 * worker via {@link GeolocManager#recordAutoPois} (which also stamps the map session id and
 * ensures a session exists). Everything is exception-safe — Auto-POI must never disturb a frame.
 *
 * <p>Persistent identity is spatial + resource + catalog ({@link AutoPoiKeys}), never gob.id
 * (§0.8). A POI gets a global key only on a commit-allowed, anchored layer; otherwise it is keyed
 * provisionally to the current segment until the segment anchors (local-island keying: Phase 8).
 */
public final class AutoPoiObserver {
	private static final long SCAN_INTERVAL_MS = 2000; // report §12.3: every 1-3s, not per frame

	private final ClientSessionContext ctx;
	private volatile long lastScanAt = 0;

	AutoPoiObserver(ClientSessionContext ctx) {
		this.ctx = ctx;
	}

	/** Render/ticker-thread entry: throttled scan of live gobs into Auto-POI observations. */
	public void maybeScan(final Glob glob) {
		try {
			if (!Config.localMapping || glob == null || !MasterMap.instance().available())
				return;
			long now = System.currentTimeMillis();
			if (now - lastScanAt < SCAN_INTERVAL_MS)
				return;
			lastScanAt = now;

			GeolocManager geo = ctx.geoloc();
			long segmentId = geo.currentSegmentId();
			int layerId = geo.currentLayer();
			List<AutoPoiObservation> batch = new ArrayList<AutoPoiObservation>();
			synchronized (glob.oc) {
				for (Gob g : glob.oc) {
					AutoPoiObservation o = build(g, geo, segmentId, layerId, now);
					if (o != null)
						batch.add(o);
				}
			}
			geo.recordAutoPois(batch); // worker-thread persistence + session stamping
		} catch (Throwable t) {
			// never disturb rendering
		}
	}

	private AutoPoiObservation build(Gob g, GeolocManager geo, long segmentId, int layerId, long now) {
		if (g == null)
			return null;
		Coord rc = g.getc();
		if (rc == null || rc.equals(Coord.z))
			return null; // skip transient (0,0)/z data (report §1.6/§12.4)
		String resname = g.resname();
		if (resname == null || resname.isEmpty())
			return null;
		String[] resnames = g.resnames();
		AutoPoiCatalog.Entry e = AutoPoiCatalog.matchAutoDetect(resname, resnames);
		if (e == null)
			return null;

		Coord poiTile = rc.div(tilesz);     // absolute game-tile coord
		Coord poiGrid = poiTile.div(cmaps); // absolute grid coord (floor-division)

		AutoPoiObservation o = new AutoPoiObservation();
		o.catalogId = e.catalogId;
		o.displayName = e.displayName;
		o.resourceName = e.resourceName;    // canonical catalog resource for stable identity
		o.subsystem = e.subsystem;
		o.privacyClass = e.privacyClass;
		o.exportable = e.exportableDefault;
		o.layerId = layerId;
		o.segmentId = segmentId;
		o.segX = poiTile.x;
		o.segY = poiTile.y;
		o.observedAt = now;
		o.confidence = geo.isAnchored() ? 0.7 : 0.4;
		o.source = "auto";
		o.allResourceNames = join(resnames);

		try {
			Resource.Neg neg = g.getneg();
			if (neg != null && neg.bc != null && neg.bs != null) {
				o.negBcX = neg.bc.x;
				o.negBcY = neg.bc.y;
				o.negBsX = neg.bs.x;
				o.negBsY = neg.bs.y;
			}
		} catch (Throwable ignore) {
		}

		// Global (Ferine) coord only on a commit-allowed, anchored layer (report §8.4/§0.5).
		if (MapLayer.isGloballyCommitAllowed(layerId)) {
			Optional<Coord> fg = geo.trySessionTileToFerine(poiGrid); // session grid -> Ferine grid
			if (fg.isPresent()) {
				Coord within = poiTile.sub(poiGrid.mul(cmaps)); // 0..cmaps-1 within the grid
				Coord ft = fg.get().mul(cmaps).add(within);     // Ferine game-tile coord
				o.ferineX = ft.x;
				o.ferineY = ft.y;
			}
		}
		o.stableKey = (o.ferineX != null)
			? AutoPoiKeys.global(layerId, o.ferineX, o.ferineY, e.resourceName, e.catalogId)
			: AutoPoiKeys.segment(segmentId, layerId, poiTile.x, poiTile.y, e.resourceName, e.catalogId);
		return o;
	}

	private static String join(String[] a) {
		if (a == null || a.length == 0)
			return null;
		StringBuilder sb = new StringBuilder();
		for (String s : a) {
			if (s == null)
				continue;
			if (sb.length() > 0)
				sb.append(',');
			sb.append(s);
		}
		return (sb.length() == 0) ? null : sb.toString();
	}
}
