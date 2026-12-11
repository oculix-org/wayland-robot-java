**kwin-input 1.0.0 with one change.** kwin-input is the [helper](https://github.com/SamuelCGilbert/kwin-input) written by @SamuelCGilbert that sends keyboard and mouse input and takes screenshots on KDE Plasma 6 (Wayland) through KWin, without root and without uinput. These are not his packages: they are built in this repository from his 1.0.0 source, with the change described below, for the KDE Plasma support of wayland-robot-java.

**What changed, on 2026-12-11.** On KWin 6.6 and older, a shortcut such as Ctrl+A typed a plain "a": KWin resets the modifiers each time a key is sent by symbol. A modifier key, and any key pressed while a modifier is held, is now sent by key code, which is looked up in the compositor's keymap for the active layout. Three files changed: `kwin-input.c`, `kwin-query.c` and `kwin-query.h`. The change was tried on KWin 6.6.4 with a QWERTY and an AZERTY layout; it has not been tried on KWin 6.7 or newer, where KWin no longer resets the modifiers. It was offered to the author as well.

| File | What it is |
|---|---|
| `kwin-input_1.0.0+oculix1_amd64.deb` | package for Ubuntu 24.04 or newer, KDE neon, Debian 13 |
| `kwin-input-1.0.0+oculix1-1.fc43.x86_64.rpm` | package for Fedora 43 or newer |
| `kwin-input-1.0.0+oculix1-source.tar.gz` | the corresponding source: the 1.0.0 source with the two patches applied |
| `kwin-input-1.0.0+oculix1-LICENSE.txt` | its license, GPL-3.0 |
| `SHA256SUMS` | checksums of the four files above |

**How they are built.** The workflow [`kwin-input-release.yml`](https://github.com/oculix-org/wayland-robot-java/blob/kwin-input-1.0.0%2Boculix1/.github/workflows/kwin-input-release.yml) takes the source archive of the [kwin-input-1.0.0](https://github.com/oculix-org/wayland-robot-java/releases/tag/kwin-input-1.0.0) release, the unmodified copy kept here, checks it against its checksums, applies the two patches of the [`kwin-input/`](https://github.com/oculix-org/wayland-robot-java/tree/kwin-input-1.0.0%2Boculix1/kwin-input) directory and builds the packages with the author's own recipe, in an Ubuntu 24.04 and a Fedora 43 container.

**License.** kwin-input is licensed GPL-3.0-or-later by its author, and so is this modified copy. `fake-input.xml`, inside the source archive, comes from KDE's plasma-wayland-protocols (LGPL-2.1-or-later) and is unchanged. wayland-robot-java itself stays under Apache-2.0: it runs kwin-input as a separate program and contains none of its code.

All credit for kwin-input goes to its author, @SamuelCGilbert. Questions about this build belong in this repository; questions about the tool itself belong in [his repository](https://github.com/SamuelCGilbert/kwin-input).
