import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.oculix.wayland.robot.RobotFactory;
import org.oculix.wayland.robot.WaylandRobot;

/**
 * A reproducible measurement of wayland-robot-java on the current desktop.
 *
 * Capture is checked with a test pattern: a small window with a magenta frame
 * whose inner square gets a new colour before each measured capture. A capture
 * passes when the new colour fills the inner square, so an old frame cannot
 * pass, and the time from the colour change request to the first capture that
 * shows it is measured. Clicks and keys go to the window at the centre of the
 * screen (wev, started by bench-probe.sh), which counts what it received.
 *
 * Run with: java -cp wayland-robot-java-1.0.0-cli.jar BenchProbe.java [runs] [warmup] [opens] [pause-ms]
 */
public class BenchProbe {

    static final int PATTERN_SIZE = 200;          // Swing units
    static final int PATTERN_BORDER = 30;         // Swing units
    static final Color FRAME = new Color(255, 0, 255);
    static final int TOLERANCE = 12;              // per RGB channel, fixed before the run
    static final double MIN_FILL = 0.90;          // share of the inner square that must match
    static final long FRESH_TIMEOUT_MS = 3000;    // per colour

    static volatile Color inner = new Color(64, 64, 64);
    /** Last colour Swing actually painted, and when (System.nanoTime), to tell a missing paint from a missing frame. */
    static volatile Color painted = null;
    static volatile long paintedAt = 0;

    /**
     * Runs the bench and always ends the JVM: an exception that left through
     * {@code main} used to leave the pattern window open, the event thread alive
     * with it, and bench-probe.sh waiting for a process that never ended.
     */
    public static void main(String[] args) {
        int code = 0;
        try {
            run(args);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            code = 1;
        }
        System.out.flush();
        System.exit(code);
    }

