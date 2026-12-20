package org.oculix.wayland.robot;

import java.io.Closeable;

/**
 * A drop-in replacement for {@code java.awt.Robot} that works on Wayland
 * sessions where {@code java.awt.Robot} silently fails (see
 * <a href="https://bugs.openjdk.org/browse/JDK-8280983">JDK-8280983</a>).
 *
 * <p>The public surface mirrors {@code java.awt.Robot}'s input methods so that
 * existing code paths can switch with minimal change. Acquire an instance via
 * {@link RobotFactory#create()}.
 *
 * <p>An instance holds a session with the underlying Wayland compositor and must
 * be closed when no longer needed.
 *
 * <p>{@link MutterRobot}, {@link KdeRobot} and {@link CosmicRobot} show no dialog.
 * {@link PortalRobot} triggers the portal's consent dialog on first use.
 *
 * <p>On {@link MutterRobot}, {@link KdeRobot} and {@link CosmicRobot}, positions
 * and capture areas share one unit: a point found in a capture is the point to
 * click, whatever the display scale. {@link PortalRobot} only guarantees it at a
 * scale of 100 %: the portal specifies pointer positions in the stream's logical
 * coordinates and captures are in pixels, and desktops differ on the first point.
 *
 * @see RobotFactory
 */
public interface WaylandRobot extends Closeable {

    /**
     * Move the mouse pointer to absolute screen coordinates.
     *
     * @param x absolute X in screen pixels
     * @param y absolute Y in screen pixels
     */
    void mouseMove(int x, int y);

    /**
     * Press one or more mouse buttons.
     *
     * @param buttons bitmask of {@code java.awt.event.InputEvent.BUTTON*_DOWN_MASK}
     */
    void mousePress(int buttons);

    /**
     * Release one or more mouse buttons (same bitmask as {@link #mousePress(int)}).
     */
    void mouseRelease(int buttons);

    /**
     * Scroll the mouse wheel.
     *
     * @param wheelAmt number of notches; positive scrolls down
     */
    void mouseWheel(int wheelAmt);

    /**
     * Reads where the mouse pointer is, whoever moved it: this robot, the user's
     * hand or another program.
     *
     * @return the position, in the unit {@link #mouseMove} takes
     * @throws UnsupportedOperationException if this engine cannot read the
     *     position (the default)
     * @throws WaylandRobotException if the reading fails
     */
    default java.awt.Point pointer() {
        throw new UnsupportedOperationException("This robot cannot read the pointer position");
    }

    /**
     * Press a keyboard key by AWT {@code java.awt.event.KeyEvent.VK_*} code.
     */
    void keyPress(int keycode);

    /**
     * Release a keyboard key by AWT {@code java.awt.event.KeyEvent.VK_*} code.
     */
    void keyRelease(int keycode);

    /**
     * Capture part of the screen, like {@code java.awt.Robot#createScreenCapture}.
     *
     * <p>The first call may trigger the portal consent dialog if the session has
     * not been granted a screen yet, and waits for the first frame.
     *
     * @param area the area to capture, in screen pixels; clipped to the screen
     * @return a new image of the area
     * @throws UnsupportedOperationException if this implementation cannot read
     *     the screen (the default)
     * @throws WaylandRobotException if the capture fails
     */
    default java.awt.image.BufferedImage createScreenCapture(java.awt.Rectangle area) {
        throw new UnsupportedOperationException("This robot cannot read the screen");
    }

    /**
     * Lists the screens of the desktop, each with where it sits on the desktop
     * and its size, in the unit {@link #mouseMove} and
     * {@link #createScreenCapture} take. A point of the desktop belongs to one
     * screen; the same call works on every desktop.
     *
     * @return one rectangle per screen, the primary one first where the desktop
     *     has one; empty if this engine cannot tell (the default)
     */
    default java.util.List<java.awt.Rectangle> screens() {
        return java.util.List.of();
    }

    /**
     * Lists the open windows of the session. The same call works on every
     * desktop; an engine that cannot see the windows returns an empty list.
     *
     * @return the windows, with title, application id, state and position
     */
    default java.util.List<DesktopWaylandWindow> windows() {
        return java.util.List.of();
    }

    /**
     * Brings a window to the front and gives it the focus.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open, or this desktop does not allow it
     */
    default boolean activate(long id) {
        return false;
    }

    /**
     * Asks a window to close, as its close button would.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open, or this desktop does not allow it
     */
    default boolean closeWindow(long id) {
        return false;
    }

    /**
     * Minimizes a window.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open, or this desktop does not allow it
     */
    default boolean minimize(long id) {
        return false;
    }

    /**
     * Maximizes a window.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open, or this desktop does not allow it
     */
    default boolean maximize(long id) {
        return false;
    }

    /**
     * Returns a window to its normal state and gives it the focus.
     *
     * @param id a window id from {@link #windows()}
     * @return {@code false} if no such window is open, or this desktop does not allow it
     */
    default boolean restore(long id) {
        return false;
    }

    /**
     * Captures one window. Depending on the desktop, this is the window's own
     * content even when it is covered, or the part of the screen it occupies.
     *
     * @param id a window id from {@link #windows()}
     * @return the window's image
     * @throws UnsupportedOperationException if this desktop cannot capture windows (the default)
     * @throws WaylandRobotException if no such window is open, or the capture fails
     */
    default java.awt.image.BufferedImage captureWindow(long id) {
        throw new UnsupportedOperationException("This robot cannot capture a window");
    }

    /**
     * Reads the text of the clipboard.
     *
     * @return the text, or an empty string when the clipboard is empty or holds
     *     something else than text
     * @throws UnsupportedOperationException if this engine cannot reach the
     *     clipboard (the default)
     * @throws WaylandRobotException if the reading fails
     */
    default String clipboard() {
        throw new UnsupportedOperationException("This robot cannot read the clipboard");
    }

    /**
     * Puts a text in the clipboard, for the next paste.
     *
     * <p>On {@link KdeRobot} and {@link CosmicRobot} the text is handed over by
     * this robot each time a program pastes, as Wayland has it: it stays
     * available until another program copies something, or the robot is closed.
     *
     * @param text the new text
     * @throws UnsupportedOperationException if this engine cannot reach the
     *     clipboard (the default)
     * @throws WaylandRobotException if the writing fails
     */
    default void setClipboard(String text) {
        throw new UnsupportedOperationException("This robot cannot write the clipboard");
    }

    /**
     * Sleep the current thread for the given number of milliseconds.
     */
    void delay(int ms);

    /**
     * Release the underlying Wayland session and resources. Idempotent.
     */
    @Override
    void close();
}
