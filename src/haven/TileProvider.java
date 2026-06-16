package haven;

import haven.geoloc.MapTileImage;
import haven.geoloc.MasterMap;
import haven.geoloc.MasterMapStore;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.imageio.ImageIO;

/**
 * Resolves the texture for a stored map tile, with the detailed-first hierarchy:
 *
 * <ol>
 *   <li><b>live detailed</b> — {@link MiniMap#getViewerGridTex} (server-rendered terrain straight
 *       off the minimap's own cache; simple only while the detailed PNG streams in);</li>
 *   <li><b>cached detailed</b> — {@link MiniMap#detailedTexByMnm} keyed by the stored grid hash
 *       ({@code mnm}) of a DB tile;</li>
 *   <li><b>simplified DB fallback</b> — the flat fingerprint PNG stored in the geoloc DB.</li>
 * </ol>
 *
 * Owns the DB tile cache (images + textures + grid-hash map) and the worker-thread refresh, lifted
 * out of MasterMapWindow. The geoloc DB/storage pipeline is untouched — this only reads from it.
 */
public final class TileProvider {
	private final Map<Long, BufferedImage> tileImgs = new ConcurrentHashMap<Long, BufferedImage>();
	private final Map<Long, Tex> tileTex = new HashMap<Long, Tex>();
	private final Map<Long, String> tileMnms = new ConcurrentHashMap<Long, String>(); // key -> grid hash
	private volatile boolean dirty = false;
	private int tileSize = 100;
	// Scope/layer the most recent refresh() was queued for, and the scope whose tiles are currently
	// promoted into tileTex. While these differ, tileTex still holds the PREVIOUS scope's tiles, so a
	// browse-fit on the new scope must wait (see loaded()).
	private volatile String pendingKey = null;
	private volatile String readyKey = null; // key whose images the worker just staged into tileImgs
	private String loadedKey = null;

	public static long key(int fx, int fy) {
		return (((long) fx << 32) | (fy & 0xFFFFFFFFL));
	}
	public static int keyX(long k) { return ((int) (k >> 32)); }
	public static int keyY(long k) { return ((int) k); }

	public int tileSize() { return (tileSize); }
	public boolean isEmpty() { return (tileTex.isEmpty()); }
	public int size() { return (tileTex.size()); }
	public boolean contains(int fx, int fy) { return (tileTex.containsKey(key(fx, fy))); }
	public java.util.Set<Long> keys() { return (tileTex.keySet()); }

	/** Promote freshly-decoded DB images into GL textures (call on the render thread). */
	public void syncIfDirty() {
		if (!dirty)
			return;
		dirty = false;
		loadedKey = readyKey; // tileTex now reflects the scope the worker staged
		for (Tex t : tileTex.values())
			if (t instanceof TexI)
				((TexI) t).dispose();
		tileTex.clear();
		boolean sizeSet = false;
		for (Map.Entry<Long, BufferedImage> e : tileImgs.entrySet()) {
			BufferedImage img = e.getValue();
			tileTex.put(e.getKey(), new TexI(img));
			if (!sizeSet) {
				tileSize = Math.max(16, img.getWidth());
				sizeSet = true;
			}
		}
	}

	/**
	 * True once the most recently requested scope's tiles have been promoted into {@code tileTex}
	 * (i.e. an async {@link #refresh} has completed and {@link #syncIfDirty} has run). Until then
	 * {@code tileTex} still holds the previous scope's tiles, so callers that fit the camera to the
	 * tile extent (the browse-fit) should wait for this rather than fit to a stale extent.
	 */
	public boolean loaded() {
		String want = pendingKey;
		return (want == null || want.equals(loadedKey));
	}

	/** Iterate the loaded stored tiles, blitting the BEST available texture per cell. */
	public interface TileSink {
		void tile(int fx, int fy, Tex tex);
	}

	public void forEachStored(TileSink sink) {
		for (Map.Entry<Long, Tex> e : tileTex.entrySet()) {
			long k = e.getKey();
			sink.tile(keyX(k), keyY(k), bestTileTex(k, e.getValue()));
		}
	}

	/** Detailed server-rendered terrain for a stored tile if it has loaded, else the flat DB tile. */
	public Tex bestTileTex(long key, Tex flat) {
		Tex det = MiniMap.detailedTexByMnm(tileMnms.get(key));
		return ((det != null) ? det : flat);
	}

	/** Live detailed terrain for a session grid coord (detailed first, simple while streaming). */
	public static Tex liveGridTex(MiniMap mini, Coord cg) {
		try {
			return ((mini == null) ? null : mini.getViewerGridTex(cg));
		} catch (Throwable t) {
			return (null);
		}
	}

	/** Bounding box (minx,miny,maxx,maxy) of loaded stored tiles, or null if empty. */
	public int[] extent() {
		if (tileTex.isEmpty())
			return (null);
		int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE;
		for (long k : tileTex.keySet()) {
			int fx = keyX(k), fy = keyY(k);
			minx = Math.min(minx, fx); maxx = Math.max(maxx, fx);
			miny = Math.min(miny, fy); maxy = Math.max(maxy, fy);
		}
		return (new int[] {minx, miny, maxx, maxy});
	}

	/**
	 * Queue an async reload of the tile set for a scope off the master-map worker. {@code global}
	 * picks committed global tiles; otherwise the given session's observed tiles are loaded.
	 */
	public void refresh(final int layer, final boolean global, final long sessionId) {
		try {
			if (!MasterMap.instance().available())
				return;
			final String scopeKey = (global ? "G" : "S" + sessionId) + ":" + layer;
			pendingKey = scopeKey;
			MasterMap.instance().submit(new Runnable() {
				public void run() {
					MasterMapStore store = MasterMap.instance().store();
					if (store == null)
						return;
					int R = 1 << 20;
					List<MapTileImage> tiles = global
						? store.loadGlobalTilesInRange(layer, -R, -R, R, R)
						: store.loadSessionTilesInRange(sessionId, layer, -R, -R, R, R);
					Map<Long, BufferedImage> imgs = new HashMap<Long, BufferedImage>();
					Map<Long, String> mnms = new HashMap<Long, String>();
					for (MapTileImage t : tiles) {
						try {
							BufferedImage img = ImageIO.read(new ByteArrayInputStream(t.png));
							if (img != null) {
								long k = key(t.ferineX, t.ferineY);
								imgs.put(k, img);
								if (t.mnm != null && !t.mnm.isEmpty())
									mnms.put(k, t.mnm);
							}
						} catch (Throwable ignore) {
						}
					}
					tileImgs.clear();
					tileImgs.putAll(imgs);
					tileMnms.clear();
					tileMnms.putAll(mnms);
					readyKey = scopeKey;
					dirty = true;
				}
			});
		} catch (Throwable t) {
		}
	}
}
