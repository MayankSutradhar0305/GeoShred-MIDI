"""GeoShred MIDI Windows Setup & Live MPE Connection Assistant.

Helps non-technical Windows musicians verify Android USB-C MIDI / Wi-Fi rtpMIDI,
allow Wi-Fi MIDI in Windows Firewall, monitor live incoming MPE Pitch Bend (+/-48 st)
& CC74 Timbre, and configure their DAW synth plugin cleanly.
"""
from __future__ import annotations

import argparse
import ctypes
from ctypes import wintypes
import os
import queue
import socket
import subprocess
import sys
import webbrowser
import tkinter as tk
from tkinter import messagebox, ttk

APP_TITLE = "GeoShred MIDI — Windows Setup & MPE Tester"
RTPMIDI_URL = "https://www.tobias-erichsen.de/software/rtpmidi.html"
NOTE_NAMES = ("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

CALLBACK_FUNCTION = 0x30000
MIM_DATA = 0x3C3
DEFAULT_MPE_BEND_SEMITONES = 48.0


class MIDIINCAPSW(ctypes.Structure):
    """Win32 multimedia MIDIINCAPSW structure (pragma pack 1 -> 76 bytes)."""

    _pack_ = 1
    _fields_ = [
        ("wMid", wintypes.WORD),
        ("wPid", wintypes.WORD),
        ("vDriverVersion", wintypes.DWORD),
        ("szPname", ctypes.c_wchar * 32),
        ("dwSupport", wintypes.DWORD),
    ]


def _get_winmm():
    if sys.platform != "win32":
        return None
    try:
        return ctypes.WinDLL("winmm")
    except OSError:
        return None


def list_midi_inputs() -> list[tuple[int, str]]:
    """Return (device_index, device_name) for all Windows MIDI Input ports."""
    winmm = _get_winmm()
    if winmm is None:
        return []
    count = int(winmm.midiInGetNumDevs())
    devices: list[tuple[int, str]] = []
    caps = MIDIINCAPSW()
    size = ctypes.sizeof(caps)
    for idx in range(count):
        if winmm.midiInGetDevCapsW(idx, ctypes.byref(caps), size) == 0:
            name = caps.szPname.strip() or f"MIDI Input #{idx + 1}"
            devices.append((idx, name))
    return devices


def find_rtpmidi_exe() -> str | None:
    """Return installed rtpMIDI.exe path if present on Windows."""
    for path in (
        r"C:\Program Files\Tobias Erichsen\rtpMIDI\rtpMIDI.exe",
        r"C:\Program Files (x86)\Tobias Erichsen\rtpMIDI\rtpMIDI.exe",
    ):
        if os.path.isfile(path):
            return path
    return None


def get_local_ip() -> str:
    """Detect the active LAN IPv4 address of this Windows PC."""
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("192.0.2.1", 80))
            ip = s.getsockname()[0]
            if ip and not ip.startswith("127."):
                return ip
    except OSError:
        pass
    try:
        return socket.gethostbyname(socket.gethostname())
    except OSError:
        return "127.0.0.1"


def note_name(midi_note: int) -> str:
    """Format MIDI note number 0..127 cleanly (e.g. 60 -> C4)."""
    n = max(0, min(127, int(midi_note)))
    return f"{NOTE_NAMES[n % 12]}{(n // 12) - 1}"


def format_mpe_short_midi(dw_param1: int, bend_range: float = DEFAULT_MPE_BEND_SEMITONES) -> str | None:
    """Decode packed WinMM MIM_DATA 24-bit MIDI/MPE message into readable text."""
    status = dw_param1 & 0xFF
    d1 = (dw_param1 >> 8) & 0x7F
    d2 = (dw_param1 >> 16) & 0x7F
    if status >= 0xF8:
        return None
    ch = (status & 0x0F) + 1
    kind = status & 0xF0
    if kind == 0x90 and d2 > 0:
        return f"Note ON    : {note_name(d1)} (note {d1}) · MPE ch {ch} · vel {d2}"
    if kind == 0x80 or (kind == 0x90 and d2 == 0):
        return f"Note OFF   : {note_name(d1)} (note {d1}) · ch {ch}"
    if kind == 0xE0:
        val14 = d1 | (d2 << 7)
        semis = ((val14 - 8192) / 8192.0) * bend_range
        return f"Slide Bend : {semis:+.2f} st (raw {val14}, ch {ch})"
    if kind == 0xB0:
        if d1 == 74:
            return f"Timbre Y   : CC 74 = {d2} · ch {ch}"
        if d1 in (120, 123):
            return f"ALL OFF    : CC {d1} · ch {ch}"
        return f"Control CC {d1}: value {d2} · ch {ch}"
    if kind == 0xD0:
        return f"Pressure   : {d1} · ch {ch}"
    return f"MIDI 0x{status:02X} {d1} {d2}"


