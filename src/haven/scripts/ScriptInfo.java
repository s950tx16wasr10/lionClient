package haven.scripts;

import java.io.File;

/** One discovered script: its file, runtime type, and parsed metadata. */
public final class ScriptInfo {
	public enum Type {
		GROOVY, JBOT
	}

	public final File file;
	public final Type type;
	public final ScriptMetadata meta;

	public ScriptInfo(File file, Type type, ScriptMetadata meta) {
		this.file = file;
		this.type = type;
		this.meta = meta;
	}

	/** File name without extension — the id Maid.doTask expects for Groovy scripts. */
	public String baseName() {
		return ScriptMetadata.stripExt(file.getName());
	}
}
