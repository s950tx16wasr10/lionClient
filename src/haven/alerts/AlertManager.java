package haven.alerts;

import haven.Audio;
import haven.Config;
import haven.Gob;
import haven.KinInfo;
import haven.Resource;

/**
 * Session-local, unified alert manager. Plays a sound once per (gob, type) until cleared —
 * or, when sound-memo is off, until the gob despawns. Covers nearby players (unknown/red),
 * combat aggro, and beasts/forage. Volume is scaled by {@link Config#alertVol}.
 *
 * <p>Uses the shared alarm sound for now (a per-type sound override is a documented
 * follow-up). A missing sound is silent and never throws on the scan/render path.
 */
public final class AlertManager {
	private final AlertSeen seen = new AlertSeen();
	private static Resource alarm;

	private static Resource alarm() {
		if (alarm == null)
			alarm = Resource.load("sfx/alarm", 1);
		return alarm;
	}

	/** Scan a non-human gob (beast/forage). Never throws. */
	public void scan(Gob gob) {
		if (gob == null)
			return;
		try {
			if (gob.isHuman())
				return; // players go through firePlayer, preserving the existing not-party gating
			AlertType t = AlertClassifier.classify(gob.resname());
			if (t != null)
				fire(t, gob.id);
		} catch (Throwable e) {
		}
	}

	/** Alert on a nearby human (unknown or red). Called from the existing alarm gating. */
	public void firePlayer(Gob gob) {
		if (gob == null)
			return;
		try {
			KinInfo kin = gob.getattr(KinInfo.class);
			AlertType t = (kin == null) ? AlertType.PLAYER_UNKNOWN : ((kin.group == 2) ? AlertType.PLAYER_RED : null);
			if (t != null)
				fire(t, gob.id);
		} catch (Throwable e) {
		}
	}

	/** Alert when a combat relation is formed (called from Fightview). */
	public void fireAggro(int gobId) {
		fire(AlertType.AGGRO, gobId);
	}

	private void fire(AlertType t, int gobId) {
		if (!enabled(t))
			return;
		if (seen.firstTime(gobId, t))
			play();
	}

	/** Forget a despawned gob's alerts, unless sound-memo keeps them. */
	public void forget(int gobId) {
		if (!Config.soundMemo)
			seen.forget(gobId);
	}

	public void test() {
		play();
	}

	public void clearSeen() {
		seen.clear();
	}

	private void play() {
		if (Config.alertVol <= 0)
			return;
		try {
			Audio.play(alarm(), Config.alertVol / 100.0);
		} catch (Throwable t) {
		}
	}

	private static boolean enabled(AlertType t) {
		switch (t) {
		case PLAYER_UNKNOWN:
			return Config.alarmunknown;
		case PLAYER_RED:
			return Config.alarmred;
		case AGGRO:
			return Config.alertAggro;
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