def add_wifi_firewall_rules() -> tuple[bool, str]:
    """Prompt UAC once to allow Wi-Fi RTP-MIDI UDP ports (5004-5005, 5353)."""
    ps = (
        "netsh advfirewall firewall delete rule name='GeoShred MIDI Wi-Fi' >$null 2>&1; "
        "netsh advfirewall firewall add rule name='GeoShred MIDI Wi-Fi' dir=in action=allow "
        "protocol=UDP localport=5004,5005,5353 profile=private,domain"
    )
    if sys.platform != "win32":
        return False, "Windows only."
    rc = ctypes.windll.shell32.ShellExecuteW(
        None,
        "runas",
        "powershell.exe",
        f"-NoProfile -WindowStyle Hidden -Command \"{ps}\"",
        None,
        0,
    )
    if rc > 32:
        return True, "Firewall prompt opened — click Yes if Windows asks to allow UDP 5004–5005."
    return False, f"Could not request elevation (code {rc})."


class MidiMonitorHandle:
    """Safe wrapper around a single WinMM midiInOpen stream."""

    def __init__(self, on_message: queue.Queue[str]) -> None:
        self._queue = on_message
        self._winmm = _get_winmm()
        self._handle = wintypes.HANDLE()
        self._is_open = False
        self._cb_type = ctypes.WINFUNCTYPE(
            None, wintypes.HANDLE, wintypes.UINT, ctypes.c_size_t, ctypes.c_size_t, ctypes.c_size_t
        )
        self._cb_ref = self._cb_type(self._on_midi_callback)

    def _on_midi_callback(self, _hmi, w_msg, _dw_instance, dw_param1, _dw_param2) -> None:
        if w_msg == MIM_DATA:
            txt = format_mpe_short_midi(int(dw_param1))
            if txt:
                self._queue.put(txt)

    def start(self, dev_index: int) -> bool:
        self.stop()
        if self._winmm is None:
            return False
        rc = self._winmm.midiInOpen(
            ctypes.byref(self._handle), int(dev_index), self._cb_ref, 0, CALLBACK_FUNCTION
        )
        if rc != 0:
            return False
        self._winmm.midiInStart(self._handle)
        self._is_open = True
        return True

    def stop(self) -> None:
        if self._is_open and self._winmm is not None:
            try:
                self._winmm.midiInStop(self._handle)
                self._winmm.midiInReset(self._handle)
                self._winmm.midiInClose(self._handle)
            except Exception:
                pass
        self._is_open = False


