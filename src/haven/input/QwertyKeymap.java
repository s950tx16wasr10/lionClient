package haven.input;

import java.awt.event.KeyEvent;

/**
 * Pure key-mapping and WASD-conflict logic for the QWERTY action toolbar, with no UI or
 * resource dependencies so it can be unit-tested headlessly (the toolbar widget itself
 * drags in GL/resource static initializers).
 */
public final class QwertyKeymap {
	private QwertyKeymap() {
	}

	/** Map a top-row letter keycode (Q W E R T Y U I O P) to belt slot 0-9, or -1 otherwise. */
	public static int slot(int code) {
		switch (code) {
		case KeyEvent.VK_Q:
			return (0);
		case KeyEvent.VK_W:
			return (1);
		case KeyEvent.VK_E:
			return (2);
		case KeyEvent.VK_R:
			return (3);
		case KeyEvent.VK_T:
			return (4);
		case KeyEvent.VK_Y:
			return (5);
		case KeyEvent.VK_U:
			return (6);
		case KeyEvent.VK_I:
			return (7);
		case KeyEvent.VK_O:
			return (8);
		case KeyEvent.VK_P:
			return (9);
		default:
			return (-1);
		}
	}

	/**
	 * Whether a Q-P keypress should fire the toolbar given WASD state and held modifiers.
	 * Alt/Ctrl/Meta never fire (preserving speed hotkeys); when WASD is on and a modifier is
	 * required, only Shift fires (so plain W still walks).
	 */
	public static boolean fires(boolean wasdOn, boolean requireModWhenWasd, boolean shift, boolean alt, boolean ctrl,
			boolean meta) {
		if (alt || ctrl || meta)
			return (false);
		if (wasdOn && requireModWhenWasd)
			return (shift);
		return (true);
	}
}
