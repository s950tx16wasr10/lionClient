/*
 *  This file is part of the Anemone Haven & Hearth client.
 *
 *  Modern desktop browser integration replacing the deprecated JNLP/Web Start
 *  BasicService. Opens URLs via java.awt.Desktop and falls back to logging the
 *  URL to the console when no desktop browser is available (e.g. headless).
 */

package haven;

import java.awt.Desktop;
import java.net.URL;

public class DesktopBrowser extends WebBrowser {
	public void show(URL url) {
		try {
			if (Desktop.isDesktopSupported()) {
				Desktop d = Desktop.getDesktop();
				if (d.isSupported(Desktop.Action.BROWSE)) {
					d.browse(url.toURI());
					return;
				}
			}
		} catch (Exception e) {
			/* fall through to console fallback */
		}
		System.out.println("Open this URL in your browser: " + url);
	}

	public static DesktopBrowser create() {
		return (new DesktopBrowser());
	}
}
