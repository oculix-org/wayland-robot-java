## Keyboard shortcuts on KDE Plasma 6

This is the OculiX build of [Sam Gilbert’s kwin-input 1.0.0](https://github.com/SamuelCGilbert/kwin-input). It provides keyboard and mouse input and screen capture for wayland-robot-java on KDE Plasma. Please report issues with these packages in this repository.

### Changes from upstream

- Use key codes from the active keyboard layout to preserve modifiers on older KWin versions.
- Press and release Shift when a shortcut needs it, for example `ctrl+T` or `ctrl+plus`.
- Check a modified shortcut before sending it. When KWin provides a keymap and supports key codes, a symbol that cannot be mapped directly or with Shift causes the command to fail before any key in the shortcut is pressed. This avoids leaving Ctrl held down.

The patched executable was tested on KDE neon with KWin 6.8.1. The checks covered `ctrl+a`, `ctrl+plus`, `ctrl+T` and rejection of `ctrl+Greek_alpha` on a layout without that symbol. Normal typing resumed after the rejected shortcut. This revision still needs testing on older KWin versions.

### Downloads

| File | Contents |
|---|---|
| `kwin-input_1.0.0+oculix1_amd64.deb` | Debian package built on Ubuntu 24.04 |
| `kwin-input-1.0.0+oculix1-1.fc43.x86_64.rpm` | RPM built on Fedora 43 |
| `kwin-input-1.0.0+oculix1-source.tar.gz` | Corresponding source with the OculiX changes applied |
| `kwin-input-1.0.0+oculix1-LICENSE.txt` | GNU General Public License, version 3 |
| `SHA256SUMS` | SHA-256 checksums for the four files above |

Install the package for your distribution and sign out and back in so KWin reads the desktop entry. Any program able to run the installed helper can send input and capture the screen.

### Source and license

The [build workflow](https://github.com/oculix-org/wayland-robot-java/blob/kwin-input-1.0.0%2Boculix1/.github/workflows/kwin-input-release.yml) verifies the [original archive](https://github.com/oculix-org/wayland-robot-java/releases/tag/kwin-input-1.0.0) and applies the [two patches](https://github.com/oculix-org/wayland-robot-java/tree/kwin-input-1.0.0%2Boculix1/kwin-input). For the complete helper source, use the named source tarball above. GitHub’s automatic archives contain the Java repository.

Credit for kwin-input goes to @SamuelCGilbert. The modified helper retains GPL-3.0-or-later. KDE’s `fake-input.xml` remains under LGPL-2.1-or-later.
