## Wayland Robot Java 1.0.0

Java 17 library and command-line setup tool for mouse and keyboard input, screen capture and desktop automation on Wayland.

- **GNOME** uses Mutter. Window management requires the GNOME Shell extension.
- **KDE Plasma** uses [kwin-input 1.0.0+oculix1](https://github.com/oculix-org/wayland-robot-java/releases/tag/kwin-input-1.0.0%2Boculix1). Both jars include the Debian and Fedora packages, corresponding helper source, license and checksums. The helper runs as a separate program. Review the installation and permission notes before installing it.
- **COSMIC** uses Wayland protocols and requires access to `/dev/uinput` for pointer input.
- The desktop portal is also available. Capabilities and permission prompts depend on the desktop and engine.

### Downloads

- `wayland-robot-java-1.0.0.jar` is the library for applications that supply its dependencies.
- `wayland-robot-java-1.0.0-cli.jar` includes the Java dependencies. Run `java -jar wayland-robot-java-1.0.0-cli.jar check` to check your session.
- `SHA256SUMS` contains the SHA-256 checksums of both jars.

The Java library is licensed under Apache-2.0. The bundled kwin-input packages and corresponding sources retain their own licenses. Thanks to @SamuelCGilbert for kwin-input.
