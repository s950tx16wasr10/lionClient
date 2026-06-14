package lionclient;

import java.io.File;
import java.net.URL;

/**
 * Cross-platform launcher for lionClient.
 *
 * <p>It sets the Java2D / AWT system properties that must be in place <em>before</em>
 * AWT initialises (these cannot be expressed in a jar manifest), points the client at
 * its bundled resources, defaults the server to the Legacy world, then hands off to the
 * game client.</p>
 *
 * <p>The required {@code --add-opens} and {@code --enable-native-access} options are
 * declared in this jar's manifest ({@code Add-Opens} / {@code Enable-Native-Access}),
 * so a plain {@code java -jar lionclient-launcher.jar} works on JDK&nbsp;21+ without any
 * extra command-line flags.</p>
 */
public final class Launcher {
    private static final String DEFAULT_SERVER = "legacy.havenandhearth.com";

    private Launcher() {}

    public static void main(String[] args) throws Exception {
        // Must be set before any AWT/Java2D class loads; not expressible in the manifest.
        setIfAbsent("sun.java2d.opengl", "false");
        setIfAbsent("sun.java2d.pmoffscreen", "false");
        setIfAbsent("sun.awt.noerasebackground", "true");

        // Point the client at the resources shipped next to this jar (if present).
        File dir = installDir();
        if (dir != null && System.getProperty("haven.resdir") == null) {
            File res = new File(dir, "res");
            if (res.isDirectory())
                System.setProperty("haven.resdir", res.getAbsolutePath());
        }

        // Default to the Legacy server when no host is supplied on the command line.
        String[] forward = (args.length == 0) ? new String[] { DEFAULT_SERVER } : args;
        haven.MaidFrame.main(forward);
    }

    private static void setIfAbsent(String key, String val) {
        if (System.getProperty(key) == null)
            System.setProperty(key, val);
    }

    /** Directory that contains this launcher jar, or {@code null} if undeterminable. */
    private static File installDir() {
        try {
            URL loc = Launcher.class.getProtectionDomain().getCodeSource().getLocation();
            File f = new File(loc.toURI());
            return f.isFile() ? f.getParentFile() : f;
        } catch (Exception e) {
            return null;
        }
    }
}
