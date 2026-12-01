# wayland-robot-java

<p align="center">
  <a href="https://central.sonatype.com/artifact/io.github.oculix-org/wayland-robot-java"><img src="https://img.shields.io/badge/version-1.0.0-1f883d?style=flat-square" alt="Version 1.0.0"></a>
  <img src="https://img.shields.io/badge/Java-17%2B-1f883d?style=flat-square&logo=openjdk" alt="Java 17+">
  <img src="https://img.shields.io/badge/desktop-GNOME%20%C2%B7%20COSMIC%20%C2%B7%20KDE%20Plasma-4a86cf?style=flat-square" alt="GNOME, COSMIC, KDE Plasma">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-0a66c2?style=flat-square&logo=apache" alt="Apache 2.0"></a>
</p>

> Mouse, keyboard, screen capture and window control for Java on Wayland, where `java.awt.Robot` reaches nothing. On GNOME and COSMIC it works without any consent dialog; on KDE Plasma the desktop asks once and, as long as it accepts the restore token, not again. From Java 17.

## Why this exists

On a Wayland session, `java.awt.Robot` only reaches XWayland windows. Events sent to a native Wayland window are dropped without an error, and a screen capture can come back black. This is tracked upstream as [JDK-8280983](https://bugs.openjdk.org/browse/JDK-8280983), and it blocks every Java project that drives a desktop: test automation, accessibility tools, remote control.

Wayland also hides other applications' windows from a client, and GNOME refuses to raise a window for a client that holds no activation token. Listing windows or bringing one to the front, routine on X11, is not available either.

This library gives Java those four things back: input, capture, window listing and window activation on GNOME and COSMIC, and input and capture on any desktop that offers the remote-desktop portal, KDE Plasma included.

## How it works

There are three engines behind one interface, `WaylandRobot`. `RobotFactory.create()` picks one from the session, and the calling code does not need to know which desktop it runs on.

| Engine | Chosen when | Consent dialog | Input | Screen capture | Windows |
|---|---|---|---|---|---|
| `MutterRobot` | GNOME on Wayland | none | keysyms, layout handled by GNOME | yes | yes, through the GNOME Shell extension |
| `CosmicRobot` | COSMIC, with `/dev/uinput` writable | none | virtual pointer through `/dev/uinput`, Wayland virtual keyboard | yes, screen and single window | yes |
| `PortalRobot` | any other desktop session | once, then restored by a token where the desktop accepts it (KDE Plasma 6 does, COSMIC asks every time) | evdev key codes, small key set | yes | no |

**`MutterRobot`** talks to GNOME's compositor directly over D-Bus, through `org.gnome.Mutter.RemoteDesktop` and `org.gnome.Mutter.ScreenCast`. It opens a remote-desktop session linked to a recording of the primary monitor. Because it does not go through the portal, nothing is asked of the user, which is what makes unattended runs and CI possible.

**`PortalRobot`** goes through `xdg-desktop-portal` (`RemoteDesktop` and `ScreenCast`). It is the standard, compositor-neutral route, and it asks the user for consent.

**Screen capture** reads the PipeWire stream with GStreamer (`pipewiresrc ! videoconvert ! appsink`) and keeps the latest frame. A compositor only sends a frame when the screen changes, so the kept frame is the current screen.

**Windows** go through `GnomeWindows`, which installs a small GNOME Shell extension for the current user, without root and offline. Code running inside GNOME Shell can list and activate windows, so the extension exposes those operations over D-Bus.

## Requirements

| For | You need |
|---|---|
| Everything | Java 17 or later, a Linux desktop session with a D-Bus session bus |
| `MutterRobot` | GNOME on Wayland |
| Screen capture | GStreamer 1.16 or later with its PipeWire plugin (`gstreamer1.0-pipewire` on Debian and Ubuntu). On Ubuntu 24.04 and 26.04 it comes with GNOME Shell, so there is nothing to install on a standard GNOME desktop. A desktop without GNOME Shell, such as COSMIC on Pop!_OS, does not have it: install the package there |
| `GnomeWindows` | GNOME 45 or later, with user extensions allowed |

## Install

```xml
<dependency>
  <groupId>io.github.oculix-org</groupId>
  <artifactId>wayland-robot-java</artifactId>
  <version>1.0.0</version>
</dependency>
```

## Usage

### Input and capture

The methods mirror `java.awt.Robot`, with the same button masks and `VK_*` key codes, so existing code changes little.

```java
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;

import org.oculix.wayland.robot.RobotFactory;
import org.oculix.wayland.robot.WaylandRobot;

try (WaylandRobot robot = RobotFactory.create()) {
    robot.mouseMove(400, 300);
    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);

    robot.keyPress(KeyEvent.VK_A);
    robot.keyRelease(KeyEvent.VK_A);

    BufferedImage shot = robot.createScreenCapture(new Rectangle(0, 0, 800, 600));
}
```

A robot holds a session with the compositor. Close it when you are done; `close()` can be called more than once.

### Windows

The same calls work on every desktop; the robot `RobotFactory` picked knows how to reach the windows of its own.

```java
import org.oculix.wayland.robot.DesktopWaylandWindow;

try (WaylandRobot robot = RobotFactory.create()) {
    for (DesktopWaylandWindow w : robot.windows()) {
        System.out.println(w.id() + "  " + w.wmClass() + "  " + w.title() + "  " + w.bounds());
    }
    long id = robot.windows().get(0).id();
    robot.activate(id);
    BufferedImage window = robot.captureWindow(id);
}
```

Also `closeWindow(id)`, `minimize(id)`, `maximize(id)` and `restore(id)`. On COSMIC, `captureWindow` returns the window's own content even when another window covers it; on GNOME it returns the part of the screen the window occupies. An engine that cannot see the windows returns an empty list and `false`. On GNOME the window functions need the extension (`Setup install`, then one login); `GnomeWindows` stays available for the clipboard and finer control.

### Preparing a machine without writing Java

The window functions need the GNOME Shell extension to be installed once per user. The jar can do it from a terminal, which suits an administrator or a CI image:

```bash
java -jar wayland-robot-java-1.0.0-cli.jar install
```

```
Session type : wayland
Desktop      : ubuntu:GNOME
Input engine : MutterRobot, no consent dialog
Windows      : the extension oculix-window-control@oculix.org is installed
               log out and back in once to activate it
```

`check` in place of `install` prints the same report and changes nothing. The exit code is `0` when the window functions can be used now, `2` when the extension waits for the next login, `1` for anything that prevents it.

The `-cli` jar is the library with its dependencies inside, built next to the library jar by `mvn package`. The library jar itself stays light and bundles nothing; use it as a dependency, and the `-cli` jar from a terminal.

### COSMIC without a consent dialog

COSMIC exposes to any program that is not sandboxed the Wayland protocols needed to drive it: `ext_image_copy_capture_manager_v1` with screen, window and workspace sources for capture, `zcosmic_toplevel_info_v1` and `zcosmic_toplevel_manager_v1` for windows, and `zwp_virtual_keyboard_manager_v1` for the keyboard. It has no virtual pointer protocol, so the pointer goes through the kernel instead: `UinputPointer` creates a virtual mouse with absolute coordinates through `/dev/uinput`.

`/dev/uinput` is open to root only on a default system. The library never changes that by itself. `Setup install` prints the commands an administrator can run once; they create a dedicated `uinput` group that opens `/dev/uinput` and nothing else, so that, unlike the `input` group, it gives no access to the keyboards.

`CosmicRobot` combines them: `RobotFactory` picks it on COSMIC when `/dev/uinput` is writable, and falls back to `PortalRobot` otherwise. It speaks Wayland in Java over the compositor's socket, so no native library is shipped. It offers the same window functions as on GNOME (`windows()`, `activate`, `closeWindow`, `minimize`, `maximize`, `restore`) and `captureWindow(id)`, which returns one window's content even when other windows cover it. On Pop!_OS 24.04, `/dev/uinput` is already writable by the logged-in user, so nothing has to be set up.

Observed on Pop!_OS 24.04 in a virtual machine without GPU, in a single run: opening the engine 2.5 s, listing windows 18 ms, activating a window 6 ms, a full-screen capture 70 to 130 ms once warm, a single window 71 ms. Keys typed through the engine's own layout reach a native Wayland window, Shift included. These figures come from one pass and are not yet measured with the protocol described under [Measurements](#measurements).

## Things to know before you rely on it

- **The extension needs one logout.** GNOME Shell cannot load new code into a running Wayland session. The first `install()`, and any upgrade of the extension, takes effect at the next login. `install()` returns `false` in that case, and `isReady()` tells you when the window operations can be used.
- **Extensions can be switched off.** If an administrator or the user disabled user extensions, the window operations are not available. `areExtensionsDisabled()` reports it.
- **Primary monitor only.** A `MutterRobot` records the primary monitor. Coordinates are desktop coordinates; other monitors are not reachable yet.
- **Scaled desktops.** Under a scaled XWayland, AWT's coordinates and mutter's differ. `MutterRobot.getStreamBounds()` returns the monitor's position and size in the coordinates mutter uses for pointer motion, so a caller can convert.
- **Private interfaces.** `org.gnome.Mutter.RemoteDesktop` and `org.gnome.Mutter.ScreenCast` are GNOME's own interfaces, not a public contract. GNOME may change them between releases.
- **The sharing indicator is shown.** GNOME Shell displays its screen-sharing indicator while a `MutterRobot` is open. That is GNOME telling the user the truth, and the library does not hide it.
- **The cursor in a capture depends on the engine.** `MutterRobot` returns the screen without it. With `PortalRobot` the compositor decides; on COSMIC the cursor is in the image.
- **A missing GStreamer plugin is reported, not fatal.** Capture checks for the elements it needs and throws `WaylandRobotException` naming the package to install. Input keeps working without it.
- **Unknown keys are refused.** A key code with no mapping throws `WaylandRobotException` instead of being dropped silently. `MutterRobot` covers letters, digits, F1 to F24, the numeric pad, modifiers, navigation and punctuation. `PortalRobot` covers a smaller set for now.
- **`PortalRobot` asks once.** It asks the portal for a persistent session and keeps the restore token the portal returns, in `$XDG_STATE_HOME/wayland-robot-java/portal-restore-token` (`~/.local/state/...` by default), readable by its owner only. The next run presents it and starts without a dialog. The token works once and is replaced after each session; if the desktop no longer accepts it, the dialog simply comes back. This needs version 2 of the portal's `RemoteDesktop` interface. `-Dwayland.robot.portal.persist=false` turns it off, and `-Dwayland.robot.portal.tokenFile=...` names another file.
- **Whether the token is honoured is the desktop's choice.** KDE Plasma 6 accepts it: after the first approval, every later session opened without a dialog, and Plasma only showed a short notification from its portal when the session started, with no lasting indicator. COSMIC ignores it and asks every time, which is why COSMIC has its own engine.
- **Unattended machines and CI.** A token needs a first human approval, so it does not help a machine nobody ever sits at. There, use GNOME: `MutterRobot` asks nothing at all.

## Where it has been run

The library has been run end to end on Ubuntu 26.04 (GNOME 50), driven by OculiX: input and capture through mutter, and the window functions through the extension, in both of its states (just installed and waiting for a login, then active). Mutter's interfaces were also exercised on Ubuntu 24.04 (GNOME 46).

`PortalRobot` has been run on Pop!_OS 24.04 (COSMIC): after the consent dialog, the pointer lands on the requested pixel, clicks and keys reach a native Wayland window, and the capture returns the whole screen. On the same session, plain `java.awt.Robot` returned an all-black capture and could not move the pointer.

`CosmicRobot` has been run on the same Pop!_OS 24.04 session without any dialog: window listing and activation, keys with Shift, pointer and clicks through `/dev/uinput`, a full-screen capture, and the capture of a Firefox window while another window covered it.

`PortalRobot` has also been run on KDE neon with Plasma 6.8.1, measured with the protocol below: one approval on the first run, none after, and every capture, click and key of the run received. A dedicated KDE engine without any dialog is the next step: KWin offers the needed protocols to programs that are not sandboxed (`org_kde_kwin_fake_input` for input, `org_kde_plasma_window_management` for windows, `zkde_screencast_unstable_v1` for screen and window capture).

## Measurements

A figure without its protocol cannot be checked, so each desktop is measured the same way, by the probe in [`bench/`](bench/). `bench/bench-probe.sh` starts `wev` in the middle of the screen as a native Wayland window, then runs `bench/BenchProbe.java` against the `-cli` jar, then counts in the `wev` log what really arrived.

1. **Environment, recorded by the probe itself**: system, kernel, compositor and shell versions, the installed versions of every package the capture goes through (XWayland, the portal and its desktop backend, PipeWire, WirePlumber, GStreamer and its PipeWire plugin, Mesa), the OpenGL renderer seen through XWayland, the machine and display adapter, Java, CPU, memory, screen size and scale, library version, the SHA-256 of the jar, whether a portal restore token was present, and the plan below.
2. **Opening**: the engine `RobotFactory` picks is opened and closed 5 times.
3. **Capture, checked with a test pattern**: the probe opens a small window, 200×200 Swing units, with a magenta frame. A first capture finds the frame and derives the inner square to check, in capture pixels, so display scaling is accounted for, with a 10 % margin kept away from the edges. Then, 3 times as warm-up and 20 times measured, the probe gives the inner square a new colour, then captures the full screen until the new colour shows up or 3 seconds have passed: back to back by default, or with a fixed pause between attempts given as the fourth argument. The colours are fully saturated, a golden angle (137.5°) of hue apart, never the magenta of the frame, so no two runs share one.
4. **Input**: the pattern is closed, then 20 times a pointer move to the centre of the screen (alternately 20 pixels left and right), a left click, and the key `A`, with 100 ms between actions.
5. **Statistics**: min, median, 90th percentile (nearest rank), max, mean and sample standard deviation. Raw values go to a CSV file, one line per action and per capture attempt.
6. **Pass criteria, fixed before the run**: for each of the 20 colours, at least 90 % of the inner square within ±12 per RGB channel of that colour before the 3-second deadline; a capture still showing the previous colour counts as latency, not as a failure. `wev` received exactly 20 left clicks and 20 `A` key presses, counted by distinct serial numbers. Anything less is a fail.

Two times are reported for capture. **One call** is the time a `createScreenCapture` call takes. **Freshness** runs from the moment the colour change is requested on the Swing event thread to the end of the first capture that shows it: it covers Swing, XWayland, the compositor, the capture path and the back-to-back cadence of the attempts. The pattern proves that its own area is current; it does not check every pixel of the desktop.

```bash
mvn package                      # builds target/wayland-robot-java-<version>-cli.jar
sh bench/bench-probe.sh 20       # runs [warm-up] [openings] [pause between capture attempts, ms]
```

It needs Java 17 or later and `wev`, and `mesa-utils` and `pciutils` to record the renderer and the display adapter. `JAR=...` points it to another `-cli` jar, `OUT=...` to another results folder (`bench/results` by default). Each run leaves three files there: the log with the environment, the summary and the verdict, the CSV of raw values, and the `wev` log.

A desktop is measured in **several series**, started at different moments: three with captures back to back, then one with a 50 ms pause between capture attempts. The spread between series is reported next to the spread within one series.

**The CSV** has four columns: `step`, `iteration`, `ms`, `detail`. `step` is `open`, `capture` (one line per capture attempt, `detail` gives the attempt number and the share of the inner square that matched), `fresh` (one line per colour: the colour, the number of attempts, the final share and `pass` or `FAIL timeout`), `move`, `click` or `key`. `ms` is in milliseconds with three decimals, measured with `System.nanoTime()`.

**What can bias the figures**, and how each run deals with it:

- **Back-to-back captures load the machine.** The VM has two threads; capturing without pause competes with the compositor that has to draw the new colour, which can lengthen the freshness it measures. The series with a 50 ms pause shows how much.
- **The noVNC viewer on the host** also uses CPU while it displays the VM. During a series, the browser tab showing the VM is put in the background, and nothing else runs on the host but the usual system services.
- **No GPU**: every desktop draws with the CPU (the probe records the renderer, `llvmpipe` expected), which makes redraws slower than on real hardware.
- **The first opening** of each series pays for loading the native and D-Bus layers in a fresh JVM, and is reported separately from the next ones.
- **The pattern is an XWayland window**, so the freshness includes XWayland; a pattern drawn by a native Wayland client would remove that part.

### KDE Plasma 6, `PortalRobot`, 16 November 2026

| | |
|---|---|
| System | KDE neon User Edition, kernel 7.0.0-38-generic, KWin 6.8.1, Plasma 6.8.1, Wayland session |
| Machine | virtual machine (QEMU/KVM) without GPU, 2 threads of an Intel Core i3-7020U, 3.8 GiB, 1280×800 |
| Java | OpenJDK 21.0.13 |
| Library | 1.0.0, `-cli` jar |
| Token | present from an earlier approved run, so no dialog during the measurement |
| Pattern | found at scale 1, inner square checked over 112×112 capture pixels |

| Step | n | min | median | p90 | max | mean | std dev |
|---|---|---|---|---|---|---|---|
| Opening the engine | 5 | 144 ms | 283 ms | 2 961 ms | 2 961 ms | 778 ms | 1 222 ms |
| One capture call, full screen | 209 | 20 ms | 31 ms | 109 ms | 258 ms | 48 ms | 38 ms |
| Freshness: change requested to capture showing it | 20 | 263 ms | 492 ms | 755 ms | 824 ms | 511 ms | 147 ms |
| Pointer move | 20 | 2.3 ms | 7.9 ms | 18 ms | 22 ms | 9.4 ms | 5.7 ms |
| Left click (press and release) | 20 | 5.5 ms | 19 ms | 33 ms | 39 ms | 19 ms | 11 ms |
| Key `A` (press and release) | 20 | 4.4 ms | 13 ms | 32 ms | 63 ms | 18 ms | 14 ms |

Result: **pass**. The 20 colours of 20 showed up before the deadline, and `wev` received 20 clicks of 20 and 20 keys of 20. Raw files: [`kde-20261116-220742.log`](bench/results/kde-20261116-220742.log), [`.csv`](bench/results/kde-20261116-220742.csv), [`.wev.log`](bench/results/kde-20261116-220742.wev.log).

How to read it:

- **A capture call is fast, a fresh capture is not.** A call returns in about 30 ms because, by design, it hands back the latest frame received from PipeWire. It took about 10 calls per colour (209 for 20) before the new colour appeared, about half a second after the change was requested. A caller that needs the screen as it is *now* should wait for a change, as the probe does, rather than trust the first frame. An earlier version of this probe, which only checked the size and the share of black pixels, reported 39 ms; the test pattern showed that figure measured the call, not the freshness.
- **That half second belongs to the whole chain, not to the capture alone.** It covers Swing painting the pattern, XWayland, KWin composing the frame, the portal and PipeWire delivering it, and all of it running in a virtual machine without GPU. This run cannot split it. The same probe on GNOME and COSMIC, and a pattern drawn by a native Wayland client instead of an XWayland one, are the next steps to narrow down where the delay comes from.
- **The first opening** (3 s) includes loading the native and D-Bus layers in a fresh JVM; the four next took 144 to 311 ms, which is what pulls the mean and the spread of that line up.
- **Input times** are those of the calls on the Java side; they do not include the moment the compositor delivers the event to the window, which `wev` confirms but does not time.
- One run of 20 on one machine gives the order of magnitude, not a performance claim. The CSV of each run is kept, so every value can be checked.

GNOME (`MutterRobot`) and COSMIC (`CosmicRobot`) will be measured with the same probe.

### How the test machines are built

Every desktop runs in a virtual machine started by [qemus/qemu](https://github.com/qemus/qemu), QEMU/KVM in a Docker container, with the installer and the desktop shown in a browser through noVNC. Nothing in the library depends on this setup; it is only how the measurements above were made, written down so they can be made again.

**Host used for the published runs**: Windows 10 with WSL 2 (Ubuntu 22.04.5, kernel 6.18.54.1-microsoft-standard-WSL2) and nested virtualisation, so that `/dev/kvm` exists inside WSL; Docker 29.1.3; an Intel Core i3-7020U. The official WSL offers nested virtualisation on Windows 11 only; on Windows 10 the host runs WSL 3.0.4.18 built from [microsoft/WSL pull request #41914](https://github.com/microsoft/WSL/pull/41914) by [wsl-win10-nested-build](https://github.com/julienmerconsulting/wsl-win10-nested-build), whose workflow produces the installer. Any Linux host with KVM and Docker, or Windows 11 with the official WSL, does the same. The image was `qemux/qemu` version 7.50, digest `sha256:e7f6fda52503a546fd649670ba46e4bc23dc6dcef275bc3fac48877fbbc430df`, which runs QEMU 11.1.0 (Debian 1:11.1.0+ds-2). The CPU of the host is passed to the VM, which is why the probe reports the i3-7020U; the machine type and the virtual display adapter are recorded in each log.

One `docker-compose.yml`; only `BOOT` changes from one desktop to the next:

```yaml
services:
  ubuntu:
    image: qemux/qemu@sha256:e7f6fda52503a546fd649670ba46e4bc23dc6dcef275bc3fac48877fbbc430df
    container_name: ubuntu-lab
    environment:
      BOOT: "<ISO URL, see below>"
      RAM_SIZE: "4G"
      CPU_CORES: "2"
      DISK_SIZE: "25G"
      DEBUG: "Y"
    devices:
      - /dev/kvm
      - /dev/net/tun
    cap_add:
      - NET_ADMIN
    ports:
      - "127.0.0.1:8007:8006"   # noVNC in the browser
      - "127.0.0.1:5900:5900"   # plain VNC
    volumes:
      - ./storage:/storage      # one folder per ISO, holding the VM disk
      - ./shared:/shared        # folder shared with the VM
    stop_grace_period: 2m
```

| Desktop | `BOOT` | ISO size | Notes |
|---|---|---|---|
| GNOME | `https://releases.ubuntu.com/24.04/ubuntu-24.04.5.1-desktop-amd64.iso` | 6.3 GB | Ubuntu 24.04 installed, then upgraded in place to 26.04 (GNOME 50) for the runs on 26.04 |
| COSMIC | `https://iso.pop-os.org/24.04/amd64/generic/29/pop-os_24.04_amd64_generic_29.iso` | 3.3 GB | Pop!_OS 24.04 |
| KDE Plasma | `https://files.kde.org/neon/images/desktop/user/20261025-1825/neon-user-desk-20261025-1825.iso` | 3.4 GB | KDE neon User Edition of 25 October 2026, the build `current` pointed to when the KDE run was made |

Each `BOOT` value gets its own folder under `storage/`, named after the ISO, so switching desktops keeps the others installed: change `BOOT`, then `docker compose up -d`.

Steps, the same for the three:

1. `docker compose up -d`, then open `http://127.0.0.1:8007` and install with the installer's defaults. Set the VM keyboard to English (US): noVNC sends US key codes.
2. KDE neon's live session can hang on its way to the reboot, printing `SQUASHFS error` in a loop; the installation is already complete at that point. `docker compose restart` and the VM starts from its disk.
3. In the installed desktop, mount the shared folder and install what the probe needs:

   ```bash
   sudo mkdir -p /mnt/shared
   sudo mount -t 9p -o trans=virtio shared /mnt/shared
   sudo apt install -y openjdk-21-jdk wev gstreamer1.0-pipewire mesa-utils pciutils
   ```

   `gstreamer1.0-pipewire` is already there with GNOME Shell; Pop!_OS and KDE neon may need it. Check that the session is Wayland: `echo $XDG_SESSION_TYPE`.
4. On the host, put the `-cli` jar and the `bench/` folder into `shared/`, then in the VM run the series:

   ```bash
   export JAR=/mnt/shared/wayland-robot-java-1.0.0-cli.jar OUT=/mnt/shared/results
   sh /mnt/shared/bench/bench-probe.sh 20         # three times, at different moments
   sh /mnt/shared/bench/bench-probe.sh 20 3 5 50  # once, 50 ms between capture attempts
   ```

The VMs have no GPU: every desktop draws with the CPU. That is the harder case for capture and redraw times, and one more reason to read the figures above as orders of magnitude.

The unit tests cover the interface contract, the session detection, the key table, the extension packaging and the command line; they cannot open a compositor session in CI, so the engines themselves are verified on real desktops.

If you run it on another GNOME release or another distribution, I would be glad to hear how it went, in an issue.

## What it is not

This is not a replacement for [OpenJDK Project Wakefield](https://wiki.openjdk.org/display/wakefield/), the effort to bring native Wayland support into the JDK itself. It is a small library for projects that need to drive a Wayland desktop today, on Java 17, and that cannot put a consent dialog in front of an unattended run.

## Used by

[OculiX](https://github.com/oculix-org/Oculix), the continuation of SikuliX, uses this library for its GNOME Wayland support.

## Build

```bash
mvn verify
```

CI builds on JDK 17 and JDK 21.

## License

Apache 2.0, see [LICENSE](LICENSE).

Screen capture depends on [gst1-java-core](https://github.com/gstreamer-java/gst1-java-core), which is licensed under LGPL-3.0. It is used as an unmodified dependency.

🦎
