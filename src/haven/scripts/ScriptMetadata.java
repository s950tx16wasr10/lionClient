package haven.scripts;

/**
 * Parsed header metadata for a script. Pure (no IO/UI), so it is unit-testable. Supports
 * both the Groovy/Maid convention {@code // @key value} and the union/jbot convention
 * {@code //#!key = value} (or a bare {@code //#!flag}).
 */
public final class ScriptMetadata {
	public final String name;
	public final String description;
	public final String hotkey;
	public final boolean hidden;

	public ScriptMetadata(String name, String description, String hotkey, boolean hidden) {
		this.name = name;
		this.description = description;
		this.hotkey = hotkey;
		this.hidden = hidden;
	}

	/** Parse the leading comment header of a script; name defaults to the file name. */
	public static ScriptMetadata parse(String fileName, String content) {
		String name = null, desc = null, hotkey = null;
		boolean hidden = false;
		if (content != null) {
			String[] lines = content.split("\n");
			for (int i = 0; (i < lines.length) && (i < 200); i++) {
				String line = lines[i].trim();
				if (line.isEmpty() || line.startsWith("/*") || line.startsWith("*"))
					continue;
				String key = null, val = null;
				if (line.startsWith("//#!")) { // union jbot: //#!key = value  or //#!flag
					String body = line.substring(4).trim();
					int eq = body.indexOf('=');
					key = (eq >= 0 ? body.substring(0, eq) : body).trim().toLowerCase();
					val = (eq >= 0 ? body.substring(eq + 1).trim() : "");
				} else if (line.startsWith("//")) { // groovy/maid: // @key value
					int at = line.indexOf('@');
					if (at >= 0) {
						String body = line.substring(at + 1).trim();
						int sp = body.indexOf(' ');
						key = (sp >= 0 ? body.substring(0, sp) : body).trim().toLowerCase();
						val = (sp >= 0 ? body.substring(sp + 1).trim() : "");
					}
				} else {
					break; // first non-comment line ends the header
				}
				if (key == null)
					continue;
				if (key.equals("name"))
					name = val;
				else if (key.equals("description") || key.equals("tooltip"))
					desc = val;
				else if (key.equals("hotkey"))
					hotkey = val;
				else if (key.equals("hidden") || key.equals("dontshow"))
					hidden = val.isEmpty() || val.equalsIgnoreCase("true");
			}
		}
		if ((name == null) || name.isEmpty())
			name = stripExt(fileName);
		return new ScriptMetadata(name, desc, hotkey, hidden);
	}

	static String stripExt(String f) {
		if (f == null)
			return "";
		int d = f.lastIndexOf('.');
		return (d > 0) ? f.substring(0, d) : f;
	}
}
