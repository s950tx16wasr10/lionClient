package haven.alerts;

import haven.Audio;
import haven.Config;
import haven.Gob;
import haven.Resource;

/**
 * Session-local beast/forage alert manager. Classifies scanned gobs and plays a sound once
 * per (gob, type) until cleared. Per-type enable flags live in {@link Config}; players and
 * combat aggro stay on the existing alarm/autoaggro systems.
 *
 * <p>Uses the shared alarm sound for now; a per-type sound override is a documented
 * follow-up. A missing sound is silent (never throws on the scan/render path).
 */
public final class AlertManager {
	private final AlertSeen seen = new AlertSeen();
	private static Resource alarm;

	private static Resource alarm() {
		if (alarm == null)
			alarm = Resource.load("sfx/alarm", 1);
		return alarm;
	}

	/** Scan one gob each frame; alerts at most once per (gob, type). Never throws. */
	public void scan(Gob gob) {
		if (gob == null)
			return;
		try {
			if (gob.isHuman())
				return; // players handled by the existing alarm system
			AlertType t = AlertClassifier.classify(gob.resname());
			if ((t == null) || !enabled(t))
				return;
			if (seen.firstTime(gob.id, t))
				play();
		} catch (Throwable e) {
			// classification/resource hiccups must never disturb the render loop
		}
	}

	/** Preview the alert sound. */
	public void test() {
		play();
	}

	/** Forget all seen ids so alerts can fire again. */
	public void clearSeen() {
		seen.clear();
	}

	private void play() {
		try {
			Audio.play(alarm());
		} catch (Throwable t) {
			// missing sound -> silent
		}
	}

	private static boolean enabled(AlertType t) {
		switch (t) {
		case TROLL:
			return Config.alertTroll;
		case BEAR:
			return Config.alertBear;
		case RAM:
			return Config.alertRam;
		case BLUEBELL:
			return Config.alertBluebell;
		case FLOTSAM:
			return Config.alertFlotsam;
		case PEARL:
			return Config.alertPearl;
		default:
			return false;
		}
	}
}
