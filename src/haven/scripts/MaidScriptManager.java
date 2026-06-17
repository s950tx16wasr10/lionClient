package haven.scripts;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Scans a script folder for Groovy (.groovy) and union (.jbot) scripts and parses metadata. */
public final class MaidScriptManager {
	private MaidScriptManager() {
	}

	public static List<ScriptInfo> scan(String folder) {
		List<ScriptInfo> list = new ArrayList<ScriptInfo>();
		File[] files = new File(folder).listFiles();
		if (files == null)
			return list;
		for (File f : files) {
			if (!f.isFile())
				continue;
			String n = f.getName().toLowerCase();
			ScriptInfo.Type t = n.endsWith(".groovy") ? ScriptInfo.Type.GROOVY
					: (n.endsWith(".jbot") ? ScriptInfo.Type.JBOT : null);
			if (t == null)
				continue;
			ScriptMetadata meta = ScriptMetadata.parse(f.getName(), read(f));
			if (!meta.hidden)
				list.add(new ScriptInfo(f, t, meta));
		}
		Collections.sort(list, new Comparator<ScriptInfo>() {
			public int compare(ScriptInfo a, ScriptInfo b) {
				return a.meta.name.compareToIgnoreCase(b.meta.name);
			}
		});
		return list;
	}

	private static String read(File f) {
		try {
			return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
		} catch (Throwable t) {
			return null;
		}
	}
}
