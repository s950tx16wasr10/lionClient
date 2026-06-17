package haven;

import java.awt.event.KeyEvent;
import java.util.Properties;

import haven.input.QwertyKeymap;

/**
 * A QWERTY action toolbar: ten belt slots fired by the keyboard's top letter row
 * Q W E R T Y U I O P. Those keycodes are not contiguous, so this overrides the base
 * contiguous key-&gt;slot mapping with an explicit table (mirrors the numpad-bar pattern).
 *
 * <p>Coexists with WASD movement: when {@link Config#wasdMovement} is on and
 * {@link Config#qwertyToolbarRequiresModifierWhenWASD} is set, the row fires only with
 * Shift held, so plain W still walks. Alt/Ctrl/Meta combinations never fire the toolbar,
 * so e.g. Alt+W speed hotkeys are preserved. Key-mapping/conflict logic lives in the pure,
 * testable {@link QwertyKeymap}.
 *
 * <p>The bar uses belt 14 and does not cycle belts, keeping an independent layout. Note
 * belt 14 is shared storage with the numpad bar's lowest cycle position, so cycling the
 * numpad bar onto belt 14 would share contents with this bar.
 */
public class QwertyToolbarWnd extends ToolbarWnd {
	public QwertyToolbarWnd(Coord c, Widget parent, String name, Properties bc, int belt) {
		super(c, parent, name, bc, belt, KeyEvent.VK_Q);
	}

	public boolean globtype(char ch, KeyEvent ev) {
		int slot = QwertyKeymap.slot(ev.getKeyCode());
		if ((slot >= 0) && QwertyKeymap.fires(Config.wasdMovement, Config.qwertyToolbarRequiresModifierWhenWASD,
				ev.isShiftDown(), ev.isAltDown(), ev.isControlDown(), ev.isMetaDown())) {
			if (useSlot(slot))
				return (true);
		}
		// Do not fall through to ToolbarWnd.globtype: its (code - VK_Q) mapping would
		// mis-fire on nearby keycodes. Let other widgets handle non-QWERTY keys.
		return (false);
	}

	/** Keep this bar pinned to its dedicated belt (no +/- cycling into other bars' belts). */
	protected void nextBelt() {
	}

	protected void prevBelt() {
	}
}
