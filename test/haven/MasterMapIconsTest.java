package haven;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;

import org.junit.Test;

/**
 * Verifies the curated Master Map marker icons are bundled on the classpath at the EXACT path
 * {@code MapLayerRenderer.loadPoiIcon} reads ({@code /res/gfx/hud/mmap/poi/<catalogId>.png}). This
 * catches a broken bundling step or a path typo without needing the GL UI — the markers fall back
 * to painted dots only if these are missing, so this guards the "real icons" requirement.
 */
public class MasterMapIconsTest {
	private static final String[] KEYS = {
		"minehole", "ladder", "cavein_n", "cavein_w", "caveout_n", "caveout_w",
		"well", "crossroads", "claim", "vclaim", "cstatue", "vstand",
	};

	@Test
	public void curatedMarkerIconsAreBundled() throws Exception {
		for (String k : KEYS) {
			String path = "/res/gfx/hud/mmap/poi/" + k + ".png";
			try (InputStream in = getClass().getResourceAsStream(path)) {
				assertNotNull("missing bundled marker icon " + path, in);
				assertTrue("empty marker icon " + path, in.read() != -1);
			}
		}
	}
}
