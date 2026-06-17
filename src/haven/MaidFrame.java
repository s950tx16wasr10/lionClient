package haven;

import java.awt.Component;
import java.awt.event.*;
import java.io.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;

public class MaidFrame extends MainFrame implements KeyListener {

	private static final SessionManager smgr = new SessionManager();

	public MaidFrame(int w, int h) {
		super(w, h);

		// Close any still-open map sessions on clean JVM exit (master-map report §3.6).
		// Char-switch/eject already close via SessionManager; this covers quitting the app.
		Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
			public void run() {
				try {
					for (ClientSessionContext ctx : smgr.snapshot())
						ctx.endGeolocNow();
				} catch (Throwable t) {
				}
			}
		}, "mastermap-session-close"));

		Console.setscmd("bot", new Console.Command() {
			public void run(Console cons, String[] args) {
				String[] maidArgs = null;
				if (args.length > 2)
					maidArgs = Arrays.copyOfRange(args, 2, args.length);
				MaidUI.instance.maid.doTask(args[1], maidArgs);
			}
		});
	}

	public static SessionData getCurrentSession() {
		return smgr.activeData();
	}

	private void addSession() {
		java.util.List<SessionData> all = smgr.snapshotData();
		if (!all.isEmpty() && all.get(0).sb != null)
			all.get(0).sb.visible = true;

		Thread t = new HackThread(new Runnable() {

			public void run() {
				try {
					sessionRunner();
				} catch (InterruptedException e) {
				}
			}
		}, "Haven alternate thread");

		t.start();
	}

	// Open another login session (a different account) on its own thread.
	// Used by the SessionBar "+" button and the Alt+Insert / Ctrl+S shortcuts.
	public static void newLoginSession() {
		((MaidFrame) MainFrame.instance).addSession();
	}

	private static void addSession(SessionData ses) {
		smgr.add(ses);
	}

	private static void replaceSession(SessionData ses, SessionData newSes) {
		smgr.replace(ses, newSes);
	}

	private synchronized static void nextSession() {
		int n = smgr.count();
		if (n == 0)
			return;
		smgr.setActiveIndex((smgr.activeIndex() + 1) % n);
		((MaidFrame) MainFrame.instance).switchSession();
	}

	private synchronized static void previousSession() {
		int n = smgr.count();
		if (n == 0)
			return;
		smgr.setActiveIndex((smgr.activeIndex() + n - 1) % n);
		((MaidFrame) MainFrame.instance).switchSession();
	}

	private synchronized static void firstSession() {
		smgr.setActiveIndex(0);
		((MaidFrame) MainFrame.instance).switchSession();
	}

	private synchronized static void lastSession() {
		smgr.setActiveIndex(smgr.count() - 1);
		((MaidFrame) MainFrame.instance).switchSession();
	}

	private void switchSession() {
		SessionData cur = smgr.activeData();
		if (cur == null)
			return;
		UI newUi = cur.getUI();
		// WASD/transient input must not leak across a session switch
		if ((p.ui != null) && (p.ui.sessionCtx != null))
			p.ui.sessionCtx.clearTransientInput();
		if ((newUi != null) && (newUi.sessionCtx != null))
			newUi.sessionCtx.clearTransientInput();
		UI.instance = newUi;
		p.ui = newUi;

		if (p.ui.sess != null) {
			MainFrame.instance.setTitle(p.ui.sess.charname);
			UI.instance.sess.glob.oc.lastctick = 0;
		} else {
			MainFrame.instance.setTitle(null);
		}
	}

	public synchronized static void switchToSession(int index) {
		if (index != smgr.activeIndex()) {
			smgr.setActiveIndex(index);
			((MaidFrame) MainFrame.instance).switchSession();
		}
	}

	// Returns a snapshot copy; safe to iterate off-thread (e.g. the render thread).
	public static List<SessionData> getSessionList() {
		return smgr.snapshotData();
	}

	public static int getSessionCount() {
		return smgr.count();
	}

	public synchronized static void removeSession(UI ui) {
		if (smgr.removeByUi(ui) && smgr.count() > 0)
			((MaidFrame) MainFrame.instance).switchSession();
	}

	// Close (eject) a specific session and end its thread, repairing the active
	// session. Keeps at least one session open — use logout to return to login.
	public synchronized static void closeSession(int idx) {
		ClientSessionContext ctx = smgr.at(idx);
		if (ctx == null)
			return;
		UI ui = ctx.ui();
		if (smgr.count() <= 1) {
			// Only one session left: log it out and drop back to the login screen
			// (the session thread loops back to a fresh login UI). Don't remove the slot.
			if (ui != null && ui.sess != null)
				ui.sess.close();
			return;
		}
		Thread t = ctx.thread();
		if (ui != null && ui.sess != null)
			ui.sess.close();
		smgr.removeAt(idx);
		if (t != null)
			t.interrupt();
		((MaidFrame) MainFrame.instance).switchSession();
	}

	@Override
	public Component add(Component comp) {
		if (comp instanceof HavenPanel) {
			comp.addKeyListener(this);
		}

		return super.add(comp);
	}

	@Override
	public void remove(Component comp) {
		if (comp instanceof HavenPanel) {
			comp.removeKeyListener(this);
		}
		super.remove(comp);
	}

	public void keyPressed(KeyEvent e) {
		if (e.isShiftDown()) {
			e.consume();
		}
	}

	public void keyReleased(KeyEvent e) {
		if (e.isShiftDown()) {
			int i;
			switch (e.getKeyCode()) {
			case KeyEvent.VK_F1:
				i = 0;
				break;
			case KeyEvent.VK_F2:
				i = 1;
				break;
			case KeyEvent.VK_F3:
				i = 2;
				break;
			case KeyEvent.VK_F4:
				i = 3;
				break;
			case KeyEvent.VK_F5:
				i = 4;
				break;
			case KeyEvent.VK_F6:
				i = 5;
				break;
			case KeyEvent.VK_F7:
				i = 6;
				break;
			case KeyEvent.VK_F8:
				i = 7;
				break;
			case KeyEvent.VK_F9:
				i = 8;
				break;
			case KeyEvent.VK_F10:
				i = 9;
				break;
			case KeyEvent.VK_F11:
				i = 10;
				break;
			case KeyEvent.VK_F12:
				i = 11;
				break;
			case KeyEvent.VK_ESCAPE:
				i = -2;
				break;
			default:
				return;
			}
			e.consume();
			if (i >= 0) {
				MaidUI.instance.maid.doTask(i);
			} else if (i == -2) {
				MaidUI.instance.maid.stopTask();
			}
		} else if (e.isAltDown()) {
			switch (e.getKeyCode()) {
			case KeyEvent.VK_INSERT:
				addSession();
				break;
			case KeyEvent.VK_1: switchToSession(0); break;
			case KeyEvent.VK_2: switchToSession(1); break;
			case KeyEvent.VK_3: switchToSession(2); break;
			case KeyEvent.VK_4: switchToSession(3); break;
			case KeyEvent.VK_5: switchToSession(4); break;
			case KeyEvent.VK_6: switchToSession(5); break;
			case KeyEvent.VK_7: switchToSession(6); break;
			case KeyEvent.VK_8: switchToSession(7); break;
			case KeyEvent.VK_9: switchToSession(8); break;
			case KeyEvent.VK_0: switchToSession(9); break;
			case KeyEvent.VK_PAGE_UP:
				nextSession();
				break;
			case KeyEvent.VK_PAGE_DOWN:
				previousSession();
				break;
			case KeyEvent.VK_A:
				Config.autoaggro = !Config.autoaggro;
				Config.aggrored = true;
				Config.aggrounknown = true;
				Config.saveOptions();
				String str = "Auto-aggro: " + (Config.autoaggro ? "ON" : "OFF");
				UI curSessUI = getCurrentSession().getUI();
				curSessUI.cons.out.println(str);
				curSessUI.slen.error(str);
				break;
			default:
				return;
			}

			e.consume();
		} else if (e.isControlDown()) {
			switch (e.getKeyCode()) {
				case KeyEvent.VK_S:
					addSession();
					break;
				default:
					return;
			}
			e.consume();
		}
	}

	public void keyTyped(KeyEvent e) {
		if (e.isShiftDown()) {
			e.consume();
		}
	}

	private void sessionRunner() throws InterruptedException {
		SessionData ns = null;
		while (true) {
			UI loginUi = p.newui(null);
			p.ui = loginUi;
			// add login UI so we can switch to it
			// once the session has been established we will need to replace it
			// with proper UI
			SessionData loginThreadUi = new SessionData(Thread.currentThread(), loginUi);

			// if session was closed remotely
			// we need to replace the old sessiondata object
			if (ns != null)
				replaceSession(ns, loginThreadUi);
			else
				addSession(loginThreadUi);

			Widget pwdg = loginUi.widgets.get(0);

			Coord sbc = SessionBar.initPos;
			// if there is already another sessionbar use its coord
			if (MaidFrame.getSessionCount() > 1) {
				try {
					sbc = MaidFrame.getSessionList().get(0).sb.c;
				} catch (Exception e) {
				}
			}

			MaidFrame.getCurrentSession().sb = new SessionBar(sbc, pwdg);
			// SessionBar stays visible even for a single session (multiclient is discoverable)

			Bootstrap bill = new Bootstrap();
			if (Config.defserv != null) {
				bill.setaddr(Config.defserv);
			}
			if ((Config.authuser != null) && (Config.authck != null)) {
				bill.setinitcookie(Config.authuser, Config.authck);
				Config.authck = null;
			}

			Session sess = bill.run(p, loginUi);
			RemoteUI rui = new RemoteUI(sess);
			UI n = p.newui(sess);
			sess.ui = n;
			ns = new SessionData(Thread.currentThread(), n);
			replaceSession(loginThreadUi, ns);

			rui.run(n);
		}
	}

	// @Override
	public void run() {
		addWindowListener(new WindowAdapter() {

			@Override
			public void windowClosing(WindowEvent e) {
				g.interrupt();
			}
		});
		addComponentListener(new ComponentAdapter() {

			@Override
			public void componentResized(ComponentEvent evt) {
				innerSize.setSize(getWidth() - insetsSize.width, getHeight() - insetsSize.height);
				centerPoint.setLocation(innerSize.width / 2, innerSize.height / 2);
			}
		});
		Thread ui = new HackThread(p, "Haven UI thread");
		p.setfsm(this);
		ui.start();
		try {
			sessionRunner();
		} catch (InterruptedException e) {
		} finally {
			ui.interrupt();
			dispose();
		}
	}

	public static void main(final String[] args) {
		/*
		 * Set up the error handler as early as humanly possible.
		 */
		ThreadGroup g = new ThreadGroup("Haven client");
		String ed;
		if (!(ed = Utils.getprop("haven.errorurl", "")).equals("")) {
			try {
				final haven.error.ErrorHandler hg = new haven.error.ErrorHandler(new java.net.URL(ed));
				hg.sethandler(new haven.error.ErrorGui(null) {

					public void errorsent() {
						hg.interrupt();
					}
				});
				g = hg;
			} catch (java.net.MalformedURLException e) {
			}
		}
		Thread main = new HackThread(g, new Runnable() {

			public void run() {
				try {
					javabughack();
				} catch (InterruptedException e) {
					return;
				}
				main2(args);
			}
		}, "Haven main thread");
		main.start();
		try {
			main.join();
		} catch (InterruptedException e) {
			g.interrupt();
			return;
		}
		System.exit(0);
	}

	private static void javabughack() throws InterruptedException {
		// Removed obsolete Swing invokeAndWait / AWT-deadlock hack (unnecessary and
		// counterproductive on modern macOS / current Java).
		/*
		 * Work around another deadl bug in Sun's JNLP client.
		 */
		javax.imageio.spi.IIORegistry.getDefaultInstance();
	}

	private static void main2(String[] args) {
		Config.cmdline(args);
		ThreadGroup g = HackThread.tg();
		setupres();
		MaidFrame f = new MaidFrame(800, 600);
		if (Config.fullscreen) {
			f.setfs();
		}
		f.g = g;
		if (g instanceof haven.error.ErrorHandler) {
			final haven.error.ErrorHandler hg = (haven.error.ErrorHandler) g;
			hg.sethandler(new haven.error.ErrorGui(null) {

				public void errorsent() {
					hg.interrupt();
				}
			});
		}
		f.run();
		dumplist(Resource.loadwaited, Config.loadwaited);
		dumplist(Resource.cached(), Config.allused);
		if (ResCache.global != null) {
			try {
				Collection<Resource> used = new LinkedList<Resource>();
				for (Resource res : Resource.cached()) {
					if (res.prio >= 0) {
						used.add(res);
					}
				}
				Writer w = new OutputStreamWriter(ResCache.global.store("tmp/allused"), "UTF-8");
				try {
					Resource.dumplist(used, w);
				} finally {
					w.close();
				}
			} catch (IOException e) {
			}
		}
	}

	private static void dumplist(Collection<Resource> list, String fn) {
		try {
			if (fn != null) {
				Writer w = new OutputStreamWriter(new FileOutputStream(fn), "UTF-8");
				try {
					Resource.dumplist(list, w);
				} finally {
					w.close();
				}
			}
		} catch (IOException e) {
			throw (new RuntimeException(e));
		}
	}
}
