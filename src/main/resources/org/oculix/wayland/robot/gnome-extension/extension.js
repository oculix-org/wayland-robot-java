import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Meta from 'gi://Meta';
import St from 'gi://St';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';

// Bump together with GnomeWindows.EXTENSION_VERSION.
const VERSION = 2;

const ID_TO_FOUND = `
      <arg type="t" direction="in" name="id"/>
      <arg type="b" direction="out" name="found"/>`;

const INTERFACE = `<node>
  <interface name="org.oculix.WindowControl">
    <method name="Version"><arg type="u" direction="out" name="version"/></method>
    <method name="List"><arg type="a(tssibbbiiii)" direction="out" name="windows"/></method>
    <method name="FocusedId"><arg type="t" direction="out" name="id"/></method>
    <method name="Pointer"><arg type="(ii)" direction="out" name="position"/></method>
    <method name="Activate">${ID_TO_FOUND}</method>
    <method name="Close">${ID_TO_FOUND}</method>
    <method name="Minimize">${ID_TO_FOUND}</method>
    <method name="Maximize">${ID_TO_FOUND}</method>
    <method name="Restore">${ID_TO_FOUND}</method>
    <method name="GetClipboard"><arg type="s" direction="out" name="text"/></method>
    <method name="SetClipboard"><arg type="s" direction="in" name="text"/></method>
  </interface>
</node>`;

function now() {
    return global.display.get_current_time_roundtrip();
}

// Mutter 49 dropped get_maximized() and the flags of maximize() and unmaximize().
const hasMaximizeFlags = window => typeof window.get_maximized === 'function';

function isMaximized(window) {
    return hasMaximizeFlags(window) ? window.get_maximized() !== 0 : window.is_maximized();
}

function maximize(window) {
    if (hasMaximizeFlags(window))
        window.maximize(Meta.MaximizeFlags.BOTH);
    else
        window.maximize();
}

function unmaximize(window) {
    if (hasMaximizeFlags(window))
        window.unmaximize(Meta.MaximizeFlags.BOTH);
    else
        window.unmaximize();
}

class WindowControl {
    _windows() {
        return global.get_window_actors()
            .map(actor => actor.meta_window)
            .filter(window => window.get_window_type() === Meta.WindowType.NORMAL
                && !window.is_skip_taskbar());
    }

    _withWindow(id, action) {
        const window = this._windows().find(candidate => Number(candidate.get_id()) === Number(id));
        if (!window)
            return false;
        action(window);
        return true;
    }

    Version() {
        return VERSION;
    }

    List() {
        const focused = global.display.focus_window;
        return this._windows().map(window => {
            const frame = window.get_frame_rect();
            return [
                window.get_id(),
                window.get_title() ?? '',
                window.get_wm_class() ?? '',
                window.get_pid(),
                window === focused,
                window.minimized,
                isMaximized(window),
                frame.x,
                frame.y,
                frame.width,
                frame.height,
            ];
        });
    }

    FocusedId() {
        return global.display.focus_window?.get_id() ?? 0;
    }

    // Where the pointer is, whoever moved it, in the coordinates of List.
    Pointer() {
        const [x, y] = global.get_pointer();
        return [x, y];
    }

    Activate(id) {
        return this._withWindow(id, window => Main.activateWindow(window, now()));
    }

    Close(id) {
        return this._withWindow(id, window => window.delete(now()));
    }

    Minimize(id) {
        return this._withWindow(id, window => window.minimize());
    }

    Maximize(id) {
        return this._withWindow(id, window => {
            if (window.minimized)
                window.unminimize();
            maximize(window);
            Main.activateWindow(window, now());
        });
    }

    // Same as Windows' SW_RESTORE: a minimized window returns to its previous
    // state, even maximized; otherwise a maximized window returns to its normal size.
    Restore(id) {
        return this._withWindow(id, window => {
            if (window.minimized)
                window.unminimize();
            else if (isMaximized(window))
                unmaximize(window);
            Main.activateWindow(window, now());
        });
    }

    GetClipboardAsync(_parameters, invocation) {
        St.Clipboard.get_default().get_text(St.ClipboardType.CLIPBOARD, (_clipboard, text) => {
            invocation.return_value(new GLib.Variant('(s)', [text ?? '']));
        });
    }

    SetClipboard(text) {
        St.Clipboard.get_default().set_text(St.ClipboardType.CLIPBOARD, text);
    }
}

export default class OculixWindowControl extends Extension {
    enable() {
        this._service = Gio.DBusExportedObject.wrapJSObject(INTERFACE, new WindowControl());
        this._service.export(Gio.DBus.session, '/org/oculix/WindowControl');
    }

    disable() {
        this._service.unexport();
        this._service = null;
    }
}
