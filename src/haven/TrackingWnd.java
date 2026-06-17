package haven;

import java.util.ArrayList;
import java.util.List;

/**
 * A tracking-direction window. Lion already renders these (MapView.drawtracking draws a
 * direction arc at each window's owner position from {@link #pos}/{@link #a1}/{@link #a2});
 * this adds the Apoc-compatible party "tracking broadcast" path: spawned from a
 * {@code @$[dir,delta,a1,a2,owner,bid]} chat message, deduped by {@link #broadcastID}, with a
 * Broadcast button to forward it to the party.
 */
public class TrackingWnd extends Window {
	public static List<TrackingWnd> instances = new ArrayList<TrackingWnd>();
	public final int broadcastID, ownerid, direction, delta, a1, a2;
	public Coord pos = null;

	public TrackingWnd(Gob owner, int bid, int direction, int delta, int a1, int a2) {
		super(new Coord(100, 100), Coord.z, UI.instance.root, "Direction");
		this.broadcastID = bid;
		this.ownerid = owner.id;
		this.direction = direction;
		this.delta = delta;
		this.a1 = a1;
		this.a2 = a2;
		justclose = true;
		Label l = new Label(Coord.z, this, "Direction: " + direction + "°, delta: " + delta + "°");
		new Button(new Coord(l.sz.x + 10, 0), 70, this, "Broadcast") {
			public void click() {
				rebroadcast();
			}
		};
		pack();
		if (owner.sc != null)
			pos = owner.getc();
		instances.add(this);
	}

	void rebroadcast() {
		if ((ui != null) && (ui.chat != null) && (ui.chat.getawnd() != null))
			ui.chat.getawnd().wdgmsg("msg",
					String.format("@$[%d,%d,%d,%d,%d,%d]", direction, delta, a1, a2, ownerid, broadcastID));
	}

	public void destroy() {
		instances.remove(this);
		super.destroy();
	}
}
