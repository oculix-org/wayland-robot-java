package org.oculix.wayland.robot;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * {@link WaylandRobot} for KDE Plasma 6 on Wayland, with no consent dialog: the counterpart
 * of {@link MutterRobot} on GNOME and {@link CosmicRobot} on COSMIC.
 *
 * <p>KWin offers screen capture and input to the programs it trusts: executables listed in a
 * {@code .desktop} file with the KWin permissions. This robot drives one of them, the
 * <a href="https://github.com/SamuelCGilbert/kwin-input">kwin-input</a> helper by
 * SamuelCGilbert, kept running and fed one command per line. The helper uses KWin's
 * ScreenShot2 D-Bus API for captures, {@code org_kde_kwin_fake_input} for mouse and keyboard
 * and KWin scripting for the pointer position. It is a separate program under its own
 * licence (GPL-3.0-or-later), run as a process: none of its code is compiled into this
 * library. The published jar carries one release of it (the two packages, the source, the
 * licence, the checksums) so that {@link Setup} can hand them to the user, who decides
 * whether to install it. That release is his 1.0.0 with one change, built by this project
 * from his source: see {@link #HELPER_VERSION}.
 *
 * <p>Windows are listed and brought to the front by the helper too. Closing, minimizing,
 * maximizing and restoring a window, for which it has no command, go through KWin scripts
 * this library runs itself; the clipboard goes through the Wayland data control protocol.
 *
 * <p>Coordinates are those of {@code java.awt.Robot} under XWayland (X11 coordinates), which
 * are KWin's logical coordinates multiplied by the XWayland scale.
 *
 * <p>This class is adapted from {@code KWinWayland.java}, written by SamuelCGilbert for his
 * fork of OculiX (branch {@code wayland}, MIT licence): the way the helper is run, the scale
 * measure, the capture and the key table are his.
 */
public final class KdeRobot implements WaylandRobot {

    /** System property giving the path of the kwin-input helper. */
    public static final String HELPER_PROPERTY = "wayland.robot.kwin-input";

    /** Environment variable giving the path of the kwin-input helper. */
    public static final String HELPER_ENV = "WAYLAND_ROBOT_KWIN_INPUT";

    private static final Map<Integer, Integer> KEYSYMS = new HashMap<>();

    static {
        for (int c = KeyEvent.VK_A; c <= KeyEvent.VK_Z; c++) {
            KEYSYMS.put(c, (int) Character.toLowerCase((char) c));
        }
        for (int c = KeyEvent.VK_0; c <= KeyEvent.VK_9; c++) {
            KEYSYMS.put(c, c);
        }
        for (int i = 0; i < 12; i++) {
            KEYSYMS.put(KeyEvent.VK_F1 + i, 0xffbe + i);
            KEYSYMS.put(KeyEvent.VK_F13 + i, 0xffca + i);
        }
        for (int i = 0; i <= 9; i++) {
            KEYSYMS.put(KeyEvent.VK_NUMPAD0 + i, 0xffb0 + i);
        }
        int[][] map = {
            {KeyEvent.VK_ENTER, 0xff0d}, {KeyEvent.VK_BACK_SPACE, 0xff08}, {KeyEvent.VK_TAB, 0xff09},
            {KeyEvent.VK_CANCEL, 0xff69}, {KeyEvent.VK_CLEAR, 0xff0b}, {KeyEvent.VK_SHIFT, 0xffe1},
            {KeyEvent.VK_CONTROL, 0xffe3}, {KeyEvent.VK_ALT, 0xffe9}, {KeyEvent.VK_PAUSE, 0xff13},
            {KeyEvent.VK_CAPS_LOCK, 0xffe5}, {KeyEvent.VK_ESCAPE, 0xff1b}, {KeyEvent.VK_SPACE, 0x20},
            {KeyEvent.VK_PAGE_UP, 0xff55}, {KeyEvent.VK_PAGE_DOWN, 0xff56}, {KeyEvent.VK_END, 0xff57},
            {KeyEvent.VK_HOME, 0xff50}, {KeyEvent.VK_LEFT, 0xff51}, {KeyEvent.VK_UP, 0xff52},
            {KeyEvent.VK_RIGHT, 0xff53}, {KeyEvent.VK_DOWN, 0xff54}, {KeyEvent.VK_COMMA, 0x2c},
            {KeyEvent.VK_MINUS, 0x2d}, {KeyEvent.VK_PERIOD, 0x2e}, {KeyEvent.VK_SLASH, 0x2f},
            {KeyEvent.VK_SEMICOLON, 0x3b}, {KeyEvent.VK_EQUALS, 0x3d}, {KeyEvent.VK_OPEN_BRACKET, 0x5b},
            {KeyEvent.VK_BACK_SLASH, 0x5c}, {KeyEvent.VK_CLOSE_BRACKET, 0x5d}, {KeyEvent.VK_MULTIPLY, 0xffaa},
            {KeyEvent.VK_ADD, 0xffab}, {KeyEvent.VK_SEPARATOR, 0xffac}, {KeyEvent.VK_SUBTRACT, 0xffad},
            {KeyEvent.VK_DECIMAL, 0xffae}, {KeyEvent.VK_DIVIDE, 0xffaf}, {KeyEvent.VK_DELETE, 0xffff},
            {KeyEvent.VK_NUM_LOCK, 0xff7f}, {KeyEvent.VK_SCROLL_LOCK, 0xff14}, {KeyEvent.VK_PRINTSCREEN, 0xff61},
            {KeyEvent.VK_INSERT, 0xff63}, {KeyEvent.VK_HELP, 0xff6a}, {KeyEvent.VK_META, 0xffe7},
            {KeyEvent.VK_BACK_QUOTE, 0x60}, {KeyEvent.VK_QUOTE, 0x27}, {KeyEvent.VK_WINDOWS, 0xffeb},
            {KeyEvent.VK_CONTEXT_MENU, 0xff67}, {KeyEvent.VK_ALT_GRAPH, 0xfe03},
            {KeyEvent.VK_KP_UP, 0xff97}, {KeyEvent.VK_KP_DOWN, 0xff99}, {KeyEvent.VK_KP_LEFT, 0xff96},
            {KeyEvent.VK_KP_RIGHT, 0xff98}, {KeyEvent.VK_AMPERSAND, 0x26}, {KeyEvent.VK_ASTERISK, 0x2a},
            {KeyEvent.VK_QUOTEDBL, 0x22}, {KeyEvent.VK_LESS, 0x3c}, {KeyEvent.VK_GREATER, 0x3e},
            {KeyEvent.VK_BRACELEFT, 0x7b}, {KeyEvent.VK_BRACERIGHT, 0x7d}, {KeyEvent.VK_AT, 0x40},
            {KeyEvent.VK_COLON, 0x3a}, {KeyEvent.VK_CIRCUMFLEX, 0x5e}, {KeyEvent.VK_DOLLAR, 0x24},
            {KeyEvent.VK_EURO_SIGN, 0x20ac}, {KeyEvent.VK_EXCLAMATION_MARK, 0x21},
            {KeyEvent.VK_INVERTED_EXCLAMATION_MARK, 0xa1}, {KeyEvent.VK_LEFT_PARENTHESIS, 0x28},
            {KeyEvent.VK_NUMBER_SIGN, 0x23}, {KeyEvent.VK_PLUS, 0x2b}, {KeyEvent.VK_RIGHT_PARENTHESIS, 0x29},
            {KeyEvent.VK_UNDERSCORE, 0x5f},
        };
        for (int[] entry : map) {
            KEYSYMS.put(entry[0], entry[1]);
        }
    }

    /**
     * How long one command may stay unanswered. Every command is answered at once;
     * past this the helper is stopped, which ends the blocked read, and the command
     * is tried once more on a fresh helper.
     */
    private static final long REPLY_TIMEOUT_MS = 30_000;

    private final Object lock = new Object();
    private final java.util.Timer watchdog = new java.util.Timer("kwin-input-watchdog", true);
    private final String helperPath;
    private final File kwinrc = new File(configHome(), "kwinrc");
    private Process helper;
    private Writer helperIn;
    private BufferedReader helperOut;
    private double xwaylandScale = 1;
    private long scaleChecked;
    private boolean closed;

    /** A KWin window id, as kwin-input prints it: a UUID between braces. */
    private static final Pattern KWIN_ID = Pattern.compile("[0-9A-Fa-f{}-]+");

    /** Lists the ids of the maximized windows; 3 is KWin's MaximizeFull. */
    private static final String MAXIMIZED_SCRIPT =
            "var maximized = [], all = workspace.windowList();\n"
            + "for (var i = 0; i < all.length; i++) {\n"
            + "    if (Number(all[i].maximizeMode) === 3) { maximized.push(String(all[i].internalId)); }\n"
            + "}\n"
            + "reply(maximized.join(' '));\n";

    // What a script does to the window it found, called "target".
    private static final String CLOSE = "target.closeWindow();";
    private static final String MINIMIZE = "target.minimized = true;";
    private static final String MAXIMIZE =
            "target.minimized = false; target.setMaximize(true, true); workspace.activeWindow = target;";
    /** As on GNOME: a minimized window comes back as it was, otherwise a maximized one returns to its normal size. */
    private static final String RESTORE =
            "if (target.minimized) { target.minimized = false; } else { target.setMaximize(false, false); }"
            + " workspace.activeWindow = target;";

    /**
     * KWin's window ids are UUIDs and {@link WaylandRobot} speaks of windows by number: the
     * numbers are this robot's own count, kept for as long as the window is listed.
     */
    private final Map<String, Long> windowIds = new LinkedHashMap<>();
    private long nextWindowId = 1;
    /** Opened on the first call that needs a script, closed with the robot. */
    private KWinScripts scripts;
    private final WaylandClipboard clipboard = new WaylandClipboard();

    /**
     * Starts the helper.
     *
     * @throws WaylandRobotException if kwin-input is not installed, or does not answer
     */
    public KdeRobot() {
        helperPath = findHelper();
        if (helperPath == null) {
            watchdog.cancel();
            throw new WaylandRobotException("kwin-input is not installed: screen capture and input"
                    + " only reach X11 windows on KDE Plasma Wayland without it");
        }
        try {
            command("outputs");
        } catch (RuntimeException e) {
            // A helper that started but answered an error must not outlive the failed robot.
            close();
            throw e;
        }
    }

    /**
     * Looks for the kwin-input helper: {@link #HELPER_PROPERTY}, {@link #HELPER_ENV}, the user's
     * {@code ~/.local/opt}, then {@code /usr/local/bin} and {@code /usr/bin}.
     *
     * @return its path, or null when it is not installed
     */
    public static String findHelper() {
        String[] candidates = {
            System.getProperty(HELPER_PROPERTY),
            System.getenv(HELPER_ENV),
            System.getProperty("user.home") + "/.local/opt/kwin-input/bin/kwin-input",
            "/usr/local/bin/kwin-input",
            "/usr/bin/kwin-input",
        };
        for (String candidate : candidates) {
            if (candidate != null && new File(candidate).canExecute()) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Tells whether the kwin-input helper is installed.
     *
     * @return true if {@link #findHelper()} finds it
     */
    public static boolean isAvailable() {
        return findHelper() != null;
    }

    /**
     * The kwin-input release this library was tried with: the author's 1.0.0 with one change,
     * which makes shortcuts work on KWin 6.6 and older. The patches are in the
     * {@code kwin-input} directory of this project and {@code kwin-input-release.yml}
     * builds the packages. Same value in publish-maven-central.yml.
     */
    public static final String HELPER_VERSION = "1.0.0+oculix1";

    /** Where that release is published, with the source. */
    public static final String HELPER_RELEASE_URL =
            "https://github.com/oculix-org/wayland-robot-java/releases/tag/kwin-input-" + HELPER_VERSION;

    /** The package for Ubuntu 24.04 or newer, KDE neon and Debian 13 (x86-64). */
    static final String DEB = "kwin-input_" + HELPER_VERSION + "_amd64.deb";

    /** The package for Fedora 43 or newer (x86-64). */
    static final String RPM = "kwin-input-" + HELPER_VERSION + "-1.fc43.x86_64.rpm";

    /** The corresponding source. */
    static final String SOURCE = "kwin-input-" + HELPER_VERSION + "-source.tar.gz";

    /** Every file of the release, as the published jar carries them. */
    static final String[] HELPER_FILES = {
        DEB, RPM, SOURCE, "kwin-input-" + HELPER_VERSION + "-LICENSE.txt", "SHA256SUMS",
    };

    private static final String BUNDLE = "/META-INF/wayland-robot-java/kwin-input/";

    /**
     * Tells whether this jar carries the kwin-input release. A jar built from the sources
     * alone does not: the files are added when the library is published.
     *
     * @return true if the files are in the jar
     */
    public static boolean hasHelperPackages() {
        return KdeRobot.class.getResource(BUNDLE + "SHA256SUMS") != null;
    }

    /**
     * The directory {@link Setup} copies the kwin-input release into:
     * {@code wayland-robot-java/kwin-input-<version>} under the user's cache directory.
     *
     * @return the directory, which may not exist yet
     */
    public static Path helperPackagesDir() {
        String cache = System.getenv("XDG_CACHE_HOME");
        Path base = cache != null && !cache.isEmpty()
                ? Path.of(cache)
                : Path.of(System.getProperty("user.home"), ".cache");
        return base.resolve("wayland-robot-java").resolve("kwin-input-" + HELPER_VERSION);
    }

    /**
     * Copies the kwin-input release out of the jar, unchanged: the two packages, the source,
     * the licence and the checksums. Nothing is installed.
     *
     * @param dir the directory to write into, created if needed
     * @return {@code dir}
     * @throws WaylandRobotException if this jar does not carry the files, or they cannot be written
     */
    public static Path extractHelperPackages(Path dir) {
        try {
            Files.createDirectories(dir);
            for (String name : HELPER_FILES) {
                try (InputStream in = KdeRobot.class.getResourceAsStream(BUNDLE + name)) {
                    if (in == null) {
                        throw new WaylandRobotException("This jar does not carry " + name
                                + "; get it from " + HELPER_RELEASE_URL);
                    }
                    Files.copy(in, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return dir;
        } catch (IOException e) {
            throw new WaylandRobotException("Cannot write the kwin-input release to " + dir
                    + ": " + e.getMessage(), e);
        }
    }

    /**
     * The package of the kwin-input release that fits a system.
     *
     * @param arch the value of {@code os.arch}
     * @param apt whether the system installs with apt
     * @param dnf whether the system installs with dnf
     * @return {@link #DEB}, {@link #RPM}, or null when no package fits (another
     *     architecture, or neither package manager)
     */
    static String helperPackage(String arch, boolean apt, boolean dnf) {
        if (!"amd64".equals(arch) && !"x86_64".equals(arch)) {
            return null;
        }
        return apt ? DEB : dnf ? RPM : null;
    }

    /**
     * The command that installs the kwin-input package fitting this system, answering yes
     * to the package manager, without the part that obtains the administrator rights
     * ({@code sudo}, {@code pkexec}): the caller decides how to ask for them, and whether to.
     *
     * @param dir the directory {@link #extractHelperPackages(Path)} copied the release into
     * @return the command and its arguments, or null when no package fits this system
     */
    public static List<String> helperInstallCommand(Path dir) {
        boolean apt = new File("/usr/bin/apt-get").canExecute();
        boolean dnf = new File("/usr/bin/dnf").canExecute();
        String name = helperPackage(System.getProperty("os.arch"), apt, dnf);
        if (name == null) {
            return null;
        }
        return List.of(DEB.equals(name) ? "apt-get" : "dnf", "install", "-y", dir.resolve(name).toString());
    }

    private static String configHome() {
        String dir = System.getenv("XDG_CONFIG_HOME");
        return dir != null && !dir.isEmpty() ? dir : System.getProperty("user.home") + "/.config";
    }

    /** Runs one kwin-input command and returns the data after "ok". */
    private String command(String... args) {
        StringBuilder line = new StringBuilder();
        for (String arg : args) {
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append('"').append(arg.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        synchronized (lock) {
            if (closed) {
                throw new WaylandRobotException("KdeRobot is closed");
            }
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    if (helper == null || !helper.isAlive()) {
                        ProcessBuilder builder = new ProcessBuilder(helperPath, "--delay", "0", "-");
                        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
                        helper = builder.start();
                        helperIn = new OutputStreamWriter(helper.getOutputStream(), StandardCharsets.UTF_8);
                        helperOut = new BufferedReader(new InputStreamReader(helper.getInputStream(), StandardCharsets.UTF_8));
                    }
                    helperIn.write(line.append('\n').toString());
                    helperIn.flush();
                    Process asked = helper;
                    java.util.concurrent.atomic.AtomicBoolean timedOut = new java.util.concurrent.atomic.AtomicBoolean();
                    java.util.TimerTask stop = new java.util.TimerTask() {
                        @Override
                        public void run() {
                            timedOut.set(true);
                            asked.destroyForcibly();
                        }
                    };
                    watchdog.schedule(stop, REPLY_TIMEOUT_MS);
                    String reply;
                    try {
                        reply = helperOut.readLine();
                    } finally {
                        stop.cancel();
                    }
                    if (reply == null) {
                        throw new IOException(timedOut.get()
                                ? "kwin-input did not answer within " + REPLY_TIMEOUT_MS / 1000 + " s"
                                : "kwin-input exited");
                    }
                    if (reply.equals("ok")) {
                        return "";
                    }
                    if (reply.startsWith("ok ")) {
                        return reply.substring(3);
                    }
                    throw new WaylandRobotException("kwin-input " + String.join(" ", args) + ": " + reply);
                } catch (IOException e) {
                    if (helper != null) {
                        // Gone or deaf: without this its pipes and its process entry stay with the JVM.
                        helper.destroy();
                    }
                    helper = null;
                    line.setLength(line.length() - 1);
                    if (attempt == 1) {
                        throw new WaylandRobotException("kwin-input failed: " + e.getMessage(), e);
                    }
                }
            }
        }
        return "";
    }

    /**
     * XWayland scale: X11 coordinates / KWin logical coordinates. Measured by comparing the X11
     * screen size with KWin's output layout (rechecked every couple of seconds, the user may
     * change the display scale), falls back to [Xwayland] Scale in kwinrc.
     *
     * @return the scale, 1 when X11 and KWin agree
     */
    public double xwaylandScale() {
        synchronized (lock) {
            long now = System.currentTimeMillis();
            if (now - scaleChecked > 2000) {
                scaleChecked = now;
                double measured = measureScale();
                xwaylandScale = measured > 0 ? measured : readXwaylandScale();
            }
            return xwaylandScale;
        }
    }

    private double measureScale() {
        try {
            Rectangle x11 = new Rectangle();
            for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                x11 = x11.union(device.getDefaultConfiguration().getBounds());
            }
            Rectangle logical = new Rectangle();
            for (Rectangle output : outputRectangles(command("outputs"))) {
                logical = logical.union(output);
            }
            if (logical.width > 0 && x11.width > 0) {
                return x11.width / (double) logical.width;
            }
        } catch (RuntimeException e) {
            // fall back to kwinrc
        }
        return -1;
    }

    /**
     * Reads kwin-input's answer to {@code outputs}: one record per screen, separated by
     * semicolons, with the fields name, x, y, width, height and scale separated by spaces,
     * in KWin's logical coordinates and in KWin's order.
     *
     * @param reply the helper's answer
     * @return the position and size of each screen, in logical coordinates
     * @throws NumberFormatException if a position or a size is not a number
     */
    static List<Rectangle> outputRectangles(String reply) {
        List<Rectangle> outputs = new ArrayList<>();
        for (String output : reply.split(";")) {
            String[] f = output.trim().split(" ");
            if (f.length >= 5) {
                outputs.add(new Rectangle((int) Double.parseDouble(f[1]), (int) Double.parseDouble(f[2]),
                        (int) Double.parseDouble(f[3]), (int) Double.parseDouble(f[4])));
            }
        }
        return outputs;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The screens come in KWin's order, which names no primary one, in X11 coordinates:
     * the unit of captures and of the pointer.
     *
     * @throws WaylandRobotException if kwin-input does not answer, or lists a screen with a
     *     field that is not a number
     */
    @Override
    public List<Rectangle> screens() {
        double s = xwaylandScale();
        List<Rectangle> screens = new ArrayList<>();
        try {
            for (Rectangle output : outputRectangles(command("outputs"))) {
                screens.add(toX11(output.x, output.y, output.width, output.height, s));
            }
        } catch (NumberFormatException e) {
            throw new WaylandRobotException("kwin-input listed a screen with a field that is not a number", e);
        }
        return screens;
    }

    private double readXwaylandScale() {
        try {
            List<String> lines = Files.readAllLines(kwinrc.toPath(), StandardCharsets.UTF_8);
            boolean inGroup = false;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("[")) {
                    inGroup = trimmed.equals("[Xwayland]");
                } else if (inGroup && trimmed.startsWith("Scale=")) {
                    double value = Double.parseDouble(trimmed.substring(6));
                    return value > 0 ? value : 1;
                }
            }
        } catch (IOException | NumberFormatException e) {
            // default
        }
        return 1;
    }

    /**
     * {@inheritDoc}
     *
     * <p>The area is in X11 coordinates and the image has the size of the area.
     */
    @Override
    public BufferedImage createScreenCapture(Rectangle rect) {
        double s = xwaylandScale();
        // Whole logical pixels around the area, cropped exactly afterwards
        int lx = (int) Math.floor(rect.x / s);
        int ly = (int) Math.floor(rect.y / s);
        int lw = (int) Math.ceil((rect.x + rect.width) / s) - lx;
        int lh = (int) Math.ceil((rect.y + rect.height) / s) - ly;
        Path file = null;
        try {
            file = Files.createTempFile(runtimeDir(), "wayland-robot-capture-", ".raw");
            String reply = command("capture", "" + lx, "" + ly, "" + lw, "" + lh, file.toString());
            String[] meta = reply.split(" ");
            int width;
            int height;
            int stride;
            int format;
            try {
                width = Integer.parseInt(meta[0]);
                height = Integer.parseInt(meta[1]);
                stride = Integer.parseInt(meta[2]);
                format = Integer.parseInt(meta[3]);
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                throw new WaylandRobotException("kwin-input capture answered \"" + reply
                        + "\" instead of width, height, stride and format", e);
            }
            // KWin returns the pixels in a QImage format, which kwin-input passes on.
            // Formats 4, 5, 6 (RGB32, ARGB32, ARGB32_Premultiplied) store B,G,R,x bytes:
            // 0xxxRRGGBB read little endian. Formats 16, 17, 18 (RGBX8888, RGBA8888,
            // RGBA8888_Premultiplied) store R,G,B,x bytes: 0xRRGGBBxx read big endian.
            ByteOrder order;
            switch (format) {
                case 4:
                case 5:
                case 6:
                    order = ByteOrder.LITTLE_ENDIAN;
                    break;
                case 16:
                case 17:
                case 18:
                    order = ByteOrder.BIG_ENDIAN;
                    break;
                default:
                    throw new WaylandRobotException("KWin returned a capture in QImage format " + format
                            + ", which is none of the 32-bit formats read here (4, 5, 6, 16, 17, 18)");
            }
            int shift = order == ByteOrder.BIG_ENDIAN ? 8 : 0;
            byte[] data = Files.readAllBytes(file);
            ByteBuffer buffer = ByteBuffer.wrap(data).order(order);
            // The captured image covers lx * f .. (lx + lw) * f, f = width / lw. Map
            // the requested X11 area into it (f == s unless outputs differ in scale).
            double f = width / (double) lw;
            double offsetX = rect.x / s * f - lx * f;
            double offsetY = rect.y / s * f - ly * f;
            double step = f / s;
            BufferedImage image = new BufferedImage(rect.width, rect.height, BufferedImage.TYPE_INT_RGB);
            int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            long ox = Math.round(offsetX);
            long oy = Math.round(offsetY);
            if (Math.abs(step - 1) < 1e-9 && Math.abs(offsetX - ox) < 1e-6 && Math.abs(offsetY - oy) < 1e-6
                    && ox + rect.width <= width && oy + rect.height <= height) {
                // 1:1 (the usual case): copy rows
                IntBuffer ints = buffer.asIntBuffer();
                for (int y = 0; y < rect.height; y++) {
                    ints.position((int) ((oy + y) * (stride / 4) + ox));
                    ints.get(pixels, y * rect.width, rect.width);
                }
                for (int i = 0; i < pixels.length; i++) {
                    pixels[i] = (pixels[i] >>> shift) & 0xffffff;
                }
                return image;
            }
            int[] row = new int[rect.width];
            for (int y = 0; y < rect.height; y++) {
                int sy = Math.min(height - 1, (int) Math.round(offsetY + y * step));
                for (int x = 0; x < rect.width; x++) {
                    int sx = Math.min(width - 1, (int) Math.round(offsetX + x * step));
                    row[x] = (buffer.getInt(sy * stride + sx * 4) >>> shift) & 0xffffff;
                }
                image.setRGB(0, y, rect.width, 1, row, 0, rect.width);
            }
            return image;
        } catch (IOException e) {
            throw new WaylandRobotException("KWin capture failed: " + e.getMessage(), e);
        } finally {
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    // a leftover in the runtime directory goes away with the session
                }
            }
        }
    }

    /** Where short-lived files go: the session's runtime directory, or the temporary one. */
    static Path runtimeDir() {
        String dir = System.getenv("XDG_RUNTIME_DIR");
        if (dir != null && new File(dir).isDirectory()) {
            return new File(dir).toPath();
        }
        return new File(System.getProperty("java.io.tmpdir")).toPath();
    }

    /**
     * The pointer position, which {@code java.awt.MouseInfo} only knows over X11 windows.
     *
     * @return the position in X11 coordinates
     */
    @Override
    public Point pointer() {
        String[] xy = command("pointer").split(" ");
        double s = xwaylandScale();
        return new Point((int) Math.round(Double.parseDouble(xy[0]) * s), (int) Math.round(Double.parseDouble(xy[1]) * s));
    }

    @Override
    public void mouseMove(int x, int y) {
        double s = xwaylandScale();
        command("move", String.format(Locale.ROOT, "%.3f", x / s), String.format(Locale.ROOT, "%.3f", y / s));
    }

    private void buttons(int buttons, String action) {
        if ((buttons & (InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON1_MASK)) != 0) {
            command(action, "left");
        }
        if ((buttons & (InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON2_MASK)) != 0) {
            command(action, "middle");
        }
        if ((buttons & (InputEvent.BUTTON3_DOWN_MASK | InputEvent.BUTTON3_MASK)) != 0) {
            command(action, "right");
        }
    }

    @Override
    public void mousePress(int buttons) {
        buttons(buttons, "mousedown");
    }

    @Override
    public void mouseRelease(int buttons) {
        buttons(buttons, "mouseup");
    }

    @Override
    public void mouseWheel(int wheelAmt) {
        command("scroll", "" + wheelAmt);
    }

    private static String keysym(int keycode) {
        Integer keysym = KEYSYMS.get(keycode);
        if (keysym == null) {
            throw new WaylandRobotException("Unsupported key code: " + keycode);
        }
        return String.format("0x%x", keysym);
    }

    @Override
    public void keyPress(int keycode) {
        command("keydown", keysym(keycode));
    }

    @Override
    public void keyRelease(int keycode) {
        command("keyup", keysym(keycode));
    }

    /**
     * Raises and focuses a window, by the id kwin-input gives it.
     *
     * @param id a KWin window id
     * @return false if the window is gone
     */
    public boolean activateWindow(String id) {
        try {
            command("activate", id);
            return true;
        } catch (WaylandRobotException e) {
            return false;
        }
    }

    // --- windows: listed and raised by kwin-input, the rest by KWin scripts ---

    /**
     * {@inheritDoc}
     *
     * <p>Normal windows and dialogs of every virtual desktop, native Wayland ones included,
     * bottom to top. Their bounds are in X11 coordinates, the unit of captures and of the
     * pointer.
     *
     * @throws WaylandRobotException if kwin-input or KWin's script loader fails
     */
    @Override
    public List<DesktopWaylandWindow> windows() {
        synchronized (lock) {
            String reply = command("windows");
            // kwin-input's list has no maximized state: one script adds it.
            Set<String> maximized = new HashSet<>(Arrays.asList(scripts().run(MAXIMIZED_SCRIPT).split(" ")));
            double s = xwaylandScale();
            Set<String> listed = new HashSet<>();
            List<DesktopWaylandWindow> windows = new ArrayList<>();
            try {
                for (String[] f : windowRecords(reply)) {
                    String kwinId = f[0];
                    listed.add(kwinId);
                    Long id = windowIds.get(kwinId);
                    if (id == null) {
                        id = nextWindowId++;
                        windowIds.put(kwinId, id);
                    }
                    windows.add(new DesktopWaylandWindow(id, f[8], f[7], (int) Long.parseLong(f[1]),
                            f[6].indexOf('a') >= 0, f[6].indexOf('m') >= 0, maximized.contains(kwinId),
                            toX11(Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]),
                                    Integer.parseInt(f[5]), s)));
                }
            } catch (NumberFormatException e) {
                throw new WaylandRobotException("kwin-input listed a window with a field that is not a number", e);
            }
            windowIds.keySet().retainAll(listed);
            return windows;
        }
    }

    /**
     * Splits kwin-input's answer to {@code windows}: one record per window, separated by the
     * ASCII record separator, with tab-separated fields in the order id, pid, x, y, width,
     * height, flags, class, title. The flags are {@code a} for the active window, {@code m}
     * for a minimized one and {@code c} for one on the current desktop.
     *
     * @param reply the helper's answer
     * @return the fields of each complete record
     */
    static List<String[]> windowRecords(String reply) {
        List<String[]> records = new ArrayList<>();
        for (String record : reply.split("\u001e")) {
            String[] fields = record.split("\t", -1);
            if (fields.length >= 9) {
                records.add(fields);
            }
        }
        return records;
    }

    /** Turns a rectangle in KWin's logical coordinates into X11 coordinates, edge by edge. */
    static Rectangle toX11(int x, int y, int width, int height, double scale) {
        int left = (int) Math.round(x * scale);
        int top = (int) Math.round(y * scale);
        int right = (int) Math.round((x + width) * scale);
        int bottom = (int) Math.round((y + height) * scale);
        return new Rectangle(left, top, right - left, bottom - top);
    }

    /**
     * The script that finds one window and does something to it. It answers 1 when the
     * window exists, 0 otherwise.
     *
     * @param kwinId the window's KWin id
     * @param action JavaScript applied to the window, named {@code target}
     * @return the script
     * @throws WaylandRobotException if the id does not have the form of a KWin id
     */
    static String windowScript(String kwinId, String action) {
        if (!KWIN_ID.matcher(kwinId).matches()) {
            throw new WaylandRobotException("Not a KWin window id: " + kwinId);
        }
        return "var target = null, all = workspace.windowList();\n"
                + "for (var i = 0; i < all.length; i++) {\n"
                + "    if (String(all[i].internalId) === '" + kwinId + "') { target = all[i]; }\n"
                + "}\n"
                + "if (target) { " + action + " }\n"
                + "reply(target ? 1 : 0);\n";
    }

    /** The KWin id behind a window number of {@link #windows()}, or null when it is not listed. */
    private String kwinId(long id) {
        synchronized (lock) {
            for (Map.Entry<String, Long> entry : windowIds.entrySet()) {
                if (entry.getValue() == id) {
                    return entry.getKey();
                }
            }
            return null;
        }
    }

    private KWinScripts scripts() {
        if (closed) {
            throw new WaylandRobotException("KdeRobot is closed");
        }
        if (scripts == null) {
            scripts = new KWinScripts();
        }
        return scripts;
    }

    private boolean onWindow(long id, String action) {
        synchronized (lock) {
            String kwinId = kwinId(id);
            return kwinId != null && "1".equals(scripts().run(windowScript(kwinId, action)));
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>A minimized window is shown again first.
     */
    @Override
    public boolean activate(long id) {
        String kwinId = kwinId(id);
        return kwinId != null && activateWindow(kwinId);
    }

    /**
     * {@inheritDoc}
     *
     * @throws WaylandRobotException if KWin's script loader fails
     */
    @Override
    public boolean closeWindow(long id) {
        return onWindow(id, CLOSE);
    }

    /**
     * {@inheritDoc}
     *
     * @throws WaylandRobotException if KWin's script loader fails
     */
    @Override
    public boolean minimize(long id) {
        return onWindow(id, MINIMIZE);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The window is shown again if it was minimized, and gets the focus.
     *
     * @throws WaylandRobotException if KWin's script loader fails
     */
    @Override
    public boolean maximize(long id) {
        return onWindow(id, MAXIMIZE);
    }

    /**
     * {@inheritDoc}
     *
     * <p>A minimized window returns to its previous state, even maximized; otherwise a
     * maximized window returns to its normal size.
     *
     * @throws WaylandRobotException if KWin's script loader fails
     */
    @Override
    public boolean restore(long id) {
        return onWindow(id, RESTORE);
    }

    /**
     * {@inheritDoc}
     *
     * <p>On KDE this is the part of the screen the window occupies: bring the window to the
     * front first, or the image shows what covers it.
     */
    @Override
    public BufferedImage captureWindow(long id) {
        for (DesktopWaylandWindow w : windows()) {
            if (w.id() == id) {
                if (w.minimized()) {
                    throw new WaylandRobotException("Window " + id + " is minimized: restore it before capturing");
                }
                return createScreenCapture(w.bounds());
            }
        }
        throw new WaylandRobotException("No open window with id " + id);
    }

    /**
     * {@inheritDoc}
     *
     * @throws WaylandRobotException if KWin does not offer {@code ext_data_control_manager_v1},
     *     or the owner of the clipboard does not hand its text over
     */
    @Override
    public String clipboard() {
        return clipboard.text();
    }

    /**
     * {@inheritDoc}
     *
     * @throws WaylandRobotException if KWin does not offer {@code ext_data_control_manager_v1}
     *     or refuses the text
     */
    @Override
    public void setClipboard(String text) {
        clipboard.setText(text);
    }

    @Override
    public void delay(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            watchdog.cancel();
            if (helper != null) {
                helper.destroy();
                helper = null;
            }
            if (scripts != null) {
                scripts.close();
                scripts = null;
            }
            clipboard.close();
        }
    }
}
