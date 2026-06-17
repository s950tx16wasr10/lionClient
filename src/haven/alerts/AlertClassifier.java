package haven.alerts;

/** Pure resource-name classification into an {@link AlertType} (no UI dependencies). */
public final class AlertClassifier {
	private AlertClassifier() {
	}

	/** Classify a gob resource name into an alert type, or null if it is not an alertable object. */
	public static AlertType classify(String resname) {
		if (resname == null)
			return null;
		String r = resname.toLowerCase();
		if (r.contains("troll"))
			return AlertType.TROLL;
		if (r.contains("bear"))
			return AlertType.BEAR;
		if (r.contains("/bram"))
			return AlertType.RAM; // bram = the wild ram kritter
		if (r.contains("bluebell"))
			return AlertType.BLUEBELL;
		if (r.contains("flotsam"))
			return AlertType.FLOTSAM;
		if (r.contains("pearl"))
			return AlertType.PEARL;
		return null;
	}
}
