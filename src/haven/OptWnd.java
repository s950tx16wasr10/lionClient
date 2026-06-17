/*
 *  This file is part of the Haven & Hearth game client.
 *  Copyright (C) 2009 Fredrik Tolf <fredrik@dolda2000.com>, and
 *                     Björn Johannessen <johannessen.bjorn@gmail.com>
 *
 *  Redistribution and/or modification of this file is subject to the
 *  terms of the GNU Lesser General Public License, version 3, as
 *  published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  Other parts of this source tree adhere to other copying
 *  rights. Please see the file `COPYING' in the root directory of the
 *  source tree for details.
 *
 *  A copy the GNU Lesser General Public License is distributed along
 *  with the source tree of which this file is a part in the file
 *  `doc/LPGL-3'. If it is missing for any reason, please see the Free
 *  Software Foundation's website at <http://www.fsf.org/>, or write
 *  to the Free Software Foundation, Inc., 59 Temple Place, Suite 330,
 *  Boston, MA 02111-1307 USA
 */

package haven;

import haven.SelectorWnd.Callback;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class OptWnd extends Window {
	public static final RichText.Foundry foundry = new RichText.Foundry(TextAttribute.FAMILY, "SansSerif", TextAttribute.SIZE, 10);
	private static final BufferedImage cfgimgu = Resource.loadimg("gfx/hud/buttons/centeru");
	private static final BufferedImage cfgimgd = Resource.loadimg("gfx/hud/buttons/centerd");
	private Tabs body;
	private Frame frame;                            // content border, resized with the window
	private Coord mincont = new Coord(530, 445);    // minimum content size (computed to fit all tabs)
	private Coord curcont = new Coord(530, 445);    // current content size
	private boolean rsm = false;                    // resize-drag in progress
	private Coord rzoff = Coord.z;                  // last mouse pos during a resize-drag
	private static final BufferedImage gripimg = Resource.loadimg("gfx/hud/gripbr");
	private static final Coord gripsz = new Coord(16, 17);
	private String curcam;
	private Map<String, CamInfo> caminfomap = new HashMap<String, CamInfo>();
	private Map<String, String> camname2type = new HashMap<String, String>();
	private Map<String, String[]> camargs = new HashMap<String, String[]>();
	private Comparator<String> camcomp = new Comparator<String>() {
		public int compare(String a, String b) {
			if (a.startsWith("The "))
				a = a.substring(4);
			if (b.startsWith("The "))
				b = b.substring(4);
			return (a.compareTo(b));
		}
	};

	private static class CamInfo {
		String name, desc;
		Tabs.Tab args;

		public CamInfo(String name, String desc, Tabs.Tab args) {
			this.name = name;
			this.desc = desc;
			this.args = args;
		}
	}

	public OptWnd(Coord c, Widget parent) {
		super(c, new Coord(550, 445), parent, "Options");

		body = new Tabs(Coord.z, new Coord(530, 445), this) {
			public void changed(Tab from, Tab to) {
				Utils.setpref("optwndtab", to.btn.text.text);
				from.btn.c.y = 0;
				to.btn.c.y = -2;
			}
		};
		Widget tab;

		{ /* GENERAL TAB */
			tab = body.new Tab(new Coord(0, 0), 60, "General");

			new Button(new Coord(10, 40), 125, tab, "Quit") {
				public void click() {
					HackThread.tg().interrupt();
				}
			};
			new Button(new Coord(10, 70), 125, tab, "Log out") {
				public void click() {
					ui.close();
				}
			};
			new Button(new Coord(10, 100), 125, tab, "Toggle fullscreen") {
				public void click() {
					if (ui.fsm != null) {
						if (ui.fsm.hasfs())
							ui.fsm.setwnd();
						else
							ui.fsm.setfs();
					}
				}
			};

			int y = 95;
			(new CheckBox(new Coord(10, (y += 35)), tab, "Use new minimap (restart required)") {
				public void changed(boolean val) {
					Config.new_minimap = val;
					Config.saveOptions();
				}
			}).a = Config.new_minimap;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Use new chat (restart required)") {
				public void changed(boolean val) {
					Config.new_chat = val;
					Config.saveOptions();
				}
			}).a = Config.new_chat;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Add timestamp in chat") {
				public void changed(boolean val) {
					Config.timestamp = val;
					Config.saveOptions();
				}
			}).a = Config.timestamp;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Show session bar (multi-client)") {
				public void changed(boolean val) {
					Config.showSessionBar = val;
					Config.saveOptions();
				}
			}).a = Config.showSessionBar;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Show dowsing direcion") {
				public void changed(boolean val) {
					Config.showDirection = val;
					Config.saveOptions();
				}
			}).a = Config.showDirection;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Always show heartling names") {
				public void changed(boolean val) {
					Config.showNames = val;
					Config.saveOptions();
				}
			}).a = Config.showNames;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Always show other kin names") {
				public void changed(boolean val) {
					Config.showOtherNames = val;
					Config.saveOptions();
				}
			}).a = Config.showOtherNames;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Show smileys in chat") {
				public void changed(boolean val) {
					Config.use_smileys = val;
					Config.saveOptions();
				}
			}).a = Config.use_smileys;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Show item quality") {
				public void changed(boolean val) {
					Config.showq = val;
					Config.saveOptions();
				}
			}).a = Config.showq;

			(new CheckBox(new Coord(10, (y += 35)), tab, "Show player path") {
				public void changed(boolean val) {
					Config.showpath = val;
					Config.saveOptions();
				}
			}).a = Config.showpath;
			y = -10;
			(new CheckBox(new Coord(220, (y += 35)), tab, "Fast menu") {
				public void changed(boolean val) {
					Config.fastFlowerAnim = val;
					Config.saveOptions();
				}
			}).a = Config.fastFlowerAnim;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Compress screenshots") {
				public void changed(boolean val) {
					Config.sshot_compress = val;
					Config.saveOptions();
				}
			}).a = Config.sshot_compress;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Exclude UI from screenshot") {
				public void changed(boolean val) {
					Config.sshot_noui = val;
					Config.saveOptions();
				}
			}).a = Config.sshot_noui;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Exclude names from screenshot") {
				public void changed(boolean val) {
					Config.sshot_nonames = val;
					Config.saveOptions();
				}
			}).a = Config.sshot_nonames;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Use optimized claim higlighting") {
				public void changed(boolean val) {
					Config.newclaim = val;
					Config.saveOptions();
				}
			}).a = Config.newclaim;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Show digit toolbar") {
				public void changed(boolean val) {
					ui.mnu.digitbar.visible = val;
					Config.setWindowOpt(ui.mnu.digitbar.name, val);
				}
			}).a = ui.mnu.digitbar.visible;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Show F-button toolbar") {
				public void changed(boolean val) {
					ui.mnu.functionbar.visible = val;
					Config.setWindowOpt(ui.mnu.functionbar.name, val);
				}
			}).a = ui.mnu.functionbar.visible;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Show numpad toolbar") {
				public void changed(boolean val) {
					ui.mnu.numpadbar.visible = val;
					Config.setWindowOpt(ui.mnu.numpadbar.name, val);
				}
			}).a = ui.mnu.numpadbar.visible;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Highlight combat skills") {
				public void changed(boolean val) {
					Config.highlightSkills = val;
					Config.saveOptions();
				}
			}).a = Config.highlightSkills;

			(new CheckBox(new Coord(220, (y += 35)), tab, "Show FEP bar") {
				public void changed(boolean val) {
					Config.fepbar = val;
					Config.saveOptions();
					for (SessionData sess : MaidFrame.getSessionList()) {
						sess.charWnd.fmw.visible = val;
					}
				}
			}).a = Config.fepbar;

			(new CheckBox(new Coord(220, 375), tab, "Show human gob path") {
				public void changed(boolean val) {
					Config.showgobpath = val;
					Config.saveOptions();
				}
			}).a = Config.showgobpath;

			(new CheckBox(new Coord(220, 410), tab, "Show other gob path") {
				public void changed(boolean val) {
					Config.showothergobpath = val;
					Config.saveOptions();
				}
			}).a = Config.showothergobpath;

			(new CheckBox(new Coord(370, 340), tab, "Broadleaf tile fix") { // new
				public void changed(boolean val) {
					Config.broadleafTile = val;
					Config.saveOptions();
				}
			}).a = Config.broadleafTile;

			(new CheckBox(new Coord(370, 375), tab, "Open in maximised window") { // new
				public void changed(boolean val) {
					Config.maxWindow = val;
					Config.saveOptions();
				}
			}).a = Config.maxWindow;

			(new CheckBox(new Coord(370, 410), tab, "Edged tiles") { // new
				public void changed(boolean val) {
					Config.edgedTiles = val;
					Config.saveOptions();
				}
			}).a = Config.edgedTiles;

			(new CheckBox(new Coord(440, 130), tab, "Auto-hearth") {
				public void changed(boolean val) {
					Config.autohearth = val;
					Config.saveOptions();
				}
			}).a = Config.autohearth;

			(new CheckBox(new Coord(455, 165), tab, "Unknown") {
				public void changed(boolean val) {
					Config.hearthunknown = val;
					Config.saveOptions();
				}
			}).a = Config.hearthunknown;

			(new CheckBox(new Coord(455, 195), tab, "Red") {
				public void changed(boolean val) {
					Config.hearthred = val;
					Config.saveOptions();
				}
			}).a = Config.hearthred;

			Widget editbox = new Frame(new Coord(440, 30), new Coord(90, 100), tab);
			new Label(new Coord(20, 10), editbox, "Edit mode:");
			RadioGroup editmode = new RadioGroup(editbox) {
				public void changed(int btn, String lbl) {
					Utils.setpref("editmode", lbl.toLowerCase());
				}
			};
			editmode.add("Emacs", new Coord(10, 25));
			editmode.add("PC", new Coord(10, 50));
			if (Utils.getpref("editmode", "pc").equals("emacs"))
				editmode.check("Emacs");
			else
				editmode.check("PC");
		}

		{ /* CAMERA TAB */
			curcam = Utils.getpref("defcam", "border");
			tab = body.new Tab(new Coord(70, 0), 60, "Camera");

			new Label(new Coord(10, 40), tab, "Camera type:");
			final RichTextBox caminfo = new RichTextBox(new Coord(180, 70), new Coord(210, 180), tab, "", foundry);
			caminfo.bg = new java.awt.Color(0, 0, 0, 64);
			String dragcam = "\n\n$col[225,200,100,255]{You can drag and recenter with the middle mouse button.}";
			String fscam = "\n\n$col[225,200,100,255]{Should be used in full-screen mode.}";
			addinfo("orig", "The Original", "The camera centers where you left-click.", null);
			addinfo("predict", "The Predictor",
					"The camera tries to predict where your character is heading - à la Super Mario World - and moves ahead of your character. Works unlike a charm."
							+ dragcam, null);
			addinfo("border",
					"Freestyle",
					"You can move around freely within the larger area of the window; the camera only moves along to ensure the character does not reach the edge of the window. Boom chakalak!"
							+ dragcam, null);
			addinfo("fixed", "The Fixator", "The camera is fixed, relative to your character." + dragcam, null);
			addinfo("kingsquest",
					"King's Quest",
					"The camera is static until your character comes close enough to the edge of the screen, at which point the camera snaps around the edge.",
					null);
			addinfo("cake", "Pan-O-Rama", "The camera centers at the point between your character and the mouse cursor. It's pantastic!", null);

			final Tabs cambox = new Tabs(new Coord(100, 60), new Coord(300, 200), tab);
			Tabs.Tab ctab;
			/* clicktgt arg */
			ctab = cambox.new Tab();
			new Label(new Coord(45, 10), ctab, "Fast");
			new Label(new Coord(45, 180), ctab, "Slow");
			new Scrollbar(new Coord(60, 20), 160, ctab, 0, 20) {
				{
					val = Integer.parseInt(Utils.getpref("clicktgtarg1", "10"));
					setcamargs("clicktgt", calcarg());
				}

				public boolean mouseup(Coord c, int button) {
					if (super.mouseup(c, button)) {
						setcamargs(curcam, calcarg());
						setcamera(curcam);
						Utils.setpref("clicktgtarg1", String.valueOf(val));
						return (true);
					}
					return (false);
				}

				private String calcarg() {
					return (String.valueOf(Math.cbrt(Math.cbrt(val / 24.0))));
				}
			};
			addinfo("clicktgt", "The Target Seeker", "The camera recenters smoothly where you left-click." + dragcam, ctab);
			/* fixedcake arg */
			ctab = cambox.new Tab();
			new Label(new Coord(45, 10), ctab, "Fast");
			new Label(new Coord(45, 180), ctab, "Slow");
			new Scrollbar(new Coord(60, 20), 160, ctab, 0, 20) {
				{
					val = Integer.parseInt(Utils.getpref("fixedcakearg1", "10"));
					setcamargs("fixedcake", calcarg());
				}

				public boolean mouseup(Coord c, int button) {
					if (super.mouseup(c, button)) {
						setcamargs(curcam, calcarg());
						setcamera(curcam);
						Utils.setpref("fixedcakearg1", String.valueOf(val));
						return (true);
					}
					return (false);
				}

				private String calcarg() {
					return (String.valueOf(Math.pow(1 - (val / 20.0), 2)));
				}
			};
			addinfo("fixedcake",
					"The Borderizer",
					"The camera is fixed, relative to your character unless you touch one of the screen's edges with the mouse, in which case the camera peeks in that direction."
							+ dragcam + fscam, ctab);

			final RadioGroup cameras = new RadioGroup(tab) {
				public void changed(int btn, String lbl) {
					if (camname2type.containsKey(lbl))
						lbl = camname2type.get(lbl);
					if (!lbl.equals(curcam)) {
						if (camargs.containsKey(lbl))
							setcamargs(lbl, camargs.get(lbl));
						setcamera(lbl);
					}
					CamInfo inf = caminfomap.get(lbl);
					if (inf == null) {
						cambox.showtab(null);
						caminfo.settext("");
					} else {
						cambox.showtab(inf.args);
						caminfo.settext(String.format("$size[12]{%s}\n\n$col[200,175,150,255]{%s}", inf.name, inf.desc));
					}
				}
			};
			List<String> clist = new ArrayList<String>();
			for (String camtype : MapView.camtypes.keySet())
				clist.add(caminfomap.containsKey(camtype) ? caminfomap.get(camtype).name : camtype);
			Collections.sort(clist, camcomp);
			int y = 25;
			for (String camname : clist)
				cameras.add(camname, new Coord(10, y += 25));
			cameras.check(caminfomap.containsKey(curcam) ? caminfomap.get(curcam).name : curcam);
			(new CheckBox(new Coord(50, 270), tab, "Allow zooming with mouse wheel") {
				public void changed(boolean val) {
					Config.zoom = val;
					Config.saveOptions();
				}
			}).a = Config.zoom;
			(new CheckBox(new Coord(50, 300), tab, "Disable camera borders") {
				public void changed(boolean val) {
					Config.noborders = val;
					Config.saveOptions();
				}
			}).a = Config.noborders;
		}

		{ /* AUDIO TAB */
			tab = body.new Tab(new Coord(140, 0), 60, "Audio");

			new Label(new Coord(10, 40), tab, "Sound volume:");
			new Frame(new Coord(10, 65), new Coord(20, 206), tab);
			new Label(new Coord(210, 40), tab, "Music volume:");
			new Frame(new Coord(210, 65), new Coord(20, 206), tab);
			final Label sfxvol = new Label(new Coord(35, 69 + (int) (Config.sfxVol * 1.86)), tab, String.valueOf(100 - getsfxvol()) + " %");
			final Label musicvol = new Label(new Coord(235, 69 + (int) (Config.musicVol * 1.86)), tab, String.valueOf(100 - getsfxvol()) + " %");
			(new Scrollbar(new Coord(25, 70), 196, tab, 0, 100) {
				{
					val = 100 - Config.sfxVol;
				}

				public void changed() {
					// Audio.setvolume((100 - val) / 100.0);
					Config.sfxVol = 100 - val;
					sfxvol.c.y = 69 + (int) (val * 1.86);
					sfxvol.settext(String.valueOf(100 - val) + " %");
					Config.saveOptions();
				}

				public boolean mousewheel(Coord c, int amount) {
					val = Utils.clip(val + amount, min, max);
					changed();
					return (true);
				}
			}).changed();
			(new Scrollbar(new Coord(225, 70), 196, tab, 0, 100) {
				{
					val = 100 - Config.musicVol;
				}

				public void changed() {
					// Audio.setvolume((100 - val) / 100.0);
					Config.musicVol = 100 - val;
					Music.setVolume(Config.getMusicVolume());
					musicvol.c.y = 69 + (int) (val * 1.86);
					musicvol.settext(String.valueOf(100 - val) + " %");
					Config.saveOptions();
				}

				public boolean mousewheel(Coord c, int amount) {
					val = Utils.clip(val + amount, min, max);
					changed();
					return (true);
				}
			}).changed();
			(new CheckBox(new Coord(10, 270), tab, "Sound enabled") {
				public void changed(boolean val) {
					Config.isSoundOn = val;
				}
			}).a = Config.isSoundOn;

			(new CheckBox(new Coord(210, 270), tab, "Music enabled") {
				public void changed(boolean val) {
					Config.isMusicOn = val;
					Music.setVolume(Config.getMusicVolume());
				}
			}).a = Config.isMusicOn;
		}

		{ /* HIDE OBJECTS TAB */
			tab = body.new Tab(new Coord(210, 0), 80, "Hide Objects");

			String[][] checkboxesList = { { "Walls", "gfx/arch/walls" }, { "Gates", "gfx/arch/gates" }, { "Wooden Houses", "gfx/arch/cabin" },
					{ "Stone Mansions", "gfx/arch/inn" }, { "Plants", "gfx/terobjs/plants" }, { "Trees", "gfx/terobjs/trees" },
					{ "Stones", "gfx/terobjs/bumlings" }, { "Flavor objects", "flavobjs" }, { "Bushes", "gfx/tiles/wald" },
					{ "Thicket", "gfx/tiles/dwald" }, { "Village Idols", "gfx/terobjs/vclaim" }, { "Mine Supports", "gfx/terobjs/mining/minesupport"} };
			int y = 0;
			for (final String[] checkbox : checkboxesList) {
				CheckBox chkbox = new CheckBox(new Coord(10, y += 30), tab, checkbox[0]) {

					public void changed(boolean val) {
						if (val) {
							Config.addhide(checkbox[1]);
						} else {
							Config.remhide(checkbox[1]);
						}
						Config.saveOptions();
					}
				};
				chkbox.a = Config.hideObjectList.contains(checkbox[1]);
			}
		}

		{ /* HIGHLIGHT OPTIONS TAB */
			tab = body.new Tab(new Coord(300, 0), 80, "Highlight");
			int i = 1;
			for (final String group : Config.hlgroups.keySet()) {
				final CheckBox chkbox = new CheckBox(new Coord(20, 30 * i), tab, group) {
					public void changed(boolean val) {
						if (val) {
							Config.highlightItemList.addAll(Config.hlcgroups.get(group));
						} else {
							Config.highlightItemList.removeAll(Config.hlgroups.get(group));
						}
						Config.saveOptions();
					}
				};
				chkbox.a = Config.highlightItemList.containsAll(Config.hlcgroups.get(group));

				new IButton(new Coord(1, 30 * i + 17), tab, cfgimgu, cfgimgd) {
					private boolean v = false;

					public void click() {
						if (v) {
							return;
						}
						v = true;
						SelectorWnd wnd = new SelectorWnd(ui.root, group);
						wnd.setData(Config.hlgroups.get(group), Config.hlcgroups.get(group), new Callback() {

							@Override
							public void callback() {
								v = false;
								Config.highlightItemList.removeAll(Config.hlgroups.get(group));
								if (chkbox.a) {
									Config.highlightItemList.addAll(Config.hlcgroups.get(group));
								}
								Config.saveCurrentHighlights();
								Config.saveOptions();
							}
						});
					}

					private Text tooltip = Text.render("Config group");

					@Override
					public Object tooltip(Coord c, boolean again) {
						return checkhit(c) ? tooltip : null;
					}
				};

				i++;
			}

			CheckBox chkbox = new CheckBox(new Coord(150, 30), tab, "Don't scale minimap icons") {
				public void changed(boolean val) {
					Config.dontScaleMMIcons = val;
					Config.saveOptions();
				}
			};
			chkbox.a = Config.dontScaleMMIcons;
			chkbox = new CheckBox(new Coord(150, 60), tab, "Show view distance") {
				public void changed(boolean val) {
					Config.showViewDistance = val;
					Config.saveOptions();
				}
			};
			chkbox.a = Config.showViewDistance;
		}

		{ /* Misc. */
			tab = body.new Tab(new Coord(390, 0), 60, "Misc.");

			int y = 5;

			// --- Performance (frame rate) ---
			new Label(new Coord(300, 25), tab, "Performance");
			(new CheckBox(new Coord(300, 50), tab, "V-sync (cap to refresh)") {
				public void changed(boolean val) {
					Config.vsync = val;
					Config.saveOptions();
				}
			}).a = Config.vsync;
			new Label(new Coord(300, 90), tab, "Max FPS:");
			final Label fpsval = new Label(new Coord(375, 90), tab, "");
			final int[] fpspre = {30, 60, 90, 120, 144, 180, 240, 0}; // 0 = unlimited
			int fpsi0 = 1;
			for (int i = 0; i < fpspre.length; i++) if (fpspre[i] == Config.maxfps) fpsi0 = i;
			final int[] fpsi = { fpsi0 };
			final Runnable fpsupd = new Runnable() {
				public void run() { fpsval.settext(Config.maxfps == 0 ? "Unlimited" : String.valueOf(Config.maxfps)); }
			};
			fpsupd.run();
			new Button(new Coord(300, 112), 30, tab, "-") {
				public void click() {
					if (fpsi[0] > 0) fpsi[0]--;
					Config.maxfps = fpspre[fpsi[0]];
					Config.saveOptions();
					fpsupd.run();
				}
			};
			new Button(new Coord(340, 112), 30, tab, "+") {
				public void click() {
					if (fpsi[0] < fpspre.length - 1) fpsi[0]++;
					Config.maxfps = fpspre[fpsi[0]];
					Config.saveOptions();
					fpsupd.run();
				}
			};

			(new CheckBox(new Coord(10, y += 25), tab, "Sound alarm on") {
				public void changed(boolean val) {
					Config.alarm = val;
					Config.saveOptions();
				}
			}).a = Config.alarm;

			(new CheckBox(new Coord(25, y += 30), tab, "Unknown") {
				public void changed(boolean val) {
					Config.alarmunknown = val;
					Config.saveOptions();
				}
			}).a = Config.alarmunknown;

			(new CheckBox(new Coord(25, y += 30), tab, "Red") {
				public void changed(boolean val) {
					Config.alarmred = val;
					Config.saveOptions();
				}
			}).a = Config.alarmred;

			(new CheckBox(new Coord(10, y += 35), tab, "Auto-aggro (Criminal Acts must be ON)") {
				public void changed(boolean val) {
					Config.autoaggro = val;
					Config.saveOptions();
				}
			}).a = Config.autoaggro;

			(new CheckBox(new Coord(25, y += 30), tab, "Unknown") {
				public void changed(boolean val) {
					Config.aggrounknown = val;
					Config.saveOptions();
				}
			}).a = Config.aggrounknown;

			(new CheckBox(new Coord(25, y += 30), tab, "Red") {
				public void changed(boolean val) {
					Config.aggrored = val;
					Config.saveOptions();
				}
			}).a = Config.aggrored;

			(new CheckBox(new Coord(10, y += 35), tab, "Toggle Tracking on login") {
				public void changed(boolean val) {
					Config.tracking = val;
					Config.saveOptions();
				}
			}).a = Config.tracking;

			(new CheckBox(new Coord(10, y += 35), tab, "Toggle Criminal Acts on login") {
				public void changed(boolean val) {
					Config.crime = val;
					Config.saveOptions();
				}
			}).a = Config.crime;

			(new CheckBox(new Coord(10, y += 35), tab, "Show objects' health") {
				public void changed(boolean val) {
					Config.gobHealth = val;
					Config.saveOptions();
				}
			}).a = Config.gobHealth;

			(new CheckBox(new Coord(10, y += 35), tab, "Show hitboxes for boats") {
				public void changed(boolean val) {
					Config.boatHitbox = val;
					Config.saveOptions();
				}
			}).a = Config.boatHitbox;
		}

		{ /* EXTRA (Part 2 / LionClient features) TAB */
			tab = body.new Tab(new Coord(450, 0), 60, "Extra");
			int y = 5;

			new Label(new Coord(10, y += 20), tab, "Input");
			(new CheckBox(new Coord(10, y += 25), tab, "WASD movement (walk with keys)") {
				public void changed(boolean val) {
					Config.wasdMovement = val;
					if (!val && (ui != null) && (ui.sessionCtx != null))
						ui.sessionCtx.clearTransientInput();
					Config.saveOptions();
				}
			}).a = Config.wasdMovement;
			(new CheckBox(new Coord(20, y += 25), tab, "WASD: camera-relative (else map-north)") {
				public void changed(boolean val) { Config.wasdCameraRelative = val; Config.saveOptions(); }
			}).a = Config.wasdCameraRelative;

			(new CheckBox(new Coord(10, y += 25), tab, "Show QWERTY toolbar") {
				public void changed(boolean val) {
					Config.qwertyToolbar = val;
					if ((ui != null) && (ui.mnu != null) && (ui.mnu.qwertybar != null))
						ui.mnu.qwertybar.visible = val;
					Config.saveOptions();
				}
			}).a = Config.qwertyToolbar;

			(new CheckBox(new Coord(10, y += 25), tab, "Assign-to-tile (snap clicks to tile centre)") {
				public void changed(boolean val) {
					Config.assignToTile = val;
					Config.saveOptions();
				}
			}).a = Config.assignToTile;

			new Label(new Coord(10, y += 40), tab, "Awareness");
			(new CheckBox(new Coord(10, y += 25), tab, "Show overview (nearby players)") {
				public void changed(boolean val) {
					Config.overview = val;
					if ((ui != null) && (ui.mnu != null) && (ui.mnu.overview != null))
						ui.mnu.overview.visible = val;
					Config.saveOptions();
				}
			}).a = Config.overview;
			(new CheckBox(new Coord(20, y += 25), tab, "Hostile only") {
				public void changed(boolean val) {
					Config.overviewHostileOnly = val;
					Config.saveOptions();
				}
			}).a = Config.overviewHostileOnly;
			(new CheckBox(new Coord(20, y += 25), tab, "Show unknown players") {
				public void changed(boolean val) {
					Config.overviewShowUnknown = val;
					Config.saveOptions();
				}
			}).a = Config.overviewShowUnknown;

			new Label(new Coord(10, y += 40), tab, "Chat");
			(new CheckBox(new Coord(10, y += 25), tab, "Log chat to files") {
				public void changed(boolean val) {
					Config.chatLogger = val;
					Config.saveOptions();
				}
			}).a = Config.chatLogger;

			new Label(new Coord(10, 320), tab, "Alerts");
			(new CheckBox(new Coord(10, 345), tab, "Aggro (combat engaged)") {
				public void changed(boolean val) { Config.alertAggro = val; Config.saveOptions(); }
			}).a = Config.alertAggro;
			(new CheckBox(new Coord(10, 370), tab, "Remember alerted ids (no repeat)") {
				public void changed(boolean val) { Config.soundMemo = val; Config.saveOptions(); }
			}).a = Config.soundMemo;
			new Label(new Coord(10, 398), tab, "Alert volume:");
			final Label avol = new Label(new Coord(115, 398), tab, Config.alertVol + "%");
			new Button(new Coord(150, 396), 25, tab, "-") {
				public void click() {
					Config.alertVol = Math.max(0, Config.alertVol - 10);
					avol.settext(Config.alertVol + "%");
					Config.saveOptions();
				}
			};
			new Button(new Coord(182, 396), 25, tab, "+") {
				public void click() {
					Config.alertVol = Math.min(100, Config.alertVol + 10);
					avol.settext(Config.alertVol + "%");
					Config.saveOptions();
				}
			};

			new Label(new Coord(10, 430), tab, "Scripts");
			(new CheckBox(new Coord(10, 455), tab, "Show script browser") {
				public void changed(boolean val) {
					Config.scriptBrowser = val;
					if ((ui != null) && (ui.mnu != null) && (ui.mnu.scriptwnd != null))
						ui.mnu.scriptwnd.visible = val;
					Config.saveOptions();
				}
			}).a = Config.scriptBrowser;

			new Label(new Coord(280, 25), tab, "Overlays");
			(new CheckBox(new Coord(280, 50), tab, "Party offscreen arrows") {
				public void changed(boolean val) {
					Config.partyOffscreenArrows = val;
					Config.saveOptions();
				}
			}).a = Config.partyOffscreenArrows;

			new Label(new Coord(280, 90), tab, "Developer");
			(new CheckBox(new Coord(280, 115), tab, "Debug hover overlay") {
				public void changed(boolean val) {
					Config.debugHoverOverlay = val;
					Config.saveOptions();
				}
			}).a = Config.debugHoverOverlay;

			new Label(new Coord(280, 155), tab, "Beast / forage alerts");
			(new CheckBox(new Coord(280, 180), tab, "Troll") {
				public void changed(boolean val) { Config.alertTroll = val; Config.saveOptions(); }
			}).a = Config.alertTroll;
			(new CheckBox(new Coord(280, 205), tab, "Bear") {
				public void changed(boolean val) { Config.alertBear = val; Config.saveOptions(); }
			}).a = Config.alertBear;
			(new CheckBox(new Coord(280, 230), tab, "Ram") {
				public void changed(boolean val) { Config.alertRam = val; Config.saveOptions(); }
			}).a = Config.alertRam;
			(new CheckBox(new Coord(390, 180), tab, "Bluebell") {
				public void changed(boolean val) { Config.alertBluebell = val; Config.saveOptions(); }
			}).a = Config.alertBluebell;
			(new CheckBox(new Coord(390, 205), tab, "Flotsam") {
				public void changed(boolean val) { Config.alertFlotsam = val; Config.saveOptions(); }
			}).a = Config.alertFlotsam;
			(new CheckBox(new Coord(390, 230), tab, "Pearl") {
				public void changed(boolean val) { Config.alertPearl = val; Config.saveOptions(); }
			}).a = Config.alertPearl;
			new Button(new Coord(280, 258), 60, tab, "Test") {
				public void click() {
					if ((ui != null) && (ui.sessionCtx != null))
						ui.sessionCtx.alerts().test();
				}
			};
			new Button(new Coord(350, 258), 100, tab, "Clear seen") {
				public void click() {
					if ((ui != null) && (ui.sessionCtx != null))
						ui.sessionCtx.alerts().clearSeen();
				}
			};

			new Label(new Coord(280, 290), tab, "Combat");
			(new CheckBox(new Coord(280, 315), tab, "Target cross") {
				public void changed(boolean val) { Config.combatCross = val; Config.saveOptions(); }
			}).a = Config.combatCross;
			(new CheckBox(new Coord(280, 340), tab, "Target halo") {
				public void changed(boolean val) { Config.combatHalo = val; Config.saveOptions(); }
			}).a = Config.combatHalo;
			(new CheckBox(new Coord(280, 365), tab, "Combat info (off/def/bal/ip)") {
				public void changed(boolean val) { Config.combatInfo = val; Config.saveOptions(); }
			}).a = Config.combatInfo;
			(new CheckBox(new Coord(280, 390), tab, "Target marker") {
				public void changed(boolean val) { Config.combatSword = val; Config.saveOptions(); }
			}).a = Config.combatSword;
			(new CheckBox(new Coord(280, 415), tab, "No walk on empty-click in combat") {
				public void changed(boolean val) { Config.disableMouseActions = val; Config.saveOptions(); }
			}).a = Config.disableMouseActions;
			(new CheckBox(new Coord(280, 440), tab, "Drink flask on target swap") {
				public void changed(boolean val) { Config.targetSwapDrink = val; Config.saveOptions(); }
			}).a = Config.targetSwapDrink;
			(new CheckBox(new Coord(280, 465), tab, "Single-tap attack (else double-tap)") {
				public void changed(boolean val) { Config.singleAttack = val; Config.saveOptions(); }
			}).a = Config.singleAttack;
			(new CheckBox(new Coord(280, 490), tab, "Targeting broadcast (party lines)") {
				public void changed(boolean val) { Config.targetingBroadcast = val; Config.saveOptions(); }
			}).a = Config.targetingBroadcast;
			(new CheckBox(new Coord(280, 515), tab, "Tracking broadcast") {
				public void changed(boolean val) { Config.trackingBroadcast = val; Config.saveOptions(); }
			}).a = Config.trackingBroadcast;
		}

		frame = new Frame(new Coord(-10, 20), new Coord(550, 430), this);
		String last = Utils.getpref("optwndtab", "");
		for (Tabs.Tab t : body.tabs) {
			if (t.btn.text.text.equals(last))
				body.showtab(t);
		}

		fitWindow();
	}

	// --- auto-fit to content + resize with a minimum ------------------------
	private static Coord cmax(Coord a, Coord b) {
		return new Coord(Math.max(a.x, b.x), Math.max(a.y, b.y));
	}

	// Bottom-right extent of a widget's entire subtree, in that widget's own space.
	private static Coord extent(Widget w) {
		Coord m = new Coord(0, 0);
		for (Widget ch = w.child; ch != null; ch = ch.next) {
			m = cmax(m, ch.c.add(ch.sz));
			m = cmax(m, extent(ch).add(ch.c));
		}
		return m;
	}

	// Size the window to the largest tab so every option is visible, and remember
	// that size as the minimum it can be resized down to.
	private void fitWindow() {
		Coord need = new Coord(0, 0);
		for (Tabs.Tab t : body.tabs)
			need = cmax(need, extent(t));
		for (Widget w = child; w != null; w = w.next) {
			if (w == cbtn || w == fbtn || w == frame || w instanceof Tabs.Tab)
				continue;
			need = cmax(need, w.c.add(w.sz));   // tab-selector buttons, etc.
		}
		mincont = need.add(8, 8);               // a little breathing room
		applyCont(mincont);
	}

	private void applyCont(Coord cs) {
		curcont = cs;
		for (Tabs.Tab t : body.tabs)
			t.sz = cs;
		if (frame != null)
			frame.sz = new Coord(cs.x + 20, cs.y - 15);
		pack();
	}

	public void draw(GOut g) {
		super.draw(g);
		if (!folded)
			g.image(gripimg, sz.sub(gripsz));
	}

	public boolean mousedown(Coord c, int button) {
		if (!folded && button == 1 && c.isect(sz.sub(gripsz), gripsz)) {
			parent.setfocus(this);
			raise();
			rsm = true;
			rzoff = c;
			ui.grabmouse(this);
			return (true);
		}
		return (super.mousedown(c, button));
	}

	public void mousemove(Coord c) {
		if (rsm) {
			curcont = cmax(mincont, curcont.add(c.sub(rzoff)));
			rzoff = c;
			applyCont(curcont);
		} else {
			super.mousemove(c);
		}
	}

	public boolean mouseup(Coord c, int button) {
		if (rsm) {
			rsm = false;
			ui.grabmouse(null);
			return (true);
		}
		return (super.mouseup(c, button));
	}

	private void setcamera(String camtype) {
		curcam = camtype;
		Utils.setpref("defcam", curcam);
		String[] args = camargs.get(curcam);
		if (args == null)
			args = new String[0];

		MapView mv = ui.mainview;
		if (mv != null) {
			if (curcam.equals("clicktgt"))
				mv.cam = new MapView.OrigCam2(args);
			else if (curcam.equals("fixedcake"))
				mv.cam = new MapView.FixedCakeCam(args);
			else {
				try {
					mv.cam = MapView.camtypes.get(curcam).newInstance();
				} catch (InstantiationException e) {
				} catch (IllegalAccessException e) {
				}
			}
		}
	}

	private void setcamargs(String camtype, String... args) {
		camargs.put(camtype, args);
		if (args.length > 0 && curcam.equals(camtype))
			Utils.setprefb("camargs", Utils.serialize(args));
	}

	private int getsfxvol() {
		return ((int) (100 - Double.parseDouble(Utils.getpref("sfxvol", "1.0")) * 100));
	}

	private void addinfo(String camtype, String title, String text, Tabs.Tab args) {
		caminfomap.put(camtype, new CamInfo(title, text, args));
		camname2type.put(title, camtype);
	}

	public void wdgmsg(Widget sender, String msg, Object... args) {
		if ((sender == cbtn) || (sender == fbtn))
			super.wdgmsg(sender, msg, args);
	}

	public class Frame extends Widget {
		private IBox box;

		public Frame(Coord c, Coord sz, Widget parent) {
			super(c, sz, parent);
			box = new IBox("gfx/hud", "tl", "tr", "bl", "br", "extvl", "extvr", "extht", "exthb");
		}

		public void draw(GOut og) {
			super.draw(og);
			GOut g = og.reclip(Coord.z, sz);
			g.chcolor(150, 200, 125, 255);
			box.draw(g, Coord.z, sz);
		}
	}
}
