package haven.input;

import haven.Config;
import haven.Coord;
import haven.MapView;

/**
 * Click-pulse WASD movement, owned per-session by {@link haven.ClientSessionContext}.
 *
 * <p>Held W/A/S/D keys are tracked here, never in process-global statics, so two open
 * sessions cannot share or leak movement state. Each render tick, while at least one
 * direction is held and {@link Config#wasdMovement} is on, this issues a normal map-click
 * walk toward the player's position plus a direction offset, at most once per
 * {@link Config#wasdPulseMs}. Releasing the keys stops the pulses and the server walk ends
 * on its own. Diagonals are normalized so they are not faster than cardinals.
 *
 * <p>Two modes (Config.wasdCameraRelative): map-cardinal (W = map-north) or
 * camera/screen-relative (W = up on screen), the latter computed by running the cardinal
 * offset through the fixed isometric screen-to-map transform.
 */
public final class WASDMovementController {
	private volatile boolean up, down, left, right;
	private long lastPulse = 0;

	/** Mark a direction key (w/a/s/d) pressed. Called from the input thread. */
	public void press(char dir) {
		set(dir, true);
	}

	/** Mark a direction key (w/a/s/d) released. */
	public void release(char dir) {
		set(dir, false);
	}

	/** Drop all held directions (session switch, focus loss, feature toggled off). */
	public void clear() {
		up = down = left = right = false;
	}

	private void set(char dir, boolean v) {
		switch (Character.toLowerCase(dir)) {
		case 'w':
			up = v;
			break;
		case 's':
			down = v;
			break;
		case 'a':
			left = v;
			break;
		case 'd':
			right = v;
			break;
		default:
			break;
		}
	}

	/** True while any direction is held. */
	public boolean active() {
		return (up || down || left || right);
	}

	/**
	 * Per-frame pulse, called from the render thread ({@link MapView#draw}). Issues at most
	 * one walk click per {@code wasdPulseMs}; a no-op when nothing is held.
	 */
	public void tick(MapView mv) {
		Coord off = offset(up, down, left, right, Config.wasdStep);
		if (off == null)
			return;
		if (Config.wasdCameraRelative)
			off = MapView.s2m(off); // reinterpret the cardinal as a screen direction (W = screen-up)
		long now = System.currentTimeMillis();
		if (now - lastPulse < Config.wasdPulseMs)
			return;
		lastPulse = now;
		mv.wasdWalk(off);
	}

	/**
	 * Pure, headless-testable direction math: held keys to a map-space offset.
	 *
	 * @return the offset to add to the player's map coord, or {@code null} when there is no
	 *         net movement (nothing held, or opposite keys cancel). A diagonal is scaled by
	 *         {@code 1/sqrt(2)} so it is no longer than a cardinal step.
	 */
	public static Coord offset(boolean up, boolean down, boolean left, boolean right, int step) {
		int dx = (right ? 1 : 0) - (left ? 1 : 0);
		int dy = (down ? 1 : 0) - (up ? 1 : 0);
		if ((dx == 0) && (dy == 0))
			return null;
		if ((dx != 0) && (dy != 0)) {
			int d = (int) Math.round(step / Math.sqrt(2.0));
			return new Coord(dx * d, dy * d);
		}
		return new Coord(dx * step, dy * step);
	}
}
