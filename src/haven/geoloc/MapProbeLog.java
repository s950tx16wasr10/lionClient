package haven.geoloc;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;

/**
 * Gated, read-only diagnostic logger for the master-map runtime probes (report §21). OFF by
 * default; enable with {@code -Dlionclient.mapprobe=true}. When enabled it appends tab-separated,
 * timestamped lines to {@code ~/.lionclient/maps/probe.log} (override with
 * {@code -Dlionclient.mapprobe.file}).
 *
 * <p>Every probe is strictly observe-and-record: it never interacts with the world, never
 * auto-selects a travel destination, and never changes committed data. The owner runs an
 * instrumented in-game session and reads the log to resolve the probe-gated unknowns (claim
 * owner semantics B2/B3, village idol B4, mnm stability B5, travel widget B6, mixed-cave commit
 * safety B7, cave-level identification B8) before the dependent features are finalised. All
 * methods swallow every error — probing must never disturb the client.
 */
public final class MapProbeLog {
	private static final boolean ENABLED = Boolean.getBoolean("lionclient.mapprobe");
	private static PrintWriter out;
	private static boolean opened;

	private MapProbeLog() {
	}

	/** Cheap (compile-time-constant) gate; build probe message strings only when this is true. */
	public static boolean enabled() {
		return ENABLED;
	}

	/** Append one probe record. {@code probe} is a short tag (e.g. {@code "B2-polowner"}). */
	public static synchronized void log(String probe, String message) {
		if (!ENABLED)
			return;
		try {
			PrintWriter w = writer();
			if (w == null)
				return;
			w.println(System.currentTimeMillis() + "\t" + probe + "\t" + message);
			w.flush();
		} catch (Throwable t) {
			// probing must never disturb the client
		}
	}

	private static PrintWriter writer() {
		if (!opened) {
			opened = true;
			try {
				String override = System.getProperty("lionclient.mapprobe.file");
				File f = (override != null && !override.isEmpty())
						? new File(override)
						: new File(System.getProperty("user.home"), ".lionclient/maps/probe.log");
				File parent = f.getParentFile();
				if (parent != null)
					parent.mkdirs();
				out = new PrintWriter(new FileWriter(f, true), false);
			} catch (Throwable t) {
				out = null;
			}
		}
		return out;
	}
}