    private static void run(String[] args) throws Exception {
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 20;
        int warmup = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        int opens = args.length > 2 ? Integer.parseInt(args[2]) : 5;
        int pauseMs = args.length > 3 ? Integer.parseInt(args[3]) : 0;

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        Rectangle full = new Rectangle(screen);

        System.out.println("== Environment ==");
        env("date", java.time.OffsetDateTime.now().toString());
        env("os", osRelease());
        env("kernel", firstLine(Path.of("/proc/sys/kernel/osrelease")));
        env("desktop", System.getenv("XDG_CURRENT_DESKTOP"));
        env("session", System.getenv("XDG_SESSION_TYPE"));
        env("compositor", compositorVersion());
        env("packages", packageVersions());
        env("renderer", rendererLine());
        env("machine", firstLine(Path.of("/sys/class/dmi/id/sys_vendor")) + " "
                + firstLine(Path.of("/sys/class/dmi/id/product_name")));
        env("display", displayAdapter());
        env("java", System.getProperty("java.vm.name") + " " + System.getProperty("java.version"));
        env("cpu", cpuModel() + ", " + Runtime.getRuntime().availableProcessors() + " threads");
        env("memory", memTotal());
        env("screen", screen.width + "x" + screen.height + ", Java scale " + javaScale());
        env("library", libraryVersion());
        env("plan", "opens=" + opens + ", warmup=" + warmup + ", runs=" + runs + ", pause=" + pauseMs + " ms");
        env("capture", "test pattern " + PATTERN_SIZE + "x" + PATTERN_SIZE + " (Swing units), new colour per run, "
                + "pass when >= " + (int) (MIN_FILL * 100) + " % of the inner square is within +/-" + TOLERANCE
                + " per RGB channel within " + FRESH_TIMEOUT_MS + " ms; "
                + (pauseMs == 0 ? "captures back to back, no pause" : pauseMs + " ms pause between capture attempts"));
        env("input", "move, left click, key A, 100 ms between actions, at the centre of the screen");

        List<String[]> csv = new ArrayList<>();
        List<Double> openMs = new ArrayList<>();
        String engine = "?";

        System.out.println();
        System.out.println("== Opening the engine " + opens + " times ==");
        for (int i = 1; i <= opens; i++) {
            long t = System.nanoTime();
            try (WaylandRobot robot = RobotFactory.create()) {
                double ms = (System.nanoTime() - t) / 1e6;
                engine = robot.getClass().getSimpleName();
                openMs.add(ms);
                csv.add(row("open", i, ms, ""));
                System.out.printf(Locale.ROOT, "open %d = %.0f ms%n", i, ms);
            }
        }

        List<Double> captureMs = new ArrayList<>();
        List<Double> freshMs = new ArrayList<>();
        List<Double> moveMs = new ArrayList<>();
        List<Double> clickMs = new ArrayList<>();
        List<Double> keyMs = new ArrayList<>();
        int freshPassed = 0;

        System.out.println();
        System.out.println("== Measurements with one engine (" + engine + ") ==");
        JPanel[] panel = new JPanel[1];
        JFrame[] frame = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            JFrame f = new JFrame("BenchProbe pattern");
            JPanel p = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    g.setColor(FRAME);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    Color c = inner;
                    g.setColor(c);
                    g.fillRect(PATTERN_BORDER, PATTERN_BORDER,
                            getWidth() - 2 * PATTERN_BORDER, getHeight() - 2 * PATTERN_BORDER);
                    if (!c.equals(painted)) {
                        paintedAt = System.nanoTime();
                        painted = c;
                    }
                }
            };
            f.setUndecorated(true);
            f.setAlwaysOnTop(true);
            f.setContentPane(p);
            f.setSize(PATTERN_SIZE, PATTERN_SIZE);
            f.setLocation(40, 40);
            f.setVisible(true);
            frame[0] = f;
            panel[0] = p;
        });
        Thread.sleep(1500);

        try (WaylandRobot robot = RobotFactory.create()) {
            Rectangle innerBox = calibrate(robot, full);
            if (innerBox == null) {
                System.out.println("calibration = FAILED: the magenta frame of the test pattern was not found");
            } else {
                System.out.println("calibration = inner square checked at " + innerBox.x + "," + innerBox.y
                        + " " + innerBox.width + "x" + innerBox.height + " (capture pixels)");
                Color previous = inner;
                for (int i = 1; i <= warmup + runs; i++) {
                    boolean measured = i > warmup;
                    int n = i - warmup;
                    Color c = colourFor(i);
                    long[] t0 = new long[1];
                    SwingUtilities.invokeAndWait(() -> {
                        t0[0] = System.nanoTime();
                        inner = c;
                        panel[0].repaint();
                    });
                    long deadline = t0[0] + FRESH_TIMEOUT_MS * 1_000_000L;
                    int attempts = 0;
                    int distinctFrames = 0;
                    long lastHash = 0;
                    double fill = 0;
                    double stale = 0;
                    boolean found = false;
                    BufferedImage shot = null;
                    while (System.nanoTime() < deadline) {
                        attempts++;
                        long t = System.nanoTime();
                        shot = robot.createScreenCapture(full);
                        double ms = (System.nanoTime() - t) / 1e6;
                        fill = fill(shot, innerBox, c);
                        stale = fill(shot, innerBox, previous);
                        long hash = hash(shot);
                        if (attempts == 1 || hash != lastHash) {
                            distinctFrames++;
                            lastHash = hash;
                        }
                        if (measured) {
                            captureMs.add(ms);
                            csv.add(row("capture", n, ms, "attempt " + attempts
                                    + " fill=" + String.format(Locale.ROOT, "%.3f", fill)
                                    + " previous=" + String.format(Locale.ROOT, "%.3f", stale)
                                    + " frame=" + Long.toHexString(hash)));
                        }
                        if (fill >= MIN_FILL) {
                            found = true;
                            break;
                        }
                        if (pauseMs > 0) {
                            Thread.sleep(pauseMs);
                        }
                    }
                    double latency = (System.nanoTime() - t0[0]) / 1e6;
                    Color p = painted;
                    String paint = c.equals(p)
                            ? String.format(Locale.ROOT, "painted +%.1f ms", (paintedAt - t0[0]) / 1e6)
                            : "NOT painted";
                    if (measured) {
                        String hex = String.format("#%06X", c.getRGB() & 0xFFFFFF);
                        if (found) {
                            freshPassed++;
                            freshMs.add(latency);
                        }
                        csv.add(row("fresh", n, latency, hex + " attempts=" + attempts
                                + " distinct-frames=" + distinctFrames + " " + paint
                                + " fill=" + String.format(Locale.ROOT, "%.3f", fill)
                                + " previous=" + String.format(Locale.ROOT, "%.3f", stale)
                                + (found ? " pass" : " FAIL timeout")));
                        if (!found) {
                            String png = String.format("fail-%02d.png", n);
                            javax.imageio.ImageIO.write(shot, "png", new java.io.File(png));
                            System.out.println("colour " + n + " " + hex + " NOT SEEN: " + paint + ", "
                                    + distinctFrames + " distinct frame(s) in " + attempts + " captures, inner square "
                                    + String.format(Locale.ROOT, "%.0f", stale * 100) + " % previous colour; last capture saved as " + png);
                        }
                    }
                    previous = c;
                }
            }
            SwingUtilities.invokeAndWait(() -> frame[0].dispose());
            robot.delay(500);

            int cx = screen.width / 2;
            int cy = screen.height / 2;
            for (int i = 1; i <= runs; i++) {
                int x = cx + (i % 2 == 0 ? 20 : -20);
                long t = System.nanoTime();
                robot.mouseMove(x, cy);
                double ms = (System.nanoTime() - t) / 1e6;
                moveMs.add(ms);
                csv.add(row("move", i, ms, x + "," + cy));
                robot.delay(100);

                t = System.nanoTime();
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
                ms = (System.nanoTime() - t) / 1e6;
                clickMs.add(ms);
                csv.add(row("click", i, ms, ""));
                robot.delay(100);

                t = System.nanoTime();
                robot.keyPress(KeyEvent.VK_A);
                robot.keyRelease(KeyEvent.VK_A);
                ms = (System.nanoTime() - t) / 1e6;
                keyMs.add(ms);
                csv.add(row("key", i, ms, "a"));
                robot.delay(100);
            }
        }

        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(Path.of("bench.csv"), StandardCharsets.UTF_8))) {
            w.println("step,iteration,ms,detail");
            for (String[] r : csv) {
                w.println(String.join(",", r));
            }
        }

        System.out.println();
        System.out.println("== Summary (ms) ==");
        System.out.println(String.format("%-8s %4s %8s %8s %8s %8s %8s %8s",
                "step", "n", "min", "median", "p90", "max", "mean", "stddev"));
        summary("open", openMs);
        summary("capture", captureMs);
        summary("fresh", freshMs);
        summary("move", moveMs);
        summary("click", clickMs);
        summary("key", keyMs);
        System.out.println();
        System.out.println("capture = time of one createScreenCapture call (every attempt)");
        System.out.println("fresh   = colour change requested on the EDT -> first capture showing it");
        System.out.println("captures passed = " + freshPassed + "/" + runs);
        System.out.println("clicks sent     = " + runs + ", keys sent = " + runs
                + " (received: counted from wev by bench-probe.sh)");
        System.out.println("done");
    }

    /** Distinct saturated colours, the golden angle apart, skipping the magenta of the frame. */
    static Color colourFor(int i) {
        double h = (i * 137.508) % 300.0;
        if (h >= 270.0) {
            h += 60.0;
        }
        return Color.getHSBColor((float) (h / 360.0), 1f, 1f);
    }

    /** Finds the magenta frame and returns the inner square to check, in capture pixels. */
    static Rectangle calibrate(WaylandRobot robot, Rectangle full) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            BufferedImage shot = robot.createScreenCapture(full);
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
            long count = 0;
            for (int y = 0; y < shot.getHeight(); y++) {
                for (int x = 0; x < shot.getWidth(); x++) {
                    if (close(shot.getRGB(x, y), FRAME)) {
                        count++;
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            if (count > 1000) {
                int w = maxX - minX + 1;
                int h = maxY - minY + 1;
                if (Math.abs(w - h) <= Math.max(w, h) / 10) {
                    double scale = (double) w / PATTERN_SIZE;
                    int border = (int) Math.ceil(PATTERN_BORDER * scale);
                    int side = w - 2 * border;
                    int margin = (int) Math.ceil(side * 0.1);
                    return new Rectangle(minX + border + margin, minY + border + margin,
                            side - 2 * margin, h - 2 * border - 2 * margin);
                }
            }
            robot.delay(200);
        }
        return null;
    }

    static double fill(BufferedImage img, Rectangle box, Color c) {
        long ok = 0;
        long total = 0;
        for (int y = box.y; y < box.y + box.height && y < img.getHeight(); y++) {
            for (int x = box.x; x < box.x + box.width && x < img.getWidth(); x++) {
                total++;
                if (close(img.getRGB(x, y), c)) {
                    ok++;
                }
            }
        }
        return total == 0 ? 0 : (double) ok / total;
    }

    /** A cheap fingerprint of the whole image: two captures with the same value show the same frame. */
    static long hash(BufferedImage img) {
        long h = 1125899906842597L;
        for (int y = 0; y < img.getHeight(); y += 3) {
            for (int x = 0; x < img.getWidth(); x += 3) {
                h = 31 * h + (img.getRGB(x, y) & 0xFFFFFF);
            }
        }
        return h;
    }

    static boolean close(int rgb, Color c) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return Math.abs(r - c.getRed()) <= TOLERANCE && Math.abs(g - c.getGreen()) <= TOLERANCE
                && Math.abs(b - c.getBlue()) <= TOLERANCE;
    }

    static String[] row(String step, int i, double ms, String detail) {
        return new String[] {step, String.valueOf(i), String.format(Locale.ROOT, "%.3f", ms), detail};
    }

    static void summary(String step, List<Double> values) {
        if (values.isEmpty()) {
            System.out.println(String.format("%-8s %4d", step, 0));
            return;
        }
        List<Double> s = new ArrayList<>(values);
        Collections.sort(s);
        double mean = s.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double var = 0;
        for (double v : s) {
            var += (v - mean) * (v - mean);
        }
        double sd = s.size() > 1 ? Math.sqrt(var / (s.size() - 1)) : 0;
        System.out.println(String.format(Locale.ROOT, "%-8s %4d %8.1f %8.1f %8.1f %8.1f %8.1f %8.1f",
                step, s.size(), s.get(0), rank(s, 0.5), rank(s, 0.9), s.get(s.size() - 1), mean, sd));
    }

    /** Nearest-rank percentile of a sorted list. */
    static double rank(List<Double> sorted, double p) {
        int idx = (int) Math.ceil(p * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }

    static void env(String key, String value) {
        System.out.println(String.format("%-11s= %s", key, value == null ? "?" : value));
    }

    static String osRelease() {
        try {
            for (String line : Files.readAllLines(Path.of("/etc/os-release"))) {
                if (line.startsWith("PRETTY_NAME=")) {
                    return line.substring(12).replace("\"", "");
                }
            }
        } catch (Exception e) {
            // not on Linux
        }
        return "?";
    }

    static String firstLine(Path p) {
        try {
            return Files.readAllLines(p).get(0).trim();
        } catch (Exception e) {
            return "?";
        }
    }

    static String cpuModel() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/cpuinfo"))) {
                if (line.startsWith("model name")) {
                    return line.substring(line.indexOf(':') + 1).trim();
                }
            }
        } catch (Exception e) {
            // not on Linux
        }
        return "?";
    }

    static String memTotal() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
                if (line.startsWith("MemTotal:")) {
                    long kb = Long.parseLong(line.replaceAll("\\D", ""));
                    return String.format(Locale.ROOT, "%.1f GiB", kb / 1024.0 / 1024.0);
                }
            }
        } catch (Exception e) {
            // not on Linux
        }
        return "?";
    }

    /** Version lines of the compositors and shells found on this machine. */
    static String compositorVersion() {
        String[][] commands = {
            {"kwin_wayland", "--version"}, {"plasmashell", "--version"},
            {"gnome-shell", "--version"}, {"cosmic-comp", "--version"},
        };
        List<String> found = new ArrayList<>();
        for (String[] cmd : commands) {
            String out = versionLine(cmd);
            if (out != null) {
                found.add(out);
            }
        }
        return found.isEmpty() ? "?" : String.join(" | ", found);
    }

    /** Packages of the chain the freshness measurement goes through, as installed (Debian-based systems). */
    static String packageVersions() {
        String[] packages = {
            "xwayland", "xdg-desktop-portal", "xdg-desktop-portal-kde", "xdg-desktop-portal-gnome",
            "xdg-desktop-portal-cosmic", "pipewire", "wireplumber", "gstreamer1.0-pipewire",
            "libgstreamer1.0-0", "libgl1-mesa-dri",
        };
        List<String> cmd = new ArrayList<>(List.of("dpkg-query", "-W", "-f=${Package} ${Version}\\n"));
        cmd.addAll(List.of(packages));
        List<String> lines = outputLines(cmd.toArray(new String[0]));
        return lines.isEmpty() ? "?" : String.join(" | ", lines);
    }

    /** OpenGL renderer seen through XWayland (glxinfo, package mesa-utils): llvmpipe means software rendering. */
    static String rendererLine() {
        for (String line : outputLines("glxinfo", "-B")) {
            if (line.contains("OpenGL renderer string")) {
                return line.substring(line.indexOf(':') + 1).trim();
            }
        }
        return "? (install mesa-utils)";
    }

    /** The VGA or display controller the machine exposes (lspci, package pciutils). */
    static String displayAdapter() {
        List<String> found = new ArrayList<>();
        for (String line : outputLines("lspci")) {
            String l = line.toLowerCase(Locale.ROOT);
            if (l.contains("vga") || l.contains("display controller") || l.contains("3d controller")) {
                found.add(line.trim());
            }
        }
        return found.isEmpty() ? "? (install pciutils)" : String.join(" | ", found);
    }

    static String javaScale() {
        try {
            java.awt.geom.AffineTransform t = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice().getDefaultConfiguration().getDefaultTransform();
            return String.format(Locale.ROOT, "%.2f", t.getScaleX());
        } catch (Exception e) {
            return "?";
        }
    }

    /** Standard output lines of a command, standard error ignored; empty when it cannot run. */
    static List<String> outputLines(String... cmd) {
        List<String> lines = new ArrayList<>();
        try {
            Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.isBlank()) {
                        lines.add(line.trim());
                    }
                }
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
        } catch (Exception e) {
            // command missing: nothing to report
        }
        return lines;
    }

    static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+");

    /** The first output line that carries a version number, skipping warnings printed before it. */
    static String versionLine(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String result = null;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (result == null && VERSION.matcher(line).find()) {
                        result = line.trim();
                    }
                }
            }
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
            return result;
        } catch (Exception e) {
            return null;
        }
    }

    static String libraryVersion() {
        String res = "/META-INF/maven/io.github.oculix-org/wayland-robot-java/pom.properties";
        try (InputStream in = RobotFactory.class.getResourceAsStream(res)) {
            if (in != null) {
                Properties p = new Properties();
                p.load(in);
                return p.getProperty("version");
            }
        } catch (Exception e) {
            // fall through
        }
        String v = RobotFactory.class.getPackage().getImplementationVersion();
        return v != null ? v : "?";
    }
}