class GeoShredAssistantApp:
    """Minimal, friendly single-window Windows assistant for GeoShred MIDI."""

    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title(APP_TITLE)
        self.root.geometry("700x625")
        self.root.minsize(640, 560)
        self.root.configure(bg="#0a0f18")

        ico = self._find_icon()
        if ico:
            try:
                self.root.iconbitmap(ico)
            except Exception:
                pass

        self._msg_queue: queue.Queue[str] = queue.Queue()
        self._monitor = MidiMonitorHandle(self._msg_queue)
        self._monitoring = False
        self._devices: list[tuple[int, str]] = []

        self._build_ui()
        self.refresh_status()
        self.root.after(2000, self._periodic_refresh)
        self.root.after(60, self._drain_midi_queue)
        self.root.protocol("WM_DELETE_WINDOW", self.close)

    @staticmethod
    def _find_icon() -> str | None:
        base = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
        for p in (os.path.join(base, "geoshred.ico"), os.path.join(os.path.dirname(__file__), "geoshred.ico")):
            if os.path.isfile(p):
                return p
        return None

    def _build_ui(self) -> None:
        bg = "#0a0f18"
        card = "#162032"
        accent = "#39e61c"
        fg = "#f8fafc"
        muted = "#cbd5e1"

        header = tk.Frame(self.root, bg=bg, padx=18, pady=12)
        header.pack(fill="x")
        tk.Label(header, text="GeoShred MIDI — Windows Setup & MPE Tester", fg=accent, bg=bg, font=("Segoe UI", 15, "bold")).pack(anchor="w")
        tk.Label(
            header,
            text="Connects GeoShred MIDI on Android to MPE synths/DAWs (Vital, Surge XT, Ableton, REAPER). Load a synth in your DAW to hear audio.",
            fg=muted, bg=bg, wraplength=650, justify="left", font=("Segoe UI", 9)
        ).pack(anchor="w", pady=(3, 0))

        c1 = tk.Frame(self.root, bg=card, padx=14, pady=10, highlightbackground="#334155", highlightthickness=1)
        c1.pack(fill="x", padx=18, pady=6)
        tk.Label(c1, text="1. Quick 3-Step Setup (Android + Synth MPE)", fg=fg, bg=card, font=("Segoe UI", 11, "bold")).pack(anchor="w")
        steps = (
            "1) Install GeoShred MIDI APK on Android (8.0+) and open the app.\n"
            "2) Plug in a USB-C cable -> pull down Android notifications -> tap USB -> pick 'MIDI'.\n"
            "3) In your synth/DAW: enable Android MIDI input, turn MPE ON, and set Pitch Bend Range = ±48\n"
            "   (or open TUNE EXPR in GeoShred MIDI and turn MPE OFF for regular non-MPE synths)."
        )
        tk.Label(c1, text=steps, fg=muted, bg=card, justify="left", font=("Segoe UI", 9)).pack(anchor="w", pady=(4, 0))

        c2 = tk.Frame(self.root, bg=card, padx=14, pady=10, highlightbackground="#334155", highlightthickness=1)
        c2.pack(fill="x", padx=18, pady=6)
        tk.Label(c2, text="2. Live Windows MPE / USB MIDI Check", fg=fg, bg=card, font=("Segoe UI", 11, "bold")).pack(anchor="w")
        self.status_var = tk.StringVar(value="Scanning MIDI ports...")
        self.status_lbl = tk.Label(c2, textvariable=self.status_var, fg=accent, bg=card, font=("Segoe UI", 10, "bold"))
        self.status_lbl.pack(anchor="w", pady=(4, 6))

        row = tk.Frame(c2, bg=card)
        row.pack(fill="x")
        self.port_combo = ttk.Combobox(row, state="readonly", width=40)
        self.port_combo.pack(side="left", padx=(0, 8))
        self.test_btn = tk.Button(row, text="Start Live Slide Test", command=self.toggle_monitor, bg=accent, fg="#0a0f18", font=("Segoe UI", 9, "bold"), relief="flat", padx=10, pady=4)
        self.test_btn.pack(side="left", padx=(0, 6))
        tk.Button(row, text="Refresh", command=self.refresh_status, bg="#334155", fg=fg, font=("Segoe UI", 9), relief="flat", padx=10, pady=4).pack(side="left")

        self.log_box = tk.Text(c2, height=6, bg="#020617", fg="#e2e8f0", font=("Consolas", 9), relief="flat", padx=8, pady=6)
        self.log_box.pack(fill="x", pady=(8, 0))
        self.log_box.insert("end", "Slide a finger on GeoShred MIDI once USB MIDI is selected to verify notes, bends & CC74 here.\n")
        self.log_box.configure(state="disabled")

        c3 = tk.Frame(self.root, bg=card, padx=14, pady=10, highlightbackground="#334155", highlightthickness=1)
        c3.pack(fill="x", padx=18, pady=6)
        tk.Label(c3, text="3. Wireless Wi-Fi MIDI Helper (Requires Free rtpMIDI Driver)", fg=fg, bg=card, font=("Segoe UI", 11, "bold")).pack(anchor="w")
        self.ip_var = tk.StringVar()
        tk.Label(c3, textvariable=self.ip_var, fg=muted, bg=card, font=("Segoe UI", 9)).pack(anchor="w", pady=(4, 6))

        btn_row = tk.Frame(c3, bg=card)
        btn_row.pack(fill="x")
        self.rtp_btn = tk.Button(btn_row, text="Open / Get rtpMIDI", command=self._handle_rtpmidi, bg="#38bdf8", fg="#0a0f18", font=("Segoe UI", 9, "bold"), relief="flat", padx=10, pady=4)
        self.rtp_btn.pack(side="left", padx=(0, 8))
        tk.Button(btn_row, text="Copy PC IP", command=self._copy_ip, bg="#334155", fg=fg, font=("Segoe UI", 9), relief="flat", padx=10, pady=4).pack(side="left", padx=(0, 8))
        tk.Button(btn_row, text="Allow Wi-Fi MIDI in Firewall", command=self._allow_firewall, bg="#334155", fg=fg, font=("Segoe UI", 9), relief="flat", padx=10, pady=4).pack(side="left")

    def _append_log(self, msg: str) -> None:
        self.log_box.configure(state="normal")
        self.log_box.insert("end", msg + "\n")
        lines = int(self.log_box.index("end-1c").split(".")[0])
        if lines > 60:
            self.log_box.delete("1.0", f"{lines - 60}.0")
        self.log_box.see("end")
        self.log_box.configure(state="disabled")

    def refresh_status(self) -> None:
        self._devices = list_midi_inputs()
        names = [f"{idx}: {name}" for idx, name in self._devices]
        self.port_combo["values"] = names
        if names and not self.port_combo.get():
            preferred = next((n for n in names if "android" in n.lower() or "midi" in n.lower() or "galaxy" in n.lower()), names[0])
            self.port_combo.set(preferred)
        if self._devices:
            self.status_var.set(f"Found {len(self._devices)} Windows MIDI Input port(s): {', '.join(n for _, n in self._devices)}")
            self.status_lbl.configure(fg="#39e61c")
        else:
            self.status_var.set("No MIDI devices active yet — plug USB-C cable & select 'MIDI' on Android, or open rtpMIDI.")
            self.status_lbl.configure(fg="#fbbf24")

        ip = get_local_ip()
        rtp = find_rtpmidi_exe()
        self.ip_var.set(f"Your PC Wi-Fi IP: {ip}  |  Port: 5004  |  rtpMIDI: {'Installed' if rtp else 'Not installed yet'}")
        self.rtp_btn.configure(text="Open rtpMIDI" if rtp else "Download Free rtpMIDI")

    def _periodic_refresh(self) -> None:
        if not self._monitoring:
            self.refresh_status()
        self.root.after(2500, self._periodic_refresh)

    def _drain_midi_queue(self) -> None:
        while not self._msg_queue.empty():
            try:
                self._append_log(self._msg_queue.get_nowait())
            except queue.Empty:
                break
        self.root.after(60, self._drain_midi_queue)

    def toggle_monitor(self) -> None:
        if self._monitoring:
            self._monitor.stop()
            self._monitoring = False
            self.test_btn.configure(text="Start Live Slide Test")
            self._append_log("--- Test stopped ---")
            return
        sel = self.port_combo.get()
        if not sel:
            messagebox.showinfo("GeoShred MIDI", "No Windows MIDI input port is available yet.\nConnect Android USB-C MIDI first, then click Refresh.")
            return
        idx = int(sel.split(":", 1)[0])
        if self._monitor.start(idx):
            self._monitoring = True
            self.test_btn.configure(text="Stop Live Test")
            self._append_log(f"--- Listening on {sel} ---")
        else:
            messagebox.showwarning("GeoShred MIDI", f"Could not open {sel}.\nClose your DAW temporarily if it holds exclusive USB MIDI access.")

    def _handle_rtpmidi(self) -> None:
        rtp = find_rtpmidi_exe()
        if rtp:
            subprocess.Popen([rtp])
        else:
            webbrowser.open(RTPMIDI_URL)

    def _copy_ip(self) -> None:
        ip = get_local_ip()
        self.root.clipboard_clear()
        self.root.clipboard_append(ip)
        messagebox.showinfo("GeoShred MIDI", f"Copied your Windows IP ({ip}) to clipboard.\nTap USB MIDI in GeoShred MIDI -> enter this IP + port 5004 -> Connect RTP.")

    def _allow_firewall(self) -> None:
        ok, msg = add_wifi_firewall_rules()
        if ok:
            messagebox.showinfo("GeoShred MIDI", msg)
        else:
            messagebox.showwarning("GeoShred MIDI", msg)

    def close(self) -> None:
        self._monitor.stop()
        self.root.destroy()


def run_smoke_test() -> int:
    """Quick automated GUI + WinMM smoke verification for CI."""
    _ = list_midi_inputs()
    _ = get_local_ip()
    _ = find_rtpmidi_exe()
    root = tk.Tk()
    root.withdraw()
    app = GeoShredAssistantApp(root)
    root.update_idletasks()
    app.close()
    print("GEOSHRED_WIN_SMOKE_OK")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=APP_TITLE)
    parser.add_argument("--smoke-test", action="store_true", help="Initialize UI + WinMM and exit cleanly")
    args = parser.parse_args()
    if args.smoke_test:
        return run_smoke_test()
    root = tk.Tk()
    GeoShredAssistantApp(root)
    root.mainloop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
