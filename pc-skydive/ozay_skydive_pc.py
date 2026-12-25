#!/usr/bin/env python3
"""Özay Skydive — Windows PC Görsel Ekran Kontrol Ajanı.

OpenAI ChatGPT Skydive (Aralık 2026) masaüstü deneyiminden uyarlanmış:
- Think -> Plan -> Act -> Verify planlayıcı (gemini-3.5-flash-lite)
- Çalışırken araya girme (mid-task live steering)
- Aynı oturumda kesintisiz Ses <-> Yazı geçişi (Ctrl+D, taslağı korur)
- Tıklamayı arkaya geçiren Öğretici Mod (WS_EX_LAYERED | WS_EX_TRANSPARENT)
- Kullanıcı devralma (fare/klavye hareketinde anında duraklatma) & çift Esc acil durdur
- Global Ctrl+Space kısayolu ve köşelere yapışan üst orta cam Pill arayüzü
- Türkçe karakter güvenli yazma (pyperclip + Ctrl+V + pano geri yükleme)
- Hız profilleri (Yavaş / Normal / Turbo) ve hassas işlemler öncesi zorunlu onay
- RAM içi ekran görüntüsü & ses tamponu; görev sonunda temizleme, varsayılan TTS kapalı

Headless Linux ortamlarında `python3 ozay_skydive_pc.py --self-test` ile
GUI/Win32 bağımlılığı olmadan tüm çekirdek mantık test edilebilir.
"""

from __future__ import annotations

import atexit
import base64
import ctypes
import io
import json
import os
import queue
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
import webbrowser
from dataclasses import dataclass, field
from enum import Enum
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Sequence, Tuple

try:
    import tkinter as tk
    from tkinter import messagebox
except Exception:
    tk = None  # type: ignore[assignment]
    messagebox = None  # type: ignore[assignment]

# Opsiyonel / platforma özgü bağımlılıklar (headless Linux import güvenliği)
try:
    import requests as _requests
except Exception:
    _requests = None

try:
    from PIL import Image, ImageDraw
except Exception:
    Image = None
    ImageDraw = None

try:
    import mss as _mss
except Exception:
    _mss = None

try:
    import pyperclip as _pyperclip
except Exception:
    _pyperclip = None

try:
    import numpy as _np
except Exception:
    _np = None

try:
    import sounddevice as _sounddevice
except Exception:
    _sounddevice = None

try:
    import speech_recognition as _sr
except Exception:
    _sr = None


APP_TITLE = "Özay Skydive"
DEFAULT_MODEL = "gemini-3.5-flash-lite"
MODEL_CHAIN: Tuple[str, ...] = (
    "gemini-3.5-flash-lite",
    "gemini-3.8-flash",
    "gemini-helium",
    "gemini-3.6-flash",
    "gemini-3.1-flash-lite",
)
MODEL_SWITCH_DELAY_SEC = 0.60
MAX_STEPS = 20
PATIENT_SILENCE_SEC = 2.4
CLIPBOARD_RESTORE_DELAY_SEC = 0.40
CAPTURE_MAX_WIDTH = 720
CAPTURE_JPEG_QUALITY = 72
INPUT_HINT_TR = "Komut yaz..."
TRANSPARENT_COLOR_KEY = "#010203"

SCRIPT_DIR = Path(__file__).resolve().parent
CONFIG_PATH = SCRIPT_DIR / "config.json"


# ---------------------------------------------------------------------------
# Win32 Yardımcıları & DPI Farkındalığı
# ---------------------------------------------------------------------------

def enable_windows_dpi_awareness() -> None:
    """Çoklu DPI Windows ekranlarında mss/pyautogui/tkinter koordinatlarını eşitler."""
    if sys.platform != "win32":
        return
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(2)  # PER_MONITOR_DPI_AWARE
        return
    except Exception:
        pass
    try:
        ctypes.windll.user32.SetProcessDPIAware()
    except Exception:
        pass


def get_foreground_window_title() -> str:
    """Aktif Windows pencere başlığını döndürür."""
    if sys.platform != "win32":
        return ""
    try:
        user32 = ctypes.windll.user32
        hwnd = user32.GetForegroundWindow()
        if not hwnd:
            return ""
        length = user32.GetWindowTextLengthW(hwnd)
        if length <= 0:
            return ""
        buf = ctypes.create_unicode_buffer(length + 1)
        user32.GetWindowTextW(hwnd, buf, length + 1)
        return buf.value.strip()
    except Exception:
        return ""


def get_cursor_pos_win32() -> Optional[Tuple[int, int]]:
    """Windows üzerinde fiziksel imleç koordinatını okur."""
    if sys.platform != "win32":
        return None
    try:
        class _POINT(ctypes.Structure):
            _fields_ = [("x", ctypes.c_long), ("y", ctypes.c_long)]

        pt = _POINT()
        if ctypes.windll.user32.GetCursorPos(ctypes.byref(pt)):
            return (int(pt.x), int(pt.y))
    except Exception:
        pass
    return None


def apply_click_through_window_style(widget: tk.Misc) -> bool:
    """Tk penceresine WS_EX_LAYERED | WS_EX_TRANSPARENT | TOOLWINDOW | NOACTIVATE uygular."""
    if sys.platform != "win32":
        return False
    try:
        widget.update_idletasks()
        hwnd = widget.winfo_id()
        user32 = ctypes.windll.user32
        parent_hwnd = user32.GetParent(hwnd)
        target = parent_hwnd if parent_hwnd else hwnd

        GWL_EXSTYLE = -20
        WS_EX_LAYERED = 0x00080000
        WS_EX_TRANSPARENT = 0x00000020
        WS_EX_TOOLWINDOW = 0x00000080
        WS_EX_NOACTIVATE = 0x08000000

        ex_style = user32.GetWindowLongW(target, GWL_EXSTYLE)
        new_style = ex_style | WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE
        user32.SetWindowLongW(target, GWL_EXSTYLE, new_style)
        return True
    except Exception:
        return False


def get_virtual_screen_bounds() -> Tuple[int, int, int, int]:
    """(left, top, width, height) sanal ekran sınırlarını döndürür."""
    if _mss is not None:
        try:
            with _mss.mss() as sct:
                mon = sct.monitors[0]
                return (int(mon["left"]), int(mon["top"]), int(mon["width"]), int(mon["height"]))
        except Exception:
            pass
    if sys.platform == "win32":
        try:
            u32 = ctypes.windll.user32
            left = int(u32.GetSystemMetrics(76))
            top = int(u32.GetSystemMetrics(77))
            width = int(u32.GetSystemMetrics(78)) or int(u32.GetSystemMetrics(0))
            height = int(u32.GetSystemMetrics(79)) or int(u32.GetSystemMetrics(1))
            return (left, top, width, height)
        except Exception:
            pass
    return (0, 0, 1920, 1080)


def get_primary_monitor_bounds() -> Tuple[int, int, int, int]:
    """(left, top, width, height) birincil monitör sınırlarını döndürür."""
    if _mss is not None:
        try:
            with _mss.mss() as sct:
                mon = sct.monitors[1] if len(sct.monitors) > 1 else sct.monitors[0]
                return (int(mon["left"]), int(mon["top"]), int(mon["width"]), int(mon["height"]))
        except Exception:
            pass
    return get_virtual_screen_bounds()


# ---------------------------------------------------------------------------
# Yapılandırma, Model Temizleme ve OZAY-... Davet Kodu Çözücü
# ---------------------------------------------------------------------------

def sanitize_model(raw: Optional[str]) -> str:
    """Eski gemini-1.5 / 2.0 / 2.5 modellerini varsayılan gemini-3.5-flash-lite yapar."""
    cleaned = (raw or "").strip()
    if not cleaned:
        return DEFAULT_MODEL
    lowered = cleaned.lower()
    if (
        lowered.startswith("gemini-1.5")
        or lowered.startswith("gemini-2.0")
        or lowered.startswith("gemini-2.5")
        or lowered.startswith("models/gemini-1.5")
        or lowered.startswith("models/gemini-2.0")
        or lowered.startswith("models/gemini-2.5")
    ):
        return DEFAULT_MODEL
    if lowered.startswith("models/"):
        cleaned = cleaned[7:].strip()
    return cleaned or DEFAULT_MODEL


def decode_key_or_invite(raw: str, explicit_model: Optional[str] = None) -> Tuple[str, str]:
    """Ham API anahtarını veya OZAY-... base64 davet kodunu (api_key, model) olarak çözer."""
    text = (raw or "").strip()
    if not text:
        raise ValueError("Boş anahtar veya davet kodu.")

    if text.upper().startswith("OZAY-"):
        payload_b64 = text[5:].strip().replace("-", "+").replace("_", "/")
        pad = len(payload_b64) % 4
        if pad:
            payload_b64 += "=" * (4 - pad)
        try:
            decoded_bytes = base64.b64decode(payload_b64)
            decoded_str = decoded_bytes.decode("utf-8")
            obj = json.loads(decoded_str)
        except Exception as exc:
            raise ValueError("Geçersiz OZAY davet kodu.") from exc

        key = str(obj.get("key") or obj.get("apiKey") or obj.get("api_key") or "").strip()
        model = sanitize_model(str(obj.get("model") or explicit_model or DEFAULT_MODEL))
        if not key:
            raise ValueError("OZAY davet kodu içinde API anahtarı bulunamadı.")
        return (key, model)

    if len(text) < 12 or any(ch.isspace() for ch in text):
        raise ValueError("Geçerli bir OZAY kodu veya API anahtarı girin.")
    return (text, sanitize_model(explicit_model))


@dataclass
class AppConfig:
    api_key: str = ""
    model: str = DEFAULT_MODEL
    tts_enabled: bool = False
    action_speed: str = "normal"
    custom_instructions: str = ""
    pill_anchor: str = "top-center"


class ConfigManager:
    """API anahtarını koda gömmeden env veya yerel config.json üzerinden yönetir."""

    def __init__(self, path: Path = CONFIG_PATH) -> None:
        self.path = Path(path)

    def load(self) -> AppConfig:
        cfg = AppConfig()
        if self.path.exists():
            try:
                raw = json.loads(self.path.read_text(encoding="utf-8"))
                if isinstance(raw, dict):
                    cfg.api_key = str(raw.get("api_key") or "").strip()
                    cfg.model = sanitize_model(str(raw.get("model") or DEFAULT_MODEL))
                    cfg.tts_enabled = bool(raw.get("tts_enabled", False))
                    cfg.action_speed = ActionSpeedProfile.from_key(str(raw.get("action_speed") or "normal")).key
                    cfg.custom_instructions = str(raw.get("custom_instructions") or "").strip()
                    anchor = str(raw.get("pill_anchor") or "top-center").strip()
                    cfg.pill_anchor = anchor if anchor in {"top-left", "top-center", "top-right"} else "top-center"
            except Exception:
                pass

        # Ortam değişkeni varsa öncelik ver (asla diske zorla yazmaz)
        env_key = (os.environ.get("OZAY_API_KEY") or os.environ.get("GEMINI_API_KEY") or "").strip()
        if env_key:
            try:
                decoded_key, decoded_model = decode_key_or_invite(env_key, cfg.model)
                cfg.api_key = decoded_key
                cfg.model = decoded_model
            except ValueError:
                cfg.api_key = env_key

        cfg.model = sanitize_model(cfg.model)
        return cfg

    def save(self, cfg: AppConfig) -> None:
        data = {
            "api_key": cfg.api_key.strip(),
            "model": sanitize_model(cfg.model),
            "tts_enabled": bool(cfg.tts_enabled),
            "action_speed": ActionSpeedProfile.from_key(cfg.action_speed).key,
            "custom_instructions": cfg.custom_instructions.strip(),
            "pill_anchor": cfg.pill_anchor if cfg.pill_anchor in {"top-left", "top-center", "top-right"} else "top-center",
        }
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")

    def save_key_or_invite(self, cfg: AppConfig, raw_input: str) -> AppConfig:
        key, model = decode_key_or_invite(raw_input, cfg.model)
        cfg.api_key = key
        cfg.model = model
        self.save(cfg)
        return cfg


# ---------------------------------------------------------------------------
# Hız Profilleri & Koordinat Dönüştürücü
# ---------------------------------------------------------------------------

class ActionSpeedProfile(Enum):
    SLOW = ("slow", "Yavaş", "🐢", 0.42, 1.15, 0.25)
    NORMAL = ("normal", "Normal", "⚖️", 0.20, 0.75, 0.0)
    TURBO = ("turbo", "Turbo", "🚀", 0.08, 0.45, 0.0)

    def __init__(
        self,
        key: str,
        label_tr: str,
        icon: str,
        move_duration: float,
        settle_sec: float,
        pre_pause_sec: float,
    ) -> None:
        self.key = key
        self.label_tr = label_tr
        self.icon = icon
        self.move_duration = move_duration
        self.settle_sec = settle_sec
        self.pre_pause_sec = pre_pause_sec

    def next(self) -> "ActionSpeedProfile":
        order = [ActionSpeedProfile.SLOW, ActionSpeedProfile.NORMAL, ActionSpeedProfile.TURBO]
        idx = order.index(self)
        return order[(idx + 1) % len(order)]

    @classmethod
    def from_key(cls, raw: Optional[str]) -> "ActionSpeedProfile":
        k = (raw or "").strip().lower()
        for item in cls:
            if item.key == k:
                return item
        return cls.NORMAL


class NormalizedCoords:
    """0..1000 normalize koordinatları sanal ekran piksellerine dönüştürür."""

    @staticmethod
    def to_pixel(nx: int, ny: int, bounds: Tuple[int, int, int, int]) -> Tuple[int, int]:
        left, top, width, height = bounds
        cx = max(0, min(1000, int(round(nx))))
        cy = max(0, min(1000, int(round(ny))))
        px = left + int(round((cx / 1000.0) * max(1, width - 1)))
        py = top + int(round((cy / 1000.0) * max(1, height - 1)))
        return (px, py)

    @staticmethod
    def to_normalized(px: int, py: int, bounds: Tuple[int, int, int, int]) -> Tuple[int, int]:
        left, top, width, height = bounds
        nx = int(round(((px - left) / float(max(1, width - 1))) * 1000.0))
        ny = int(round(((py - top) / float(max(1, height - 1))) * 1000.0))
        return (max(0, min(1000, nx)), max(0, min(1000, ny)))


# ---------------------------------------------------------------------------
# Türkçe Metin, Kendini Düzeltme & Yerel Kısayol Koruması
# ---------------------------------------------------------------------------

class TurkishText:
    _TR_MAP = str.maketrans({
        "ı": "i", "İ": "i", "I": "i",
        "ğ": "g", "Ğ": "g",
        "ü": "u", "Ü": "u",
        "ş": "s", "Ş": "s",
        "ö": "o", "Ö": "o",
        "ç": "c", "Ç": "c",
    })

    _PHONETIC_FIXES: Tuple[Tuple[re.Pattern[str], str], ...] = (
        (re.compile(r"\b(?:elraen|elran|elren)\b", re.IGNORECASE), "Elraenn"),
        (re.compile(r"\b(?:yutup|yutub)\b", re.IGNORECASE), "YouTube"),
        (re.compile(r"\b(?:spoti|spotifay)\b", re.IGNORECASE), "Spotify"),
        (re.compile(r"\bvatsap\b", re.IGNORECASE), "WhatsApp"),
        (re.compile(r"\binstigram\b", re.IGNORECASE), "Instagram"),
    )

    _CORRECTION_SPLIT = re.compile(
        r"(?:\.{2,}|,|;|\s+)+\b(?:(?:ahh+|pardon|yok|hayır|hayir|dur|vazgeçtim|vazgectim|değil|degil)(?:\s+ya)?(?:\s+|,|;|\.{2,})*)+\b",
        re.IGNORECASE,
    )

    @classmethod
    def fold_tr_words(cls, text: str) -> str:
        folded = (text or "").replace("\u0307", "").translate(cls._TR_MAP).lower()
        folded = re.sub(r"[^a-z0-9\s]+", " ", folded)
        return re.sub(r"\s+", " ", folded).strip()

    @classmethod
    def fix_speech_typos(cls, text: str) -> str:
        out = (text or "").strip()
        for pat, repl in cls._PHONETIC_FIXES:
            out = pat.sub(repl, out)
        return out

    @classmethod
    def resolve_self_correction(cls, text: str) -> str:
        raw = cls.fix_speech_typos(text)
        parts = [p.strip(" .,!?;:") for p in cls._CORRECTION_SPLIT.split(raw)]
        non_empty = [p for p in parts if p]
        if len(non_empty) >= 2:
            return non_empty[-1]
        return raw.strip()


class LocalShortcutGuard:
    _BLOCK_TOKENS = {
        "ve", "sonra", "ardindan", "girip", "acip", "cekip", "alip", "bakip",
        "bulup", "secip", "yazip", "gonderip", "at", "gonder", "yolla",
        "paylas", "veya", "ama", "fakat", "diye",
        "goster", "nasil", "nerede", "nereden", "isaretle", "ogret", "anlat", "ciz", "tarif",
        "ara", "bul", "indir", "kur", "kapatip", "tikla", "yaz",
        "ekran", "goruntusu", "goruntu", "screenshot", "ss", "mesaj", "sohbet",
        "kapat", "sil", "foto", "once", "ile", "oradan", "buradan",
    }

    @classmethod
    def _has_chaining_punctuation(cls, command: str) -> bool:
        raw = command or ""
        return any(tok in raw for tok in (",", ";", "\n", "..."))

    @classmethod
    def is_eligible_for_local_shortcut(cls, command: str) -> bool:
        if cls._has_chaining_punctuation(command):
            return False
        folded = TurkishText.fold_tr_words(command)
        if not folded:
            return False
        words = folded.split()
        if len(words) > 4:
            return False
        return not any(w in cls._BLOCK_TOKENS for w in words)


WINDOWS_APP_ALIASES: Dict[str, str] = {
    "not defteri": "notepad.exe",
    "notepad": "notepad.exe",
    "notlar": "notepad.exe",
    "hesap makinesi": "calc.exe",
    "calculator": "calc.exe",
    "calc": "calc.exe",
    "paint": "mspaint.exe",
    "boyama": "mspaint.exe",
    "dosya gezgini": "explorer.exe",
    "gezgin": "explorer.exe",
    "explorer": "explorer.exe",
    "dosyalar": "explorer.exe",
    "komut istemi": "cmd.exe",
    "cmd": "cmd.exe",
    "terminal": "wt.exe",
    "powershell": "powershell.exe",
    "ayarlar": "ms-settings:",
    "settings": "ms-settings:",
    "gorev yoneticisi": "taskmgr.exe",
    "task manager": "taskmgr.exe",
    "ekran klavyesi": "osk.exe",
    "chrome": "chrome",
    "edge": "msedge",
    "tarayici": "https://www.google.com",
    "youtube": "https://www.youtube.com",
    "yt": "https://www.youtube.com",
    "youtube music": "https://music.youtube.com",
    "ytmusic": "https://music.youtube.com",
    "spotify": "spotify:",
    "spoti": "spotify:",
    "whatsapp": "whatsapp:",
    "wp": "whatsapp:",
    "instagram": "https://www.instagram.com",
    "insta": "https://www.instagram.com",
    "haritalar": "https://maps.google.com",
}


# ---------------------------------------------------------------------------
# Öğretici Mod (Annotation Overlay) Renk & Şekil Çözücü
# ---------------------------------------------------------------------------

@dataclass
class ScreenAnnotation:
    shape: str = "circle"
    x: int = 500
    y: int = 500
    x2: int = -1
    y2: int = -1
    radius: int = 75
    label: str = ""
    stroke_color: str = "#38BDF8"
    text_color: str = "#F8FAFC"
    bg_color: str = "#0F172A"
    clear_previous: bool = True
    auto_dismiss_ms: int = 15000


class AnnotationColorResolver:
    _NAMED_COLORS: Dict[str, str] = {
        "kirmizi": "#EF4444", "red": "#EF4444",
        "mavi": "#38BDF8", "blue": "#38BDF8",
        "lacivert": "#1E3A8A", "navy": "#1E3A8A",
        "yesil": "#10B981", "green": "#10B981",
        "sari": "#FACC15", "yellow": "#FACC15",
        "turuncu": "#FB923C", "orange": "#FB923C",
        "mor": "#A855F7", "purple": "#A855F7", "violet": "#A855F7",
        "pembe": "#EC4899", "pink": "#EC4899",
        "beyaz": "#FFFFFF", "white": "#FFFFFF",
        "siyah": "#090D16", "black": "#090D16",
        "turkuaz": "#06B6D4", "camgobegi": "#06B6D4", "cyan": "#06B6D4",
        "gri": "#475569", "gray": "#475569", "grey": "#475569",
    }

    _HEX_RE = re.compile(r"^[0-9A-Fa-f]+$")

    @classmethod
    def resolve_hex(cls, raw: Optional[str], default_hex: str) -> str:
        """Hex (#RGB/#RRGGBB/#AARRGGBB -> #RRGGBB) veya Türkçe/İngilizce renk adını çözer."""
        cleaned = (raw or "").strip()
        if not cleaned:
            return default_hex
        folded = TurkishText.fold_tr_words(cleaned)
        if folded in cls._NAMED_COLORS:
            return cls._NAMED_COLORS[folded]
        hex_part = cleaned.lstrip("#")
        if not cls._HEX_RE.match(hex_part):
            return default_hex
        if len(hex_part) == 3:
            expanded = "".join(c * 2 for c in hex_part).upper()
            return f"#{expanded}"
        if len(hex_part) == 6:
            return f"#{hex_part.upper()}"
        if len(hex_part) == 8:
            # Tk #RRGGBB formatını bekler; baştaki alfa baytını at
            return f"#{hex_part[2:].upper()}"
        return default_hex

    @staticmethod
    def normalize_shape(raw: Optional[str]) -> str:
        folded = TurkishText.fold_tr_words(raw or "")
        if folded in {"circle", "daire", "halka", "yuvarlak"}:
            return "circle"
        if folded in {"arrow", "ok", "pointer", "isaret", "isaretci"}:
            return "arrow"
        if folded in {"highlight", "vurgu", "kutu", "box", "rect", "kare"}:
            return "highlight"
        if folded in {"callout", "balon", "note", "not", "text", "yazi", "metin"}:
            return "callout"
        return "circle"


# ---------------------------------------------------------------------------
# Kullanıcı Devralma, Çift Esc Acil Durdur & Hassas İşlem Koruması
# ---------------------------------------------------------------------------

class DoubleEscDetector:
    """1.0 saniye içinde iki kez Esc basılmasını acil durdurma olarak algılar."""

    def __init__(self, window_sec: float = 1.0) -> None:
        self.window_sec = float(window_sec)
        self._last_esc_ts: Optional[float] = None

    def register_esc(self, now: Optional[float] = None) -> bool:
        ts = time.monotonic() if now is None else float(now)
        if self._last_esc_ts is not None and (ts - self._last_esc_ts) <= self.window_sec:
            self._last_esc_ts = None
            return True
        self._last_esc_ts = ts
        return False

    def reset(self) -> None:
        self._last_esc_ts = None


class UserTakeoverDetector:
    """Kullanıcının fiziksel fare/klavye hareketini algılayıp ajanı anında duraklatır."""

    def __init__(self, threshold_px: float = 38.0) -> None:
        self.threshold_px = float(threshold_px)
        self._lock = threading.Lock()
        self.expected_pos: Optional[Tuple[int, int]] = None
        self.agent_input_until: float = 0.0
        self.takeover_reason: Optional[str] = None

    def reset(self) -> None:
        with self._lock:
            self.expected_pos = None
            self.agent_input_until = 0.0
            self.takeover_reason = None

    def mark_agent_move(self, target_xy: Tuple[int, int], duration_sec: float = 0.35, now: Optional[float] = None) -> None:
        ts = time.monotonic() if now is None else float(now)
        with self._lock:
            self.expected_pos = (int(target_xy[0]), int(target_xy[1]))
            self.agent_input_until = max(self.agent_input_until, ts + max(0.25, duration_sec + 0.35))

    def mark_agent_key(self, duration_sec: float = 0.45, now: Optional[float] = None) -> None:
        ts = time.monotonic() if now is None else float(now)
        with self._lock:
            self.agent_input_until = max(self.agent_input_until, ts + max(0.25, duration_sec))

    def check_mouse_position(self, actual_xy: Tuple[int, int], now: Optional[float] = None) -> Optional[str]:
        ts = time.monotonic() if now is None else float(now)
        with self._lock:
            if self.expected_pos is None:
                self.expected_pos = (int(actual_xy[0]), int(actual_xy[1]))
                return None
            # Ajan aktif olarak imleci sürüklerken sapma toleransını genişletme süresi
            if ts <= self.agent_input_until:
                return None
            dx = actual_xy[0] - self.expected_pos[0]
            dy = actual_xy[1] - self.expected_pos[1]
            dist = (dx * dx + dy * dy) ** 0.5
            if dist > self.threshold_px:
                self.takeover_reason = "✋ Fare hareketi algılandı — kontrol size geçti."
                return self.takeover_reason
            return None

    def register_physical_key(self, now: Optional[float] = None) -> Optional[str]:
        ts = time.monotonic() if now is None else float(now)
        with self._lock:
            if ts <= self.agent_input_until:
                return None
            self.takeover_reason = "✋ Klavye girişi algılandı — kontrol size geçti."
            return self.takeover_reason


class SensitiveActionGuard:
    """Gönderme, dosya silme, arama ve ödeme işlemleri öncesi zorunlu onay denetimi."""

    _DELETE_PHRASES = (
        "kalici sil", "dosyayi sil", "klasoru sil", "dosya sil", "cope tasi",
        "cop kutusu", "silinecek", "shift delete", "rm rf", "rmdir", "remove item",
    )
    _DELETE_TOKENS = {"sil", "siliyor", "siliniyor", "silme", "delete", "deleting", "trash", "recycle"}

    _PAYMENT_PHRASES = (
        "satin al", "satin alma", "odeme yap", "odemeyi tamamla", "siparis ver",
        "siparisi onayla", "checkout", "pay now", "place order", "buy now",
    )
    _PAYMENT_TOKENS = {"ode", "odeme", "odemeyi", "oduyor", "siparis", "checkout", "pay", "payment", "buy", "purchase"}

    _SEND_TOKENS = {"gonder", "gonderiyor", "gonderiliyor", "gonderme", "yolla", "yollaniyor", "send", "sending"}
    _SEND_EXCLUDED_TOKENS = {"gonderildi", "gonderilen", "gonderilenler"}

    _CALL_PHRASES = ("sesli arama", "goruntulu arama", "arama yap", "kisiyi ara", "telefon ara")

    @classmethod
    def check_action(cls, action: "AgentAction") -> Optional[str]:
        if action.confirm_required:
            return action.confirm_text or action.step_label or f"'{action.action}' işlemi onaylansın mı?"

        act = action.action.lower()
        if act in {"done", "ask_user", "wait", "capture_shot", "annotate_screen", "clear_annotations", "move_to", "scroll"}:
            return None

        if act == "hotkey":
            keys_norm = [k.strip().lower() for k in action.keys]
            if "shift" in keys_norm and ("delete" in keys_norm or "del" in keys_norm):
                return "Kalıcı dosya silme kısayolu (Shift+Delete) çalıştırılsın mı?"
            if ("ctrl" in keys_norm or "control" in keys_norm) and "enter" in keys_norm:
                return "Mesaj/e-posta gönderme kısayolu (Ctrl+Enter) çalıştırılsın mı?"

        if act == "press_key" and action.key.strip().lower() in {"delete", "del"}:
            return "Silme tuşu (Delete) gönderilsin mi?"

        combined_text = " ".join([
            action.text,
            action.step_label,
            action.thought,
            action.confirm_text,
        ])
        folded = TurkishText.fold_tr_words(combined_text)
        tokens = set(folded.split())

        if act in {"type_text", "click_and_type"} and action.submit:
            if any(p in folded for p in ("rm ", "rmdir", "del ", "remove-item")):
                return f"Silme komutu çalıştırılsın mı? → '{action.text}'"
            if any(k in tokens for k in ("gonder", "yolla", "send")):
                return f"Mesaj/içerik gönderilsin mi? → '{action.text}'"

        if act in {"click", "double_click", "click_and_type"}:
            target_folded = TurkishText.fold_tr_words(f"{action.confirm_text} {action.step_label}")
            target_tokens = set(target_folded.split())
            if any(p in target_folded for p in cls._PAYMENT_PHRASES) or (target_tokens & cls._PAYMENT_TOKENS):
                return action.confirm_text or f"Ödeme / satın alma işlemi onaylansın mı? ({action.step_label})"
            if any(p in target_folded for p in cls._DELETE_PHRASES) or (target_tokens & cls._DELETE_TOKENS):
                return action.confirm_text or f"Silme işlemi onaylansın mı? ({action.step_label})"
            if any(p in target_folded for p in cls._CALL_PHRASES):
                return action.confirm_text or f"Arama işlemi onaylansın mı? ({action.step_label})"
            if (target_tokens & cls._SEND_TOKENS) and not (target_tokens <= cls._SEND_EXCLUDED_TOKENS):
                return action.confirm_text or f"Gönderme işlemi onaylansın mı? ({action.step_label})"

        return None


# ---------------------------------------------------------------------------
# Aksiyon Şeması, Dayanıklı JSON Ayıklayıcı & Takılma Koruması
# ---------------------------------------------------------------------------

@dataclass
class AgentAction:
    action: str
    x: int = 500
    y: int = 500
    x1: int = -1
    y1: int = -1
    x2: int = -1
    y2: int = -1
    text: str = ""
    key: str = ""
    keys: List[str] = field(default_factory=list)
    app: str = ""
    url: str = ""
    direction: str = "down"
    amount: int = 5
    clear_first: bool = False
    submit: bool = False
    duration_ms: int = 1000
    question: str = ""
    confirm_required: bool = False
    confirm_text: str = ""
    plan: List[str] = field(default_factory=list)
    thought: str = ""
    step_label: str = ""
    annotations: List[ScreenAnnotation] = field(default_factory=list)
    expected_screen: str = ""
    progress: str = ""


def extract_first_json_object(raw: str) -> str:
    """Markdown kod bloğu veya çevreleyici metin olsa bile ilk geçerli JSON nesnesini ayıklar."""
    text = (raw or "").strip()
    if not text:
        raise ValueError("Boş model yanıtı.")

    candidates_text: List[str] = []
    for match in re.finditer(r"```(?:json)?\s*(.*?)\s*```", text, flags=re.IGNORECASE | re.DOTALL):
        candidates_text.append(match.group(1).strip())
    candidates_text.append(text)

    first_valid_snippet: Optional[str] = None
    for source in candidates_text:
        search_from = 0
        while True:
            start = source.find("{", search_from)
            if start < 0:
                break
            depth = 0
            in_string = False
            escaped = False
            end_idx = -1
            for idx in range(start, len(source)):
                ch = source[idx]
                if in_string:
                    if escaped:
                        escaped = False
                    elif ch == "\\":
                        escaped = True
                    elif ch == '"':
                        in_string = False
                    continue
                if ch == '"':
                    in_string = True
                elif ch == "{":
                    depth += 1
                elif ch == "}":
                    depth -= 1
                    if depth == 0:
                        end_idx = idx
                        break
            if end_idx < 0:
                break
            snippet = source[start:end_idx + 1]
            try:
                parsed = json.loads(snippet)
                if isinstance(parsed, dict):
                    if parsed.get("action") is not None and str(parsed.get("action")).strip():
                        return snippet
                    if first_valid_snippet is None:
                        first_valid_snippet = snippet
            except Exception:
                pass
            search_from = start + 1

    if first_valid_snippet is not None:
        return first_valid_snippet
    raise ValueError("Model yanıtında geçerli JSON nesnesi bulunamadı.")


class AgentActionParser:
    @staticmethod
    def _opt_str(primary: Dict[str, Any], fallback: Dict[str, Any], *keys: str, default: str = "") -> str:
        for src in (primary, fallback):
            for k in keys:
                if k in src and src[k] is not None:
                    val = str(src[k]).strip()
                    if val and val.lower() != "null":
                        return val
        return default

    @staticmethod
    def _opt_int(primary: Dict[str, Any], fallback: Dict[str, Any], *keys: str, default: int = 0) -> int:
        for src in (primary, fallback):
            for k in keys:
                if k in src and src[k] is not None:
                    try:
                        return int(round(float(src[k])))
                    except (TypeError, ValueError):
                        continue
        return default

    @staticmethod
    def _opt_bool(primary: Dict[str, Any], fallback: Dict[str, Any], *keys: str, default: bool = False) -> bool:
        for src in (primary, fallback):
            for k in keys:
                if k in src and src[k] is not None:
                    val = src[k]
                    if isinstance(val, bool):
                        return val
                    s = str(val).strip().lower()
                    if s in {"true", "1", "yes", "evet"}:
                        return True
                    if s in {"false", "0", "no", "hayir", "hayır"}:
                        return False
        return default

    @classmethod
    def _parse_single_annotation(cls, primary: Dict[str, Any], fallback: Dict[str, Any]) -> ScreenAnnotation:
        raw_shape = cls._opt_str(primary, fallback, "shape", "type", default="circle")
        x = max(0, min(1000, cls._opt_int(primary, fallback, "x", default=500)))
        y = max(0, min(1000, cls._opt_int(primary, fallback, "y", default=500)))
        x2 = cls._opt_int(primary, fallback, "x2", default=-1)
        y2 = cls._opt_int(primary, fallback, "y2", default=-1)
        if x2 >= 0:
            x2 = max(0, min(1000, x2))
        if y2 >= 0:
            y2 = max(0, min(1000, y2))
        radius = max(24, min(280, cls._opt_int(primary, fallback, "radius", default=75)))
        label = cls._opt_str(primary, fallback, "label", "text", "note", default="")
        stroke = AnnotationColorResolver.resolve_hex(
            cls._opt_str(primary, fallback, "color", "stroke_color", "strokeColor"), "#38BDF8"
        )
        text_color = AnnotationColorResolver.resolve_hex(
            cls._opt_str(primary, fallback, "text_color", "textColor"), "#F8FAFC"
        )
        bg_color = AnnotationColorResolver.resolve_hex(
            cls._opt_str(primary, fallback, "bg_color", "bgColor", "background_color"), "#0F172A"
        )
        clear_prev = cls._opt_bool(primary, fallback, "clear_previous", "clearPrevious", default=True)
        dismiss_ms = max(3000, min(45000, cls._opt_int(primary, fallback, "duration_ms", "durationMs", default=15000)))
        return ScreenAnnotation(
            shape=AnnotationColorResolver.normalize_shape(raw_shape),
            x=x,
            y=y,
            x2=x2,
            y2=y2,
            radius=radius,
            label=label,
            stroke_color=stroke,
            text_color=text_color,
            bg_color=bg_color,
            clear_previous=clear_prev,
            auto_dismiss_ms=dismiss_ms,
        )

    @classmethod
    def parse_strict(cls, raw_text: str) -> AgentAction:
        snippet = extract_first_json_object(raw_text)
        obj = json.loads(snippet)
        if not isinstance(obj, dict):
            raise ValueError("JSON kökü bir nesne olmalıdır.")

        raw_params = obj.get("params")
        params: Dict[str, Any] = raw_params if isinstance(raw_params, dict) else {}

        raw_action = cls._opt_str(obj, params, "action", default="").lower()
        if not raw_action:
            raise ValueError("JSON içinde 'action' alanı eksik.")
        alias_map = {
            "tap": "click",
            "tap_xy": "click",
            "left_click": "click",
            "double_tap": "double_click",
            "double_tap_xy": "double_click",
            "context_click": "right_click",
            "long_press": "right_click",
            "tap_and_type": "click_and_type",
            "type": "type_text",
            "clear_overlay": "clear_annotations",
            "drag": "drag_to",
            "move": "move_to",
            "save_screenshot": "capture_shot",
        }
        action_name = alias_map.get(raw_action, raw_action)

        raw_plan = obj.get("plan")
        plan_list = [str(item).strip() for item in raw_plan if str(item).strip()] if isinstance(raw_plan, list) else []

        raw_keys = params.get("keys") if "keys" in params else obj.get("keys")
        keys_list: List[str] = []
        if isinstance(raw_keys, list):
            keys_list = [str(k).strip().lower() for k in raw_keys if str(k).strip()]
        elif isinstance(raw_keys, str) and raw_keys.strip():
            keys_list = [k.strip().lower() for k in re.split(r"[+\s]+", raw_keys.strip()) if k.strip()]

        annotations: List[ScreenAnnotation] = []
        if action_name == "annotate_screen":
            arr = params.get("annotations") if isinstance(params.get("annotations"), list) else obj.get("annotations")
            default_clear = cls._opt_bool(params, obj, "clear_previous", "clearPrevious", default=True)
            default_dismiss = max(3000, min(45000, cls._opt_int(params, obj, "duration_ms", "durationMs", default=15000)))
            if isinstance(arr, list) and arr:
                for idx, item in enumerate(arr[:8]):
                    if not isinstance(item, dict):
                        continue
                    ann = cls._parse_single_annotation(item, {})
                    if idx == 0:
                        if "clear_previous" not in item and "clearPrevious" not in item:
                            ann.clear_previous = default_clear
                    else:
                        ann.clear_previous = False
                    if "duration_ms" not in item and "durationMs" not in item:
                        ann.auto_dismiss_ms = default_dismiss
                    annotations.append(ann)
            if not annotations:
                annotations.append(cls._parse_single_annotation(params, obj))

        step_label = cls._opt_str(obj, params, "step_label", "stepLabel", "speak", default="")
        thought = cls._opt_str(obj, params, "thought", default="")
        expected_screen = cls._opt_str(obj, params, "expected_screen", "expectedScreen", default="")
        raw_progress = TurkishText.fold_tr_words(
            cls._opt_str(obj, params, "progress", "goal_progress", "goalProgress", default="")
        )
        progress_map = {
            "yaklasiyor": "yaklasiyor",
            "ilerliyor": "yaklasiyor",
            "progress": "yaklasiyor",
            "improving": "yaklasiyor",
            "closer": "yaklasiyor",
            "ayni": "ayni",
            "sabit": "ayni",
            "stalled": "ayni",
            "same": "ayni",
            "unchanged": "ayni",
            "uzaklasti": "uzaklasti",
            "geriledi": "uzaklasti",
            "yanlis": "uzaklasti",
            "wrong": "uzaklasti",
            "regressed": "uzaklasti",
            "tamamlandi": "tamamlandi",
            "bitti": "tamamlandi",
            "done": "tamamlandi",
            "completed": "tamamlandi",
        }
        normalized_progress = progress_map.get(raw_progress, raw_progress)

        return AgentAction(
            action=action_name,
            x=max(0, min(1000, cls._opt_int(params, obj, "x", default=500))),
            y=max(0, min(1000, cls._opt_int(params, obj, "y", default=500))),
            x1=cls._opt_int(params, obj, "x1", default=-1),
            y1=cls._opt_int(params, obj, "y1", default=-1),
            x2=cls._opt_int(params, obj, "x2", default=-1),
            y2=cls._opt_int(params, obj, "y2", default=-1),
            text=cls._opt_str(params, obj, "text", "message", default=""),
            key=cls._opt_str(params, obj, "key", default=""),
            keys=keys_list,
            app=cls._opt_str(params, obj, "app", "application", "target", default=""),
            url=cls._opt_str(params, obj, "url", "link", default=""),
            direction=cls._opt_str(params, obj, "direction", default="down").lower(),
            amount=max(1, min(20, cls._opt_int(params, obj, "amount", default=5))),
            clear_first=cls._opt_bool(params, obj, "clear_first", "clearFirst", default=False),
            submit=cls._opt_bool(params, obj, "submit", default=False),
            duration_ms=max(200, min(5000, cls._opt_int(params, obj, "duration_ms", "durationMs", default=1000))),
            question=cls._opt_str(params, obj, "question", default=""),
            confirm_required=cls._opt_bool(params, obj, "confirm_required", "confirmRequired", default=False),
            confirm_text=cls._opt_str(params, obj, "confirm_text", "confirmText", default=""),
            plan=plan_list[:8],
            thought=thought,
            step_label=step_label,
            annotations=annotations,
            expected_screen=expected_screen,
            progress=normalized_progress,
        )


def compute_visual_grid_hash(gray_16x16: Sequence[int]) -> str:
    """16x16 gri piksel listesini nicemleyerek hafif görsel ekran imzası üretir."""
    if not gray_16x16:
        return "empty"
    return "".join(f"{max(0, min(15, int(v) // 16)):x}" for v in gray_16x16)


class LoopGuard:
    """Takılma (aynı ekran / aynı aksiyon / ardışık capture döngüsü) koruması."""

    _CAPTURE_ACTIONS = {"capture_shot", "save_screenshot"}

    def __init__(self) -> None:
        self._last_screen_sig: Optional[str] = None
        self._current_screen_sig: Optional[str] = None
        self.unchanged_count: int = 0
        self.same_action_streak: int = 0
        self.last_action_sig: Optional[str] = None
        self.last_executed_action_name: Optional[str] = None
        self.last_capture_screen_sig: Optional[str] = None

    def observe_screen(self, sig: str) -> int:
        self._current_screen_sig = sig
        if self._last_screen_sig == sig:
            self.unchanged_count += 1
        else:
            self._last_screen_sig = sig
            self.unchanged_count = 0
            self.same_action_streak = 0
            self.last_action_sig = None
        return self.unchanged_count

    def record_action(self, sig: str) -> None:
        if sig == self.last_action_sig:
            self.same_action_streak += 1
        else:
            self.last_action_sig = sig
            self.same_action_streak = 1

    def record_executed_action(self, action_name: str) -> None:
        norm = (action_name or "").strip().lower()
        self.last_executed_action_name = norm
        if norm in self._CAPTURE_ACTIONS:
            self.last_capture_screen_sig = self._current_screen_sig

    def should_block_consecutive_capture(self, action_name: str) -> bool:
        norm = (action_name or "").strip().lower()
        return (
            norm in self._CAPTURE_ACTIONS
            and self.last_executed_action_name in self._CAPTURE_ACTIONS
            and self.last_capture_screen_sig is not None
            and self.last_capture_screen_sig == self._current_screen_sig
        )

    def should_block_repeated_action(self, sig: str) -> bool:
        return self.unchanged_count >= 2 and bool(sig) and sig == self.last_action_sig and self.same_action_streak >= 2

    def build_stuck_warning(self, last_action_desc: str) -> Optional[str]:
        if self.unchanged_count < 2:
            return None
        desc = last_action_desc.strip() or "son aksiyon"
        return (
            f"UYARI: Önceki {self.unchanged_count} adımda ekran değişmedi (son: {desc}). "
            "Aynı aksiyonu tekrarlama; farklı bir koordinat, kaydırma veya kısayol dene."
        )

    def reset_on_user_steering(self) -> None:
        self.unchanged_count = 0
        self.same_action_streak = 0
        self.last_action_sig = None


class HttpRetryableError(RuntimeError):
    def __init__(self, status_code: int, message: str) -> None:
        super().__init__(message)
        self.status_code = status_code


class RetryExecutor:
    """429/5xx/timeout için 2x yeniden deneme + JSON hatası için 1x otomatik onarım."""

    @staticmethod
    def run_with_retry(
        fn: Callable[[], str],
        sleep_fn: Callable[[float], None] = time.sleep,
        max_network_retries: int = 2,
        retry_delay_sec: float = 2.0,
    ) -> str:
        attempt = 0
        while True:
            try:
                return fn()
            except HttpRetryableError as exc:
                if attempt >= max_network_retries:
                    if exc.status_code == 429:
                        raise RuntimeError("Gemini kota sınırına ulaşıldı (HTTP 429). Kısa süre sonra tekrar dene.") from exc
                    raise RuntimeError(f"Geçici sunucu hatası (HTTP {exc.status_code}).") from exc
                attempt += 1
                sleep_fn(retry_delay_sec)
            except (TimeoutError, OSError, urllib.error.URLError) as exc:
                if attempt >= max_network_retries:
                    raise RuntimeError("İnternet bağlantısı zaman aşımına uğradı.") from exc
                attempt += 1
                sleep_fn(retry_delay_sec)

    @staticmethod
    def parse_with_json_repair(
        call_fn: Callable[[Optional[str]], str],
        sleep_fn: Callable[[float], None] = time.sleep,
    ) -> AgentAction:
        raw = RetryExecutor.run_with_retry(lambda: call_fn(None), sleep_fn=sleep_fn)
        try:
            return AgentActionParser.parse_strict(raw)
        except Exception:
            repair_hint = (
                "Önceki yanıtın geçerli JSON değildi. Hiçbir açıklama veya markdown eklemeden "
                "yalnızca geçerli tek bir JSON nesnesi döndür: "
                '{"plan":[...],"thought":"...","step_label":"...","action":"...","params":{...}}'
            )
            raw_retry = RetryExecutor.run_with_retry(lambda: call_fn(repair_hint), sleep_fn=sleep_fn)
            return AgentActionParser.parse_strict(raw_retry)


class FatalApiError(RuntimeError):
    """Tekrar denenmemesi / başka modele geçilmemesi gereken kalıcı API hatası (ör. 401/403)."""


class AgentAbortedError(RuntimeError):
    """Kullanıcı görevi durdurduğunda beklemeyi ve zinciri kesmek için kullanılır."""


def build_model_chain(preferred_model: Optional[str] = None) -> List[str]:
    chain: List[str] = []
    cleaned = sanitize_model(preferred_model)
    if cleaned and cleaned not in chain:
        chain.append(cleaned)
    for m in MODEL_CHAIN:
        if m not in chain:
            chain.append(m)
    return chain


def extract_short_server_error(raw_body: str, fallback: str = "Sunucu hatası") -> str:
    clean_fallback = re.sub(r"\s+", " ", (fallback or "Sunucu hatası")).strip()[:140]
    trimmed = (raw_body or "").strip()
    if not trimmed:
        return clean_fallback
    from_json = ""
    try:
        parsed = json.loads(trimmed)
        if isinstance(parsed, dict):
            err = parsed.get("error")
            if isinstance(err, dict):
                from_json = str(err.get("message") or "").strip()
            elif parsed.get("message"):
                from_json = str(parsed.get("message") or "").strip()
    except Exception:
        pass
    candidate = re.sub(r"\s+", " ", from_json or trimmed).strip()[:140]
    return candidate or clean_fallback


class ModelChainSession:
    """Görev boyunca çalışan modeli yapışkan (sticky) tutan ücretsiz model zinciri oturumu."""

    def __init__(self, models: Optional[Sequence[str]] = None) -> None:
        items = list(models or MODEL_CHAIN)
        if not items:
            raise ValueError("Model zinciri boş olamaz.")
        self.models: List[str] = items
        self.active_index: int = 0

    @property
    def current_model(self) -> str:
        safe_idx = max(0, min(len(self.models) - 1, self.active_index))
        return self.models[safe_idx]

    @property
    def is_using_fallback(self) -> bool:
        return self.active_index > 0

    def reset(self) -> None:
        self.active_index = 0

    def pin_index(self, idx: int) -> None:
        if 0 <= idx < len(self.models):
            self.active_index = idx

    def candidate_indices(self) -> List[int]:
        safe_idx = max(0, min(len(self.models) - 1, self.active_index))
        return list(range(safe_idx, len(self.models))) + list(range(0, safe_idx))


class ModelChainExecutor:
    """503/5xx/429/404/timeout hatalarında ekrana dokunmadan 600 ms bekleyip sıradaki modele geçer."""

    @staticmethod
    def _sleep_interruptibly(
        delay_sec: float,
        sleep_fn: Callable[[float], None],
        should_abort: Optional[Callable[[], bool]],
    ) -> None:
        remaining = max(0.0, float(delay_sec))
        while remaining > 0.0:
            if should_abort and should_abort():
                raise AgentAbortedError("Durduruldu")
            slice_sec = min(0.05, remaining)
            sleep_fn(slice_sec)
            remaining -= slice_sec
        if should_abort and should_abort():
            raise AgentAbortedError("Durduruldu")

    @staticmethod
    def execute(
        session: ModelChainSession,
        call_model: Callable[[str, Optional[str]], str],
        switch_delay_sec: float = MODEL_SWITCH_DELAY_SEC,
        max_json_retries: int = 1,
        sleep_fn: Callable[[float], None] = time.sleep,
        should_abort: Optional[Callable[[], bool]] = None,
        on_model_switch: Optional[Callable[[str, Optional[int]], None]] = None,
        on_retry_status: Optional[Callable[[str], None]] = None,
        parse_action: Callable[[str], AgentAction] = AgentActionParser.parse_strict,
    ) -> AgentAction:
        candidates = session.candidate_indices()
        last_status_code = 0
        last_error_detail = ""
        all_quota_429 = True

        for idx_pos, model_idx in enumerate(candidates):
            if should_abort and should_abort():
                raise AgentAbortedError("Durduruldu")
            model_name = session.models[model_idx]

            for json_attempt in range(max_json_retries + 1):
                if should_abort and should_abort():
                    raise AgentAbortedError("Durduruldu")
                hint = None if json_attempt == 0 else (
                    "Önceki yanıtın geçerli JSON değildi. Hiçbir açıklama veya markdown eklemeden "
                    "yalnızca geçerli tek bir JSON nesnesi döndür: "
                    '{"plan":[...],"thought":"...","expected_screen":"...","progress":"yaklasiyor","step_label":"...","action":"...","params":{...}}'
                )
                try:
                    raw = call_model(model_name, hint)
                except (AgentAbortedError, FatalApiError):
                    raise
                except HttpRetryableError as exc:
                    if should_abort and should_abort():
                        raise AgentAbortedError("Durduruldu")
                    code = int(exc.status_code)
                    detail = extract_short_server_error(str(exc), f"HTTP {code}")
                    if code != 429 and not (500 <= code <= 599) and code != 404:
                        raise FatalApiError(f"Sunucu yanıt vermedi (HTTP {code}): {detail}") from exc
                    last_status_code = code
                    last_error_detail = detail
                    if code != 429:
                        all_quota_429 = False
                    if idx_pos < len(candidates) - 1:
                        next_model = session.models[candidates[idx_pos + 1]]
                        if on_model_switch:
                            on_model_switch(next_model, code)
                        ModelChainExecutor._sleep_interruptibly(switch_delay_sec, sleep_fn, should_abort)
                    break
                except (TimeoutError, OSError, urllib.error.URLError) as exc:
                    if should_abort and should_abort():
                        raise AgentAbortedError("Durduruldu")
                    all_quota_429 = False
                    last_error_detail = extract_short_server_error(str(exc), "Bağlantı zaman aşımı")
                    if idx_pos < len(candidates) - 1:
                        next_model = session.models[candidates[idx_pos + 1]]
                        if on_model_switch:
                            on_model_switch(next_model, None)
                        ModelChainExecutor._sleep_interruptibly(switch_delay_sec, sleep_fn, should_abort)
                    break

                try:
                    action = parse_action(raw)
                    session.pin_index(model_idx)
                    return action
                except Exception as exc:
                    if should_abort and should_abort():
                        raise AgentAbortedError("Durduruldu")
                    if json_attempt < max_json_retries:
                        if on_retry_status:
                            on_retry_status("Yanıt biçimi düzeltiliyor...")
                    else:
                        raise RuntimeError("Yapay zeka geçerli JSON yanıtı üretemedi.") from exc

        short_detail = last_error_detail or "Sunucu yanıt vermedi"
        if all_quota_429 and last_status_code == 429:
            raise RuntimeError(f"Tüm modeller kota sınırında (HTTP 429): {short_detail}")
        if last_status_code > 0:
            raise RuntimeError(f"Tüm modeller yanıt vermedi (HTTP {last_status_code}): {short_detail}")
        raise RuntimeError(f"Tüm modeller yanıt vermedi (Ağ/Zaman aşımı): {short_detail}")


@dataclass
class DesktopObstacleContext:
    needs_direct_handoff: bool
    code: str
    message: str


class DesktopObstacleDetector:
    _UAC_KEYWORDS = (
        "windows guvenligi",
        "windows security",
        "kullanici hesabi denetimi",
        "user account control",
    )
    _AUTH_KEYWORDS = (
        "oturum ac",
        "sign in",
        "log in",
        "login",
        "captcha",
        "recaptcha",
        "hcaptcha",
        "parola",
        "sifre",
        "password",
        "dogrulama",
        "verification",
        "2fa",
        "otp",
    )

    @classmethod
    def detect_window_context(cls, window_title: str) -> Optional[DesktopObstacleContext]:
        folded = TurkishText.fold_tr_words(window_title or "")
        if not folded:
            return None
        if any(k in folded for k in cls._UAC_KEYWORDS):
            return DesktopObstacleContext(
                needs_direct_handoff=True,
                code="uac_security",
                message="🔐 Windows güvenlik / UAC penceresi algılandı. İşlemi tamamlayıp 'Devam Et'e bas.",
            )
        if any(k in folded for k in cls._AUTH_KEYWORDS):
            return DesktopObstacleContext(
                needs_direct_handoff=False,
                code="auth_or_captcha",
                message=(
                    "Güvenlik/Oturum Penceresi İpucu: Aktif pencere başlığı şifre, 2FA, oturum açma veya "
                    "CAPTCHA içeriyor olabilir. Rastgele tıklama yapma; şifre/CAPTCHA gerekiyorsa ask_user ile kullanıcıya devret."
                ),
            )
        return None


@dataclass
class DesktopNavDecision:
    allowed: bool
    warning_for_prompt: Optional[str] = None
    log_note: Optional[str] = None


class DesktopNavigationGuard:
    """Açık uygulamaya tekrar open_app çağırmayı ve çık-gir döngüsünü engeller."""

    _APP_TITLE_HINTS: Dict[str, Tuple[str, ...]] = {
        "not defteri": ("notepad", "not defteri"),
        "notepad": ("notepad", "not defteri"),
        "hesap makinesi": ("calculator", "hesap makinesi"),
        "calculator": ("calculator", "hesap makinesi"),
        "chrome": ("google chrome", "chrome"),
        "edge": ("microsoft edge", "edge"),
        "ayarlar": ("settings", "ayarlar"),
        "settings": ("settings", "ayarlar"),
        "dosya gezgini": ("file explorer", "dosya gezgini", "explorer"),
        "explorer": ("file explorer", "dosya gezgini", "explorer"),
        "spotify": ("spotify",),
        "whatsapp": ("whatsapp",),
        "telegram": ("telegram",),
        "discord": ("discord",),
    }

    def __init__(self) -> None:
        self._open_counts: Dict[str, int] = {}

    def _window_matches_app(self, requested_app: str, window_title: str) -> bool:
        req = TurkishText.fold_tr_words(requested_app)
        win = TurkishText.fold_tr_words(window_title)
        if not req or not win:
            return False
        for key, hints in self._APP_TITLE_HINTS.items():
            if key in req or req in key:
                if any(h in win for h in hints):
                    return True
        return len(req) >= 4 and req in win

    def evaluate_open_app(self, requested_app: str, window_title: str) -> DesktopNavDecision:
        key = TurkishText.fold_tr_words(requested_app)
        if not key:
            return DesktopNavDecision(allowed=True)
        if self._window_matches_app(requested_app, window_title):
            return DesktopNavDecision(
                allowed=False,
                warning_for_prompt=(
                    f"UYARI: '{requested_app}' zaten ön planda ('{window_title[:40]}')! "
                    "Aynı uygulamayı tekrar open_app ile açma; mevcut penceredeki öğeye tıkla veya Ctrl+F/Ctrl+L kullan."
                ),
                log_note=f"{key} zaten ön planda",
            )
        count = self._open_counts.get(key, 0)
        if count >= 2:
            return DesktopNavDecision(
                allowed=False,
                warning_for_prompt=(
                    f"UYARI: '{requested_app}' bu görevde zaten {count} kez açıldı; çık-gir döngüsünü önlemek için tekrar open_app engellendi."
                ),
                log_note=f"{key} {count}x açıldı",
            )
        return DesktopNavDecision(allowed=True)

    def record_open_app(self, requested_app: str) -> None:
        key = TurkishText.fold_tr_words(requested_app)
        if key:
            self._open_counts[key] = self._open_counts.get(key, 0) + 1

    def reset_on_user_steering(self) -> None:
        self._open_counts.clear()


@dataclass
class DesktopRecoveryDecision:
    allow_execution: bool
    warning_for_prompt: Optional[str] = None
    escalate_to_handoff: bool = False
    log_note: Optional[str] = None


class DesktopRecoveryPlanner:
    """Masaüstü kademeli kurtarma (Loop Breaker + Reflection + Salınım Tespiti)."""

    _EXEMPT_ACTIONS = {"done", "ask_user", "annotate_screen", "clear_annotations"}

    def __init__(self) -> None:
        self.last_expected_screen: str = ""
        self.last_executed_action: str = ""
        self.no_progress_streak: int = 0
        self.blocked_on_current_screen: int = 0
        self._recent_sigs: List[str] = []
        self._screen_action_counts: Dict[str, int] = {}

    def observe_new_screen(self, screen_sig: str, screen_changed: bool, previous_progress: str) -> None:
        self._recent_sigs.append(screen_sig)
        if len(self._recent_sigs) > 6:
            self._recent_sigs = self._recent_sigs[-6:]

        norm_prog = TurkishText.fold_tr_words(previous_progress or "")
        if not screen_changed or norm_prog in {"ayni", "uzaklasti"}:
            self.no_progress_streak += 1
        else:
            self.no_progress_streak = 0

        if screen_changed:
            self.blocked_on_current_screen = 0

    def has_ping_pong_oscillation(self) -> bool:
        if len(self._recent_sigs) < 4:
            return False
        s1, s2, s3, s4 = self._recent_sigs[-4:]
        return s1 != s2 and s1 == s3 and s2 == s4

    def _build_tier_hint(self, unchanged_count: int) -> Optional[str]:
        if unchanged_count >= 3 or self.no_progress_streak >= 4:
            return (
                f"KRİZ KURTARMA (Katman 3 - Devir): {unchanged_count} adımdır ekran değişmedi / ilerleme yok. "
                "Popup için Esc, arama için Ctrl+F/Ctrl+L işe yaramıyorsa ask_user ile kullanıcıya devret."
            )
        if unchanged_count >= 2 or self.no_progress_streak >= 2:
            return (
                "KRİZ KURTARMA (Katman 2 - Strateji Değişimi): Önceki yöntem ilerlemiyor. "
                "Popup/diyalog için Esc, tarayıcı/belgede arama için Ctrl+F veya Ctrl+L, liste için scroll dene."
            )
        if unchanged_count == 1:
            if self.last_executed_action == "click":
                return (
                    "KURTARMA (Katman 1 - Yöntem Değiştir): click ekranı değiştirmedi; "
                    "double_click, hafif kaydırılmış koordinat, Esc (popup varsa) veya Ctrl+F/Ctrl+L dene."
                )
            if self.last_executed_action == "type_text":
                return (
                    "KURTARMA (Katman 1 - Yöntem Değiştir): type_text ekranı değiştirmedi; "
                    "önce click_and_type ile kutuya odaklan."
                )
            return (
                "KURTARMA (Katman 1 - Yöntem Değiştir): Son aksiyon ekranı değiştirmedi; "
                "aynı adımı tekrarlamak yerine alternatif yöntem veya kısayol dene."
            )
        return None

    def build_prompt_recovery_context(
        self,
        unchanged_count: int,
        obstacle_hint: Optional[str] = None,
    ) -> Optional[str]:
        parts: List[str] = []
        if self.last_expected_screen:
            parts.append(
                f"Önceki Beklenen Ekran (expected_screen): '{self.last_expected_screen}' -> "
                "Gerçek ekranla (actual_screen) karşılaştır; uyuşmuyorsa uygulamadan çık-gir yapmadan toparla."
            )
        if obstacle_hint:
            parts.append(obstacle_hint)
        if self.has_ping_pong_oscillation():
            parts.append(
                "KRİZ KURTARMA (Salınım Döngüsü): İki ekran arasında gidip geliyorsun! "
                "Aynı geçişi tekrarlama; Esc, Ctrl+F/Ctrl+L veya farklı menü yoluna geç."
            )
        tier = self._build_tier_hint(unchanged_count)
        if tier:
            parts.append(tier)
        return "\n".join(parts) if parts else None

    def evaluate_before_execution(
        self,
        screen_sig: str,
        action_name: str,
        action_sig: str,
        unchanged_count: int,
    ) -> DesktopRecoveryDecision:
        norm = (action_name or "").strip().lower()
        if norm in self._EXEMPT_ACTIONS:
            return DesktopRecoveryDecision(allow_execution=True)

        key = f"{screen_sig}||{action_sig}"
        prior = self._screen_action_counts.get(key, 0)
        should_block = prior >= 2 or (unchanged_count >= 1 and prior >= 1 and norm != "wait")
        if not should_block:
            return DesktopRecoveryDecision(allow_execution=True)

        self.blocked_on_current_screen += 1
        escalate = self.blocked_on_current_screen >= 2 or unchanged_count >= 3
        warning = self._build_tier_hint(max(unchanged_count, 3 if escalate else 1))
        note = "aynı ekran+aksiyon 2+ kez denendi" if prior >= 2 else "değişmeyen ekranda tekrar aksiyon engellendi"
        return DesktopRecoveryDecision(
            allow_execution=False,
            warning_for_prompt=warning,
            escalate_to_handoff=escalate,
            log_note=note,
        )

    def record_executed(
        self,
        screen_sig: str,
        action_name: str,
        action_sig: str,
        expected_screen: str,
    ) -> None:
        key = f"{screen_sig}||{action_sig}"
        self._screen_action_counts[key] = self._screen_action_counts.get(key, 0) + 1
        self.last_executed_action = (action_name or "").strip().lower()
        self.last_expected_screen = (expected_screen or "").strip()

    def reset_on_user_steering_or_handoff(self) -> None:
        self.no_progress_streak = 0
        self.blocked_on_current_screen = 0
        self._recent_sigs.clear()
        self._screen_action_counts.clear()
        self.last_expected_screen = ""


# ---------------------------------------------------------------------------
# Gemini Desktop İstemcisi (Think -> Plan -> Act -> Verify + Model Chain)
# ---------------------------------------------------------------------------

SYSTEM_PROMPT = """Sen Özay Skydive adlı Windows PC ekran kontrol ve öğretici ajanısın.
Her adımda ekran görüntüsünü analiz edip Think -> Plan -> Act -> Verify döngüsüyle ilerlersin.

ÇIKTI FORMATI — Yalnızca geçerli tek bir JSON nesnesi döndür (markdown/ek metin yok):
{
  "plan": ["Adım 1...", "Adım 2..."],
  "thought": "Ekranda ne görüyorum, önceki adım oldu mu, en doğru sonraki adım ne?",
  "expected_screen": "Bu aksiyondan sonra beklenen ekran / sonuç",
  "progress": "yaklasiyor|ayni|uzaklasti|tamamlandi",
  "step_label": "Pill üzerinde gösterilecek kısa Türkçe durum",
  "action": "aksiyon_adi",
  "params": {}
}

KOORDİNAT SİSTEMİ: Tüm ekran koordinatları 0..1000 aralığında normalize edilmiştir (0,0 sol üst, 1000,1000 sağ alt).

DESTEKLENEN AKSİYONLAR:
- click: {"x": 500, "y": 500}
- double_click: {"x": 500, "y": 500}
- right_click: {"x": 500, "y": 500}
- move_to: {"x": 500, "y": 500}
- drag_to: {"x1": 200, "y1": 200, "x2": 600, "y2": 600}
- click_and_type: {"x": 500, "y": 120, "text": "aranacak metin", "clear_first": false, "submit": true}
- type_text: {"text": "Türkçe metin", "clear_first": false, "submit": false}
- clear_text: {}
- press_key: {"key": "enter"|"escape"|"tab"|"backspace"|"delete"|"space"|"up"|"down"|"left"|"right"|"win"}
- hotkey: {"keys": ["ctrl", "l"]}
- scroll: {"x": 500, "y": 500, "direction": "down"|"up", "amount": 5}
- open_app: {"app": "not defteri|hesap makinesi|chrome|ayarlar|explorer|spotify|whatsapp|..."}
- open_url: {"url": "https://..."}
- capture_shot: {}
- annotate_screen: {"shape": "circle"|"arrow"|"highlight"|"callout", "x": 500, "y": 500, "x2": -1, "y2": -1, "radius": 75, "label": "Kısa Türkçe açıklama", "color": "#38BDF8", "text_color": "#F8FAFC", "bg_color": "#0F172A", "clear_previous": true, "duration_ms": 15000} (çoklu çizim için "annotations": [...] dizisi desteklenir)
- clear_annotations: {}
- wait: {"duration_ms": 1000}
- ask_user: {"question": "Net Türkçe soru"}
- done: {"step_label": "Kısa Türkçe sonuç özeti"}

KESİN KURALLAR:
1) Gerçek doğrulama (Completion Gate): Hedef ekranda gerçekten doğrulanmadan asla done dönme.
2) Güvenlik: Mesaj/e-posta gönderme, dosya silme, ödeme veya kritik onay butonlarına basmadan önce params.confirm_required=true ve params.confirm_text="Açık Türkçe onay sorusu" ekle.
3) Öğretici Mod: Kullanıcı "bana göster", "nasıl yapılır", "nereden açılır", "işaretle", "öğret" derse hedefe KENDİN TIKLAMA; ilgili ekrana kadar git, annotate_screen ile daire/ok/vurgu/açıklama balonu çiz ve ardından done dön ki çizim ekranda kalsın. Kullanıcı renk isterse text_color, bg_color ve color alanlarını ayarla.
4) Çalışırken Araya Girme: "Kullanıcının Canlı Yönlendirmesi" geldiyse görevi sıfırlamadan yeni talimatı aktif plana entegre et.
5) Kendini düzeltme: Kullanıcı "ahh, pardon, yok, hayır, dur, vazgeçtim, değil" derse yalnızca son düzeltilmiş isteği uygula.
6) Takılma koruması: Ekran değişmedi uyarısı gelirse aynı aksiyonu tekrarlama; farklı koordinat, kaydırma veya kısayol dene.
7) Popup / Reklam Kurtarma: Beklenmedik popup, reklam, çerez veya modal çıkarsa önce Escape veya kapat/atla butonunu dene.
8) Kademeli Krizden Çıkma (Loop Breaker): click ekranı değiştirmediyse aynı yeri tekrar tıklama; double_click, kaydırılmış koordinat, Ctrl+F/Ctrl+L arama veya scroll dene; hala ilerleme yoksa ask_user ile kullanıcıya devret.
9) expected_screen vs actual_screen & Çık-Gir Engeli: Her adımda expected_screen ve progress (yaklasiyor|ayni|uzaklasti|tamamlandi) doldur. Sonraki turda önceki beklentiyi gerçek ekranla karşılaştır; yanlış ekrandaysan açık uygulamayı tekrar open_app ile açmadan içeriden toparla.
10) Çözülemeyen Engel Devri (Takeover Handoff): CAPTCHA, şifre, 2FA/OTP, UAC/Windows Güvenliği penceresi veya belirsiz seçim çıkarsa asla tahmin yürütme; ask_user ile kontrolü kullanıcıya devret ve kullanıcı tamamlayınca aynı görevden devam et.
11) Klavye Kısayolları Önceliği: Aranan metin veya sayfa yoksa sonsuz kaydırmak yerine Ctrl+F (sayfa içi bul) veya Ctrl+L (adres çubuğu) kullan.
"""


def capture_screen_jpeg_in_memory(bounds: Tuple[int, int, int, int]) -> Tuple[bytes, str]:
    """Ekranı RAM içinde yakalar, max 720px JPEG (%72) bytes ve 16x16 görsel hash döndürür (diske yazmaz)."""
    if _mss is None or Image is None:
        raise RuntimeError("Ekran yakalama için 'mss' ve 'Pillow' paketleri gerekli.")
    left, top, width, height = bounds
    monitor = {"left": left, "top": top, "width": width, "height": height}
    with _mss.mss() as sct:
        shot = sct.grab(monitor)
        img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")

    small_gray = img.convert("L").resize((16, 16))
    pixel_data = (
        small_gray.get_flattened_data()
        if hasattr(small_gray, "get_flattened_data")
        else small_gray.getdata()
    )
    visual_hash = compute_visual_grid_hash(list(pixel_data))

    if img.width > CAPTURE_MAX_WIDTH:
        ratio = CAPTURE_MAX_WIDTH / float(img.width)
        new_h = max(1, int(round(img.height * ratio)))
        img = img.resize((CAPTURE_MAX_WIDTH, new_h), Image.Resampling.LANCZOS)

    buf = io.BytesIO()
    try:
        img.save(buf, format="JPEG", quality=CAPTURE_JPEG_QUALITY, optimize=True)
        return buf.getvalue(), visual_hash
    finally:
        buf.close()


class GeminiDesktopClient:
    def __init__(
        self,
        config: AppConfig,
        api_base_url: str = "https://generativelanguage.googleapis.com/v1beta/models",
    ) -> None:
        self.config = config
        self.api_base_url = api_base_url.rstrip("/")
        self.model_session = ModelChainSession(build_model_chain(config.model))

    def reset_model_session(self) -> None:
        self.model_session = ModelChainSession(build_model_chain(self.config.model))

    def _build_prompt(
        self,
        goal: str,
        step: int,
        max_steps: int,
        window_title: str,
        current_plan: Sequence[str],
        completed_steps: Sequence[str],
        steering_instructions: Sequence[str],
        active_annotations: int,
        stuck_warning: Optional[str],
        recovery_hint: Optional[str],
        json_repair_hint: Optional[str],
    ) -> str:
        lines = [
            f"Kullanıcının Tam Komutu: {goal}",
            f"Adım: {step}/{max_steps}",
            f"Aktif Pencere: {window_title or 'Bilinmiyor'}",
            f"Ekrandaki Aktif Çizim Sayısı: {active_annotations}",
        ]
        if self.config.custom_instructions:
            lines.append(f"Özel Kullanıcı Talimatı: {self.config.custom_instructions}")
        if steering_instructions:
            lines.append("Kullanıcının Canlı Yönlendirmesi (hemen uygula, görevi sıfırlama):")
            for st in steering_instructions:
                lines.append(f"  - {st}")
        if current_plan:
            lines.append("Mevcut Plan: " + " -> ".join(current_plan))
        if completed_steps:
            lines.append("Tamamlanan Son Adımlar:")
            for item in completed_steps[-8:]:
                lines.append(f"  - {item}")
        if stuck_warning:
            lines.append(stuck_warning)
        if recovery_hint:
            lines.append(recovery_hint)
        if json_repair_hint:
            lines.append(json_repair_hint)
        return "\n".join(lines)

    def _post_gemini(self, payload: Dict[str, Any], model_name: Optional[str] = None) -> str:
        api_key = self.config.api_key.strip()
        if not api_key:
            raise FatalApiError("API anahtarı eksik. Ayarlardan (⚙) anahtarınızı girin.")
        model = sanitize_model(model_name or self.model_session.current_model)
        url = f"{self.api_base_url}/{model}:generateContent?key={api_key}"
        body_bytes = json.dumps(payload, ensure_ascii=False).encode("utf-8")

        if _requests is not None:
            try:
                resp = _requests.post(
                    url,
                    data=body_bytes,
                    headers={"Content-Type": "application/json"},
                    timeout=35,
                )
            except _requests.exceptions.Timeout as exc:
                raise TimeoutError("Gemini yanıt süresi aşıldı.") from exc
            except _requests.exceptions.RequestException as exc:
                raise OSError(f"Ağ hatası: {exc}") from exc
            status = resp.status_code
            text = resp.text
        else:
            req = urllib.request.Request(
                url,
                data=body_bytes,
                headers={"Content-Type": "application/json"},
                method="POST",
            )
            try:
                with urllib.request.urlopen(req, timeout=35) as resp:
                    status = int(resp.status)
                    text = resp.read().decode("utf-8", errors="replace")
            except urllib.error.HTTPError as exc:
                status = int(exc.code)
                text = exc.read().decode("utf-8", errors="replace")

        if status == 429 or 500 <= status <= 599 or status == 404:
            detail = extract_short_server_error(text, f"HTTP {status}")
            raise HttpRetryableError(status, detail)
        if status in (401, 403):
            detail = extract_short_server_error(text, "Yetkisiz istek")
            raise FatalApiError(f"API anahtarı reddedildi veya yetkisiz (HTTP {status}): {detail}")
        if status >= 400:
            detail = extract_short_server_error(text, f"HTTP {status}")
            raise FatalApiError(f"Gemini isteği başarısız (HTTP {status}): {detail}")

        try:
            data = json.loads(text)
        except Exception as exc:
            raise HttpRetryableError(502, "Sunucu geçersiz JSON gövdesi döndürdü") from exc
        if not isinstance(data, dict):
            raise HttpRetryableError(502, "Sunucu geçersiz JSON kökü döndürdü")
        embedded_error = data.get("error")
        if isinstance(embedded_error, dict):
            err_code = int(embedded_error.get("code") or 0)
            err_msg = extract_short_server_error(json.dumps(embedded_error, ensure_ascii=False), f"HTTP {err_code}")
            if err_code == 429 or 500 <= err_code <= 599 or err_code == 404:
                raise HttpRetryableError(err_code, err_msg)
            if err_code in (401, 403):
                raise FatalApiError(f"API anahtarı reddedildi veya yetkisiz (HTTP {err_code}): {err_msg}")
            if err_code > 0:
                raise FatalApiError(f"Gemini isteği başarısız (HTTP {err_code}): {err_msg}")
        candidates = data.get("candidates") or []
        if not candidates or not isinstance(candidates[0], dict):
            raise HttpRetryableError(502, "Gemini boş yanıt döndürdü.")
        content = candidates[0].get("content") or {}
        parts = content.get("parts") or [] if isinstance(content, dict) else []
        texts = [p.get("text", "") for p in parts if isinstance(p, dict) and p.get("text")]
        if not texts:
            raise HttpRetryableError(502, "Gemini metin çıktısı üretmedi.")
        return "\n".join(texts)

    def request_next_action(
        self,
        goal: str,
        step: int,
        max_steps: int,
        jpeg_bytes: bytes,
        window_title: str,
        current_plan: Sequence[str],
        completed_steps: Sequence[str],
        steering_instructions: Sequence[str],
        active_annotations: int,
        stuck_warning: Optional[str],
        recovery_hint: Optional[str] = None,
        should_abort: Optional[Callable[[], bool]] = None,
        on_model_switch: Optional[Callable[[str, Optional[int]], None]] = None,
        on_retry_status: Optional[Callable[[str], None]] = None,
    ) -> AgentAction:
        b64_img = base64.b64encode(jpeg_bytes).decode("ascii")

        def _invoke(model_name: str, repair_hint: Optional[str]) -> str:
            prompt_text = self._build_prompt(
                goal=goal,
                step=step,
                max_steps=max_steps,
                window_title=window_title,
                current_plan=current_plan,
                completed_steps=completed_steps,
                steering_instructions=steering_instructions,
                active_annotations=active_annotations,
                stuck_warning=stuck_warning,
                recovery_hint=recovery_hint,
                json_repair_hint=repair_hint,
            )
            payload = {
                "systemInstruction": {"parts": [{"text": SYSTEM_PROMPT}]},
                "contents": [
                    {
                        "role": "user",
                        "parts": [
                            {"text": prompt_text},
                            {"inlineData": {"mimeType": "image/jpeg", "data": b64_img}},
                        ],
                    }
                ],
                "generationConfig": {
                    "temperature": 0.15,
                    "maxOutputTokens": 1024,
                    "responseMimeType": "application/json",
                },
            }
            return self._post_gemini(payload, model_name=model_name)

        try:
            return ModelChainExecutor.execute(
                session=self.model_session,
                call_model=_invoke,
                switch_delay_sec=MODEL_SWITCH_DELAY_SEC,
                should_abort=should_abort,
                on_model_switch=on_model_switch,
                on_retry_status=on_retry_status,
            )
        finally:
            del b64_img


# ---------------------------------------------------------------------------
# Türkçe Karakter Güvenli Yazma & Masaüstü Yürütücü
# ---------------------------------------------------------------------------

def safe_paste_text(
    text: str,
    clear_first: bool = False,
    submit: bool = False,
    copy_fn: Optional[Callable[[str], None]] = None,
    paste_get_fn: Optional[Callable[[], str]] = None,
    hotkey_fn: Optional[Callable[..., None]] = None,
    press_fn: Optional[Callable[[str], None]] = None,
    sleep_fn: Callable[[float], None] = time.sleep,
    schedule_fn: Optional[Callable[[float, Callable[[], None]], None]] = None,
) -> None:
    """Türkçe karakterleri (ğüşiöçĞÜŞİÖÇ) bozmadan pyperclip + Ctrl+V ile yazar ve panoyu geri yükler."""
    if copy_fn is None or paste_get_fn is None:
        if _pyperclip is None:
            raise RuntimeError("Türkçe metin yazma için 'pyperclip' paketi gerekli.")
        copy_fn = copy_fn or _pyperclip.copy
        paste_get_fn = paste_get_fn or _pyperclip.paste

    if hotkey_fn is None or press_fn is None:
        import pyautogui
        hotkey_fn = hotkey_fn or pyautogui.hotkey
        press_fn = press_fn or pyautogui.press

    prev_clipboard = ""
    has_prev = False
    try:
        prev_clipboard = paste_get_fn()
        has_prev = True
    except Exception:
        has_prev = False

    def _restore() -> None:
        if has_prev:
            try:
                copy_fn(prev_clipboard)
            except Exception:
                pass

    try:
        if clear_first:
            hotkey_fn("ctrl", "a")
            sleep_fn(0.05)
            press_fn("backspace")
            sleep_fn(0.05)

        copy_fn(text)
        sleep_fn(0.06)
        hotkey_fn("ctrl", "v")
        if submit:
            sleep_fn(0.18)
            press_fn("enter")
    finally:
        if schedule_fn is not None:
            schedule_fn(CLIPBOARD_RESTORE_DELAY_SEC, _restore)
        else:
            timer = threading.Timer(CLIPBOARD_RESTORE_DELAY_SEC, _restore)
            timer.daemon = True
            timer.start()


class DesktopExecutor:
    """Windows fare, klavye, uygulama ve pano aksiyonlarını güvenli şekilde yürütür."""

    def __init__(
        self,
        takeover: UserTakeoverDetector,
        bounds_provider: Callable[[], Tuple[int, int, int, int]],
        overlay_callback: Callable[[List[ScreenAnnotation]], None],
        clear_overlay_callback: Callable[[], None],
        capture_temp_shot_fn: Callable[[], Optional[str]],
    ) -> None:
        self.takeover = takeover
        self.bounds_provider = bounds_provider
        self.overlay_callback = overlay_callback
        self.clear_overlay_callback = clear_overlay_callback
        self.capture_temp_shot_fn = capture_temp_shot_fn

    def _load_pyautogui(self):
        import pyautogui
        pyautogui.FAILSAFE = True
        pyautogui.PAUSE = 0.04
        return pyautogui

    def _move_to_px(self, px: int, py: int, speed: ActionSpeedProfile) -> None:
        pag = self._load_pyautogui()
        self.takeover.mark_agent_move((px, py), speed.move_duration)
        pag.moveTo(px, py, duration=speed.move_duration)
        self.takeover.mark_agent_move((px, py), 0.15)

    def execute_local_shortcut(self, raw_cmd: str) -> Optional[str]:
        """Kısa ve tek niyetli uygulama açma komutlarını 0 ms API maliyetiyle yürütür."""
        if not LocalShortcutGuard.is_eligible_for_local_shortcut(raw_cmd):
            return None
        folded = TurkishText.fold_tr_words(raw_cmd)
        if not folded.endswith(" ac") and not folded.startswith("ac "):
            return None
        target = folded.removesuffix(" ac").removeprefix("ac ").strip()
        if target in WINDOWS_APP_ALIASES:
            self.open_app(target)
            return f"{target.title()} açıldı."
        return None

    def open_app(self, app_name: str) -> str:
        folded = TurkishText.fold_tr_words(app_name)
        target = WINDOWS_APP_ALIASES.get(folded, app_name.strip())
        if not target:
            raise RuntimeError("Açılacak uygulama belirtilmedi.")

        if target.startswith(("http://", "https://", "ms-settings:", "spotify:", "whatsapp:")):
            if sys.platform == "win32":
                os.startfile(target)  # type: ignore[attr-defined]
            else:
                webbrowser.open(target)
            return f"Uygulama/bağlantı açıldı: {target}"

        if sys.platform == "win32":
            try:
                os.startfile(target)  # type: ignore[attr-defined]
                return f"Uygulama açıldı: {target}"
            except Exception:
                pass
            found = shutil.which(target) or shutil.which(f"{target}.exe")
            if found:
                subprocess.Popen([found])
                return f"Uygulama açıldı: {target}"
            # Windows Başlat menüsünden ara
            pag = self._load_pyautogui()
            self.takeover.mark_agent_key(1.2)
            pag.press("win")
            time.sleep(0.35)
            safe_paste_text(app_name.strip(), clear_first=False, submit=True)
            return f"Başlat menüsünden arandı: {app_name}"
        return f"Desteklenmeyen platformda açma isteği: {target}"

    def execute(self, action: AgentAction, speed: ActionSpeedProfile) -> str:
        if speed.pre_pause_sec > 0:
            time.sleep(speed.pre_pause_sec)

        bounds = self.bounds_provider()
        act = action.action

        if act == "click":
            px, py = NormalizedCoords.to_pixel(action.x, action.y, bounds)
            self._move_to_px(px, py, speed)
            pag = self._load_pyautogui()
            self.takeover.mark_agent_move((px, py), 0.25)
            pag.click(px, py)
            return f"Tıklandı ({action.x},{action.y})"

        if act == "double_click":
            px, py = NormalizedCoords.to_pixel(action.x, action.y, bounds)
            self._move_to_px(px, py, speed)
            pag = self._load_pyautogui()
            self.takeover.mark_agent_move((px, py), 0.30)
            pag.doubleClick(px, py)
            return f"Çift tıklandı ({action.x},{action.y})"

        if act == "right_click":
            px, py = NormalizedCoords.to_pixel(action.x, action.y, bounds)
            self._move_to_px(px, py, speed)
            pag = self._load_pyautogui()
            self.takeover.mark_agent_move((px, py), 0.25)
            pag.rightClick(px, py)
            return f"Sağ tıklandı ({action.x},{action.y})"

        if act == "move_to":
            px, py = NormalizedCoords.to_pixel(action.x, action.y, bounds)
            self._move_to_px(px, py, speed)
            return f"İmleç taşındı ({action.x},{action.y})"

        if act == "drag_to":
            sx, sy = NormalizedCoords.to_pixel(action.x1 if action.x1 >= 0 else action.x, action.y1 if action.y1 >= 0 else action.y, bounds)
            ex, ey = NormalizedCoords.to_pixel(action.x2 if action.x2 >= 0 else action.x, action.y2 if action.y2 >= 0 else action.y, bounds)
            self._move_to_px(sx, sy, speed)
            pag = self._load_pyautogui()
            self.takeover.mark_agent_move((ex, ey), max(0.35, speed.move_duration * 1.5))
            pag.dragTo(ex, ey, duration=max(0.20, speed.move_duration * 1.4))
            return f"Sürüklendi ({action.x1},{action.y1} → {action.x2},{action.y2})"

        if act == "click_and_type":
            px, py = NormalizedCoords.to_pixel(action.x, action.y, bounds)
            self._move_to_px(px, py, speed)
            pag = self._load_pyautogui()
            self.takeover.mark_agent_move((px, py), 0.30)
            pag.click(px, py)
            time.sleep(0.18)
            self.takeover.mark_agent_key(0.9)
            safe_paste_text(action.text, clear_first=action.clear_first, submit=action.submit)
            return f"Yazıldı: '{action.text[:40]}'"

        if act == "type_text":
            self.takeover.mark_agent_key(0.9)
            safe_paste_text(action.text, clear_first=action.clear_first, submit=action.submit)
            return f"Yazıldı: '{action.text[:40]}'"

        if act == "clear_text":
            pag = self._load_pyautogui()
            self.takeover.mark_agent_key(0.5)
            pag.hotkey("ctrl", "a")
            time.sleep(0.05)
            pag.press("backspace")
            return "Metin alanı temizlendi"

        if act == "press_key":
            key = action.key.strip().lower()
            if not key:
                return "Tuş belirtilmedi"
            pag = self._load_pyautogui()
            self.takeover.mark_agent_key(0.45)
            pag.press(key)
            return f"Tuş basıldı: {key}"

        if act == "hotkey":
            if not action.keys:
                return "Kısayol tuşları belirtilmedi"
            pag = self._load_pyautogui()
            self.takeover.mark_agent_key(0.55)
            pag.hotkey(*action.keys)
            return f"Kısayol: {'+'.join(action.keys)}"

        if act == "scroll":
            px, py = NormalizedCoords.to_pixel(action.x, action.y, bounds)
            pag = self._load_pyautogui()
            clicks = action.amount * 120
            if action.direction in {"down", "asagi", "aşağı"}:
                clicks = -abs(clicks)
            else:
                clicks = abs(clicks)
            self.takeover.mark_agent_move((px, py), 0.25)
            pag.scroll(clicks, x=px, y=py)
            return f"Kaydırıldı: {action.direction}"

        if act == "open_app":
            return self.open_app(action.app or action.text)

        if act == "open_url":
            url = (action.url or action.text).strip()
            if not url:
                raise RuntimeError("URL belirtilmedi.")
            if not url.startswith(("http://", "https://")):
                url = f"https://{url}"
            webbrowser.open(url)
            return f"Bağlantı açıldı: {url}"

        if act == "capture_shot":
            path = self.capture_temp_shot_fn()
            return "Ekran görüntüsü geçici hafızaya kaydedildi." if path else "Ekran görüntüsü alınamadı."

        if act == "annotate_screen":
            self.overlay_callback(action.annotations)
            return f"Ekranda {len(action.annotations)} çizim gösterildi."

        if act == "clear_annotations":
            self.clear_overlay_callback()
            return "Ekran çizimleri temizlendi."

        if act == "wait":
            time.sleep(min(5.0, max(0.2, action.duration_ms / 1000.0)))
            return f"{action.duration_ms} ms beklendi"

        return f"Bilinmeyen aksiyon atlandı: {act}"


# ---------------------------------------------------------------------------
# RAM İçi Türkçe Ses Tanıma (sounddevice + numpy -> AudioData, diskte dosya yok)
# ---------------------------------------------------------------------------

class TurkishVoiceListener:
    """2.4 sn sabırlı sessizlik beklemesiyle RAM içi Türkçe ses tanıma."""

    SAMPLE_RATE = 16000
    BLOCK_MS = 100

    def __init__(self) -> None:
        self._cancel_event = threading.Event()

    def cancel(self) -> None:
        self._cancel_event.set()

    def listen_once(
        self,
        on_status: Callable[[str], None],
        max_duration_sec: float = 20.0,
        silence_threshold: float = 0.012,
    ) -> str:
        self._cancel_event.clear()
        if _sr is None:
            raise RuntimeError("Sesli komut için 'SpeechRecognition' paketi gerekli.")

        recognizer = _sr.Recognizer()

        # Öncelik: sounddevice + numpy (Windows Python 3.10-3.13 C++ Build Tools gerektirmez)
        if _sounddevice is not None and _np is not None:
            block_size = int(self.SAMPLE_RATE * self.BLOCK_MS / 1000)
            chunks: List[bytes] = []
            speech_started = False
            silence_elapsed = 0.0
            total_elapsed = 0.0
            on_status("🎤 Dinliyorum... (konuş bitince 2.4 sn bekle)")

            def _cb(indata, frames, time_info, status):
                nonlocal speech_started, silence_elapsed, total_elapsed
                if self._cancel_event.is_set():
                    return
                total_elapsed += frames / float(self.SAMPLE_RATE)
                samples = indata[:, 0] if indata.ndim > 1 else indata
                rms = float(_np.sqrt(_np.mean(samples * samples)))
                if rms >= silence_threshold:
                    speech_started = True
                    silence_elapsed = 0.0
                elif speech_started:
                    silence_elapsed += frames / float(self.SAMPLE_RATE)
                pcm16 = (_np.clip(samples, -1.0, 1.0) * 32767.0).astype("<i2").tobytes()
                chunks.append(pcm16)

            try:
                with _sounddevice.InputStream(
                    samplerate=self.SAMPLE_RATE,
                    channels=1,
                    dtype="float32",
                    blocksize=block_size,
                    callback=_cb,
                ):
                    while not self._cancel_event.is_set():
                        time.sleep(0.08)
                        if speech_started and silence_elapsed >= PATIENT_SILENCE_SEC:
                            break
                        if not speech_started and total_elapsed >= 8.0:
                            break
                        if total_elapsed >= max_duration_sec:
                            break
            except Exception as exc:
                raise RuntimeError(f"Mikrofon açılamadı: {exc}") from exc

            if self._cancel_event.is_set() or not speech_started or not chunks:
                chunks.clear()
                return ""

            pcm_data = b"".join(chunks)
            chunks.clear()
            audio_data = _sr.AudioData(pcm_data, self.SAMPLE_RATE, 2)
        else:
            # Yedek: PyAudio varsa SpeechRecognition Microphone
            recognizer.pause_threshold = PATIENT_SILENCE_SEC
            on_status("🎤 Dinliyorum...")
            with _sr.Microphone() as source:
                audio_data = recognizer.listen(source, timeout=8, phrase_time_limit=max_duration_sec)
            if self._cancel_event.is_set():
                return ""

        on_status("🧠 Ses yazıya çevriliyor...")
        try:
            raw_text = recognizer.recognize_google(audio_data, language="tr-TR")
            return TurkishText.resolve_self_correction(raw_text)
        except _sr.UnknownValueError:
            return ""
        except Exception as exc:
            raise RuntimeError(f"Ses tanıma hatası: {exc}") from exc
        finally:
            del audio_data


# ---------------------------------------------------------------------------
# Tıklamayı Arkaya Geçiren Şeffaf Öğretici Mod Katmanı
# ---------------------------------------------------------------------------

class AnnotationOverlayWindow:
    """Windows WS_EX_LAYERED | WS_EX_TRANSPARENT tıklamayı geçiren çizim katmanı."""

    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.win: Optional[tk.Toplevel] = None
        self.canvas: Optional[tk.Canvas] = None
        self.annotations: List[ScreenAnnotation] = []
        self._dismiss_job: Optional[str] = None
        self._bounds: Tuple[int, int, int, int] = (0, 0, 1920, 1080)

    def _ensure_window(self) -> None:
        self._bounds = get_virtual_screen_bounds()
        left, top, width, height = self._bounds
        if self.win is None or not self.win.winfo_exists():
            win = tk.Toplevel(self.root)
            win.withdraw()
            win.overrideredirect(True)
            win.attributes("-topmost", True)
            win.configure(bg=TRANSPARENT_COLOR_KEY)
            try:
                win.attributes("-transparentcolor", TRANSPARENT_COLOR_KEY)
            except Exception:
                win.attributes("-alpha", 0.90)
            canvas = tk.Canvas(
                win,
                bg=TRANSPARENT_COLOR_KEY,
                highlightthickness=0,
                bd=0,
            )
            canvas.pack(fill="both", expand=True)
            self.win = win
            self.canvas = canvas

        self.win.geometry(f"{width}x{height}+{left}+{top}")
        apply_click_through_window_style(self.win)

    @property
    def active_count(self) -> int:
        return len(self.annotations)

    def set_visible_for_capture(self, visible: bool) -> None:
        if self.win is None or not self.win.winfo_exists():
            return
        if not visible:
            self.win.withdraw()
        elif self.annotations:
            self.win.deiconify()
            apply_click_through_window_style(self.win)

    def clear(self) -> None:
        if self._dismiss_job is not None:
            try:
                self.root.after_cancel(self._dismiss_job)
            except Exception:
                pass
            self._dismiss_job = None
        self.annotations.clear()
        if self.canvas is not None and self.canvas.winfo_exists():
            self.canvas.delete("all")
        if self.win is not None and self.win.winfo_exists():
            self.win.withdraw()

    def show_annotations(self, items: Sequence[ScreenAnnotation]) -> None:
        if not items:
            return
        if tk is None:
            raise RuntimeError("Arayüz çizim katmanı için 'tkinter' paketi gerekli.")
        self._ensure_window()
        assert self.win is not None and self.canvas is not None

        if items[0].clear_previous:
            self.annotations.clear()
        self.annotations.extend(items)
        self.annotations = self.annotations[-10:]

        self.canvas.delete("all")
        left, top, width, height = self._bounds
        for ann in self.annotations:
            cx, cy = NormalizedCoords.to_pixel(ann.x, ann.y, self._bounds)
            lx = cx - left
            ly = cy - top
            r = max(24, int(round((ann.radius / 1000.0) * min(width, height))))
            stroke = ann.stroke_color
            text_c = ann.text_color
            bg_c = ann.bg_color

            if ann.shape == "circle":
                self.canvas.create_oval(lx - r - 3, ly - r - 3, lx + r + 3, ly + r + 3, outline=bg_c, width=7)
                self.canvas.create_oval(lx - r, ly - r, lx + r, ly + r, outline=stroke, width=4)
            elif ann.shape == "highlight":
                if ann.x2 >= 0 and ann.y2 >= 0:
                    ex, ey = NormalizedCoords.to_pixel(ann.x2, ann.y2, self._bounds)
                    x0, x1 = min(lx, ex - left), max(lx, ex - left)
                    y0, y1 = min(ly, ey - top), max(ly, ey - top)
                else:
                    x0, x1 = lx - r, lx + r
                    y0, y1 = ly - int(r * 0.55), ly + int(r * 0.55)
                self.canvas.create_rectangle(x0, y0, x1, y1, outline=stroke, width=4)
            elif ann.shape == "arrow":
                if ann.x2 >= 0 and ann.y2 >= 0:
                    ex, ey = NormalizedCoords.to_pixel(ann.x2, ann.y2, self._bounds)
                    tx, ty = ex - left, ey - top
                else:
                    tx, ty = lx, ly
                    lx, ly = max(40, tx - 140), max(40, ty - 110)
                self.canvas.create_line(lx, ly, tx, ty, fill=bg_c, width=8, arrow=tk.LAST, arrowshape=(20, 24, 9))
                self.canvas.create_line(lx, ly, tx, ty, fill=stroke, width=4, arrow=tk.LAST, arrowshape=(18, 22, 8))
                lx, ly = tx, ty

            if ann.label:
                bx = max(120, min(width - 120, lx))
                by = max(48, ly - r - 34) if ann.shape != "callout" else max(48, min(height - 48, ly))
                tid = self.canvas.create_text(
                    bx, by,
                    text=ann.label,
                    fill=text_c,
                    font=("Segoe UI", 12, "bold"),
                    width=280,
                    justify="center",
                )
                bbox = self.canvas.bbox(tid)
                if bbox:
                    pad_x, pad_y = 14, 8
                    rid = self.canvas.create_rectangle(
                        bbox[0] - pad_x, bbox[1] - pad_y, bbox[2] + pad_x, bbox[3] + pad_y,
                        fill=bg_c, outline=stroke, width=2,
                    )
                    self.canvas.tag_lower(rid, tid)

        self.win.deiconify()
        apply_click_through_window_style(self.win)

        if self._dismiss_job is not None:
            try:
                self.root.after_cancel(self._dismiss_job)
            except Exception:
                pass
        dismiss_ms = max(a.auto_dismiss_ms for a in items)
        self._dismiss_job = self.root.after(dismiss_ms, self.clear)


# ---------------------------------------------------------------------------
# Ana Uygulama: Üst Orta Cam Pill (OpenAI Skydive Masaüstü Deneyimi)
# ---------------------------------------------------------------------------

class SkydivePillApp:
    PILL_WIDTH = 560
    ORB_WIDTH = 128

    def __init__(self) -> None:
        if tk is None:
            raise RuntimeError("Arayüz için 'tkinter' paketi gerekli.")
        enable_windows_dpi_awareness()
        self.cfg_mgr = ConfigManager()
        self.config = self.cfg_mgr.load()

        self.root = tk.Tk()
        self.root.title(APP_TITLE)
        self.root.overrideredirect(True)
        self.root.attributes("-topmost", True)
        self.root.configure(bg="#0B1120")
        try:
            self.root.attributes("-alpha", 0.94)
        except Exception:
            pass

        self.overlay = AnnotationOverlayWindow(self.root)
        self.takeover = UserTakeoverDetector(threshold_px=38.0)
        self.double_esc = DoubleEscDetector(window_sec=1.0)
        self.voice = TurkishVoiceListener()
        self.client = GeminiDesktopClient(self.config)

        self.is_collapsed = False
        self.input_mode = "text"  # "text" | "voice"
        self.is_running = False
        self.is_listening = False
        self.stop_event = threading.Event()
        self.steering_queue: "queue.Queue[str]" = queue.Queue()
        self.confirm_event = threading.Event()
        self.confirm_result = False
        self.handoff_active = False
        self.handoff_event = threading.Event()
        self.handoff_answer: Optional[str] = None
        self._temp_shot_paths: List[str] = []
        self._drag_offset = (0, 0)
        self._listener_refs: List[Any] = []
        self._placeholder_active = False

        self.executor = DesktopExecutor(
            takeover=self.takeover,
            bounds_provider=get_virtual_screen_bounds,
            overlay_callback=lambda anns: self.root.after(0, self.overlay.show_annotations, list(anns)),
            clear_overlay_callback=lambda: self.root.after(0, self.overlay.clear),
            capture_temp_shot_fn=self._capture_temp_shot,
        )

        self._build_ui()
        self._position_pill(self.config.pill_anchor)
        self._setup_global_hotkeys_and_takeover()
        atexit.register(self._cleanup_privacy_artifacts)

        if not self.config.api_key:
            self.root.after(350, self._open_settings_dialog)

    def _build_ui(self) -> None:
        self.main_frame = tk.Frame(self.root, bg="#0F172A", highlightbackground="#38BDF8", highlightthickness=1)
        self.main_frame.pack(fill="both", expand=True)

        # Üst Başlık & Kontrol Şeridi (sürüklenebilir)
        self.header = tk.Frame(self.main_frame, bg="#0F172A")
        self.header.pack(fill="x", padx=10, pady=(7, 4))
        self.header.bind("<ButtonPress-1>", self._on_drag_start)
        self.header.bind("<B1-Motion>", self._on_drag_move)
        self.header.bind("<ButtonRelease-1>", self._on_drag_end)

        self.dot_canvas = tk.Canvas(self.header, width=12, height=12, bg="#0F172A", highlightthickness=0)
        self.dot_canvas.pack(side="left", padx=(2, 6))
        self.status_dot = self.dot_canvas.create_oval(1, 1, 11, 11, fill="#38BDF8", outline="")

        self.lbl_status = tk.Label(
            self.header,
            text="✦ Özay Skydive · Hazır",
            bg="#0F172A",
            fg="#E2E8F0",
            font=("Segoe UI", 9, "bold"),
            anchor="w",
        )
        self.lbl_status.pack(side="left", fill="x", expand=True)
        self.lbl_status.bind("<ButtonPress-1>", self._on_drag_start)
        self.lbl_status.bind("<B1-Motion>", self._on_drag_move)
        self.lbl_status.bind("<ButtonRelease-1>", self._on_drag_end)

        self.btn_speed = self._make_icon_btn(self.header, "", self._cycle_speed, "#1E293B", "#8AD8FF")
        self.btn_speed.pack(side="left", padx=2)
        self._refresh_speed_btn()

        self.btn_clear_ann = self._make_icon_btn(self.header, "🧹", self.overlay.clear, "#1E293B", "#CBD5E1")
        self.btn_clear_ann.pack(side="left", padx=2)

        self.btn_settings = self._make_icon_btn(self.header, "⚙", self._open_settings_dialog, "#1E293B", "#CBD5E1")
        self.btn_settings.pack(side="left", padx=2)

        self.btn_stop = self._make_icon_btn(self.header, "■", lambda: self.stop_task("⏹ Durduruldu."), "#3B1520", "#FB7185")
        self.btn_stop.pack(side="left", padx=2)

        self.btn_collapse = self._make_icon_btn(self.header, "−", self._toggle_collapse, "#1E293B", "#CBD5E1")
        self.btn_collapse.pack(side="left", padx=(2, 0))

        # Zorunlu Onay Çubuğu (varsayılan gizli)
        self.confirm_frame = tk.Frame(self.main_frame, bg="#1F2937", highlightbackground="#F59E0B", highlightthickness=1)
        self.lbl_confirm = tk.Label(
            self.confirm_frame,
            text="",
            bg="#1F2937",
            fg="#FDE68A",
            font=("Segoe UI", 9, "bold"),
            wraplength=360,
            justify="left",
        )
        self.lbl_confirm.pack(side="left", fill="x", expand=True, padx=8, pady=6)
        tk.Button(
            self.confirm_frame, text="✓ Onayla", bg="#059669", fg="white", relief="flat",
            font=("Segoe UI", 9, "bold"), padx=10, pady=3, command=lambda: self._resolve_confirm(True),
        ).pack(side="left", padx=3, pady=5)
        tk.Button(
            self.confirm_frame, text="✕ İptal", bg="#B91C1C", fg="white", relief="flat",
            font=("Segoe UI", 9, "bold"), padx=10, pady=3, command=lambda: self._resolve_confirm(False),
        ).pack(side="left", padx=(0, 6), pady=5)

        # Kullanıcı Devir / Devam Çubuğu (varsayılan gizli)
        self.handoff_frame = tk.Frame(self.main_frame, bg="#0F233A", highlightbackground="#38BDF8", highlightthickness=1)
        self.lbl_handoff = tk.Label(
            self.handoff_frame,
            text="",
            bg="#0F233A",
            fg="#E0F2FE",
            font=("Segoe UI", 9, "bold"),
            wraplength=340,
            justify="left",
        )
        self.lbl_handoff.pack(side="left", fill="x", expand=True, padx=8, pady=6)
        tk.Button(
            self.handoff_frame, text="▶ Devam Et", bg="#059669", fg="white", relief="flat",
            font=("Segoe UI", 9, "bold"), padx=10, pady=3, command=lambda: self._resolve_handoff("devam"),
        ).pack(side="left", padx=3, pady=5)
        tk.Button(
            self.handoff_frame, text="✕ İptal", bg="#B91C1C", fg="white", relief="flat",
            font=("Segoe UI", 9, "bold"), padx=10, pady=3, command=lambda: self._resolve_handoff(None),
        ).pack(side="left", padx=(0, 6), pady=5)

        # Giriş Alanı (Çok satırlı, Ses <-> Yazı taslağı korur)
        self.input_row = tk.Frame(self.main_frame, bg="#0F172A")
        self.input_row.pack(fill="x", padx=10, pady=(2, 9))

        self.txt_input = tk.Text(
            self.input_row,
            height=2,
            bg="#080D18",
            fg="#F8FAFC",
            insertbackground="#38BDF8",
            relief="flat",
            font=("Segoe UI", 10),
            wrap="word",
            highlightbackground="#334155",
            highlightthickness=1,
            padx=8,
            pady=5,
        )
        self.txt_input.pack(side="left", fill="x", expand=True, padx=(0, 6))
        self.txt_input.bind("<Return>", self._on_enter_pressed)
        self.txt_input.bind("<FocusIn>", self._clear_placeholder)
        self.txt_input.bind("<FocusOut>", self._restore_placeholder_if_empty)
        self._restore_placeholder_if_empty()

        self.btn_mode = self._make_icon_btn(self.input_row, "🎤", self._toggle_voice_text_mode, "#1E293B", "#38BDF8", width=4)
        self.btn_mode.pack(side="left", padx=(0, 4))

        self.btn_send = tk.Button(
            self.input_row,
            text="➤",
            bg="#2563EB",
            fg="white",
            activebackground="#1D4ED8",
            activeforeground="white",
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            width=4,
            pady=5,
            command=self._submit_text_command,
        )
        self.btn_send.pack(side="left")

        # Kompakt Orb Görünümü (küçültülmüşken)
        self.orb_frame = tk.Frame(self.root, bg="#1E1B4B", highlightbackground="#38BDF8", highlightthickness=1)
        self.btn_orb = tk.Button(
            self.orb_frame,
            text="✦ Skydive",
            bg="#1E1B4B",
            fg="#E0F2FE",
            activebackground="#312E81",
            activeforeground="white",
            relief="flat",
            font=("Segoe UI", 10, "bold"),
            padx=12,
            pady=6,
            command=self._toggle_collapse,
        )
        self.btn_orb.pack(fill="both", expand=True)

        self.root.bind("<Control-d>", lambda _e: self._toggle_voice_text_mode())
        self.root.bind("<Control-D>", lambda _e: self._toggle_voice_text_mode())

    @staticmethod
    def _make_icon_btn(
        parent: tk.Widget,
        text: str,
        cmd: Callable[[], None],
        bg: str,
        fg: str,
        width: int = 0,
    ) -> tk.Button:
        kw: Dict[str, Any] = {
            "text": text,
            "bg": bg,
            "fg": fg,
            "activebackground": "#334155",
            "activeforeground": "white",
            "relief": "flat",
            "font": ("Segoe UI", 9, "bold"),
            "padx": 7,
            "pady": 3,
            "command": cmd,
        }
        if width:
            kw["width"] = width
        return tk.Button(parent, **kw)

    def _clear_placeholder(self, _evt: Any = None) -> None:
        if self._placeholder_active:
            self.txt_input.delete("1.0", "end")
            self.txt_input.configure(fg="#F8FAFC")
            self._placeholder_active = False

    def _restore_placeholder_if_empty(self, _evt: Any = None) -> None:
        if not self.txt_input.get("1.0", "end").strip():
            self.txt_input.delete("1.0", "end")
            self.txt_input.insert("1.0", INPUT_HINT_TR)
            self.txt_input.configure(fg="#64748B")
            self._placeholder_active = True

    def _get_draft_text(self) -> str:
        if self._placeholder_active:
            return ""
        return self.txt_input.get("1.0", "end").strip()

    def _set_draft_text(self, text: str) -> None:
        self.txt_input.delete("1.0", "end")
        if text:
            self.txt_input.configure(fg="#F8FAFC")
            self.txt_input.insert("1.0", text)
            self._placeholder_active = False
        else:
            self._restore_placeholder_if_empty()

    def _set_status(self, text: str, dot_color: str = "#38BDF8") -> None:
        def _apply() -> None:
            self.lbl_status.configure(text=text)
            self.dot_canvas.itemconfig(self.status_dot, fill=dot_color)
        self.root.after(0, _apply)

    def _refresh_speed_btn(self) -> None:
        sp = ActionSpeedProfile.from_key(self.config.action_speed)
        self.btn_speed.configure(text=f"{sp.icon} {sp.label_tr}")

    def _cycle_speed(self) -> None:
        next_sp = ActionSpeedProfile.from_key(self.config.action_speed).next()
        self.config.action_speed = next_sp.key
        self.cfg_mgr.save(self.config)
        self._refresh_speed_btn()
        self._set_status(f"Hız modu: {next_sp.icon} {next_sp.label_tr}", "#A855F7" if next_sp == ActionSpeedProfile.TURBO else "#38BDF8")

    def _position_pill(self, anchor: str) -> None:
        left, top, width, _height = get_primary_monitor_bounds()
        cur_w = self.ORB_WIDTH if self.is_collapsed else self.PILL_WIDTH
        y = top + 14
        if anchor == "top-left":
            x = left + 18
        elif anchor == "top-right":
            x = left + width - cur_w - 18
        else:
            x = left + (width - cur_w) // 2
        self.root.geometry(f"+{x}+{y}")

    def _on_drag_start(self, evt: tk.Event) -> None:
        self._drag_offset = (evt.x_root - self.root.winfo_x(), evt.y_root - self.root.winfo_y())

    def _on_drag_move(self, evt: tk.Event) -> None:
        nx = evt.x_root - self._drag_offset[0]
        ny = evt.y_root - self._drag_offset[1]
        self.root.geometry(f"+{nx}+{ny}")

    def _on_drag_end(self, _evt: tk.Event) -> None:
        left, top, width, _height = get_primary_monitor_bounds()
        cur_w = self.root.winfo_width() or self.PILL_WIDTH
        center_x = self.root.winfo_x() + cur_w / 2.0
        rel_x = (center_x - left) / float(max(1, width))
        anchor = "top-left" if rel_x < 0.33 else ("top-right" if rel_x > 0.67 else "top-center")
        self.config.pill_anchor = anchor
        self.cfg_mgr.save(self.config)
        if self.root.winfo_y() < top + 90:
            self._position_pill(anchor)

    def _toggle_collapse(self) -> None:
        self.is_collapsed = not self.is_collapsed
        if self.is_collapsed:
            self.main_frame.pack_forget()
            self.orb_frame.pack(fill="both", expand=True)
        else:
            self.orb_frame.pack_forget()
            self.main_frame.pack(fill="both", expand=True)
            self.root.lift()
            self.txt_input.focus_force()
        self._position_pill(self.config.pill_anchor)

    def _on_enter_pressed(self, evt: tk.Event) -> Optional[str]:
        if evt.state & 0x0001:  # Shift+Enter yeni satır
            return None
        self._submit_text_command()
        return "break"

    def _toggle_voice_text_mode(self) -> None:
        """Ctrl+D: Aynı oturum içinde taslağı koruyarak Ses <-> Yazı geçişi yapar."""
        if self.is_listening:
            self.voice.cancel()
            self.is_listening = False
            self.btn_mode.configure(text="🎤", fg="#38BDF8")
            self._set_status("Yazı modu (taslak korundu)", "#38BDF8")
            self.txt_input.focus_force()
            return

        draft = self._get_draft_text()
        self.is_listening = True
        self.btn_mode.configure(text="⌨", fg="#FBBF24")
        self._set_status("🎤 Dinliyorum... (Ctrl+D ile yazıya dön)", "#FBBF24")

        def _worker() -> None:
            try:
                spoken = self.voice.listen_once(on_status=lambda s: self._set_status(s, "#FBBF24"))
                if not self.is_listening:
                    return
                if spoken:
                    combined = f"{draft} {spoken}".strip() if draft else spoken
                    self.root.after(0, lambda: self._on_voice_captured(combined))
                else:
                    self._set_status("Ses algılanmadı — yazı modu hazır.", "#94A3B8")
            except Exception as exc:
                self._set_status(str(exc), "#FB7185")
            finally:
                self.is_listening = False
                self.root.after(0, lambda: self.btn_mode.configure(text="🎤", fg="#38BDF8"))

        threading.Thread(target=_worker, daemon=True).start()

    def _on_voice_captured(self, text: str) -> None:
        self._set_draft_text(text)
        if self.handoff_active:
            self._resolve_handoff(text)
            self._set_draft_text("")
        elif self.is_running:
            self._enqueue_steering(text)
            self._set_draft_text("")
        else:
            self._submit_text_command()

    def _submit_text_command(self) -> None:
        raw = self._get_draft_text()
        if not raw:
            return
        cmd = TurkishText.resolve_self_correction(raw)
        self._set_draft_text("")
        if self.handoff_active:
            self._resolve_handoff(cmd)
        elif self.is_running:
            self._enqueue_steering(cmd)
        else:
            self.start_task(cmd)

    def _enqueue_steering(self, text: str) -> None:
        self.steering_queue.put(text)
        self._set_status(f"↪ Yönlendirme eklendi: {text[:42]}", "#A855F7")

    def _capture_temp_shot(self) -> Optional[str]:
        self._set_overlays_visible_sync(False)
        try:
            jpeg_bytes, _ = capture_screen_jpeg_in_memory(get_virtual_screen_bounds())
            fd, path = tempfile.mkstemp(prefix="ozay_skydive_", suffix=".jpg")
            with os.fdopen(fd, "wb") as fh:
                fh.write(jpeg_bytes)
            self._temp_shot_paths.append(path)
            return path
        finally:
            self._set_overlays_visible_sync(True)

    def _set_overlays_visible_sync(self, visible: bool) -> None:
        done = threading.Event()

        def _toggle() -> None:
            try:
                if visible:
                    self.root.deiconify()
                    self.overlay.set_visible_for_capture(True)
                else:
                    self.overlay.set_visible_for_capture(False)
                    self.root.withdraw()
                self.root.update()
            finally:
                done.set()

        if threading.current_thread() is threading.main_thread():
            _toggle()
        else:
            self.root.after(0, _toggle)
            done.wait(timeout=0.5)
        time.sleep(0.06)

    def _request_confirmation(self, message: str) -> bool:
        self.confirm_result = False
        self.confirm_event.clear()

        def _show() -> None:
            if self.is_collapsed:
                self._toggle_collapse()
            self.lbl_confirm.configure(text=message)
            self.confirm_frame.pack(fill="x", padx=10, pady=(0, 6), before=self.input_row)
            self.root.lift()
            self._set_status("⚠ Onay bekleniyor...", "#F59E0B")

        self.root.after(0, _show)
        while not self.confirm_event.is_set():
            if self.stop_event.is_set():
                self.root.after(0, self.confirm_frame.pack_forget)
                return False
            time.sleep(0.08)
        self.root.after(0, self.confirm_frame.pack_forget)
        return self.confirm_result

    def _resolve_confirm(self, approved: bool) -> None:
        self.confirm_result = approved
        self.confirm_event.set()

    def _request_user_handoff(self, question: str) -> Optional[str]:
        self.handoff_answer = None
        self.handoff_event.clear()
        self.handoff_active = True

        def _show() -> None:
            if self.is_collapsed:
                self._toggle_collapse()
            self.lbl_handoff.configure(text=question)
            self.handoff_frame.pack(fill="x", padx=10, pady=(0, 6), before=self.input_row)
            self.root.lift()
            self._set_status("🔒 Devir bekleniyor — bitirince 'Devam Et'e bas", "#38BDF8")

        self.root.after(0, _show)
        try:
            while not self.handoff_event.is_set():
                if self.stop_event.is_set():
                    return None
                time.sleep(0.08)
            return self.handoff_answer
        finally:
            self.handoff_active = False
            self.root.after(0, self.handoff_frame.pack_forget)
            self.takeover.reset()
            cursor_xy = get_cursor_pos_win32()
            if cursor_xy is not None:
                self.takeover.mark_agent_move(cursor_xy, duration_sec=0.4)

    def _resolve_handoff(self, answer: Optional[str]) -> None:
        cleaned = (answer or "").strip() if answer is not None else None
        self.handoff_answer = cleaned if cleaned else None
        self.handoff_event.set()

    def stop_task(self, reason: str = "⏹ Görev durduruldu.", clear_overlay: bool = False) -> None:
        self.stop_event.set()
        self.handoff_active = False
        self.handoff_answer = None
        self.handoff_event.set()
        self.voice.cancel()
        self.confirm_event.set()
        if clear_overlay:
            self.root.after(0, self.overlay.clear)
        self._set_status(reason, "#FB7185")

    def start_task(self, goal: str) -> None:
        if not self.config.api_key:
            self._open_settings_dialog()
            return
        self.stop_event.clear()
        self.handoff_active = False
        self.handoff_event.clear()
        self.takeover.reset()
        self.double_esc.reset()
        while not self.steering_queue.empty():
            try:
                self.steering_queue.get_nowait()
            except queue.Empty:
                break

        self.is_running = True
        self._set_status("🚀 Başlatılıyor...", "#34D399")
        threading.Thread(target=self._run_agent_loop, args=(goal,), daemon=True).start()

    def _run_agent_loop(self, goal: str) -> None:
        try:
            # 0 ms yerel kısayol kontrolü
            local_msg = self.executor.execute_local_shortcut(goal)
            if local_msg:
                self._set_status(f"✓ {local_msg}", "#34D399")
                return

            self.client.reset_model_session()
            loop_guard = LoopGuard()
            nav_guard = DesktopNavigationGuard()
            recovery = DesktopRecoveryPlanner()
            handed_off_sigs = set()
            steering_instructions: List[str] = []
            current_plan: List[str] = []
            completed_steps: List[str] = []
            last_action_desc = ""
            pending_extra_warning: Optional[str] = None
            prev_screen_sig: Optional[str] = None
            last_progress = ""
            step = 1
            effective_max_steps = MAX_STEPS

            def _drain_steering(step_num: int) -> None:
                nonlocal effective_max_steps, prev_screen_sig, last_progress, pending_extra_warning
                added = False
                while not self.steering_queue.empty():
                    try:
                        item = self.steering_queue.get_nowait()
                    except queue.Empty:
                        break
                    cleaned = str(item or "").strip()
                    if not cleaned:
                        continue
                    steering_instructions.append(cleaned)
                    completed_steps.append(f"Adım {step_num}: kullanıcı canlı yönlendirme ekledi -> '{cleaned}'")
                    added = True
                if added:
                    loop_guard.reset_on_user_steering()
                    nav_guard.reset_on_user_steering()
                    recovery.reset_on_user_steering_or_handoff()
                    handed_off_sigs.clear()
                    prev_screen_sig = None
                    last_progress = ""
                    pending_extra_warning = None
                    effective_max_steps = min(28, effective_max_steps + 4)

            while step <= effective_max_steps:
                if self.stop_event.is_set():
                    return

                _drain_steering(step)

                # Fiziksel fare/klavye devralma kontrolü
                if not self.handoff_active:
                    cursor_xy = get_cursor_pos_win32()
                    if cursor_xy is not None:
                        reason = self.takeover.check_mouse_position(cursor_xy)
                        if reason:
                            self.stop_task(reason)
                            return

                backup_suffix = (
                    f" · Yedek model: {self.client.model_session.current_model}"
                    if self.client.model_session.is_using_fallback
                    else ""
                )
                self._set_status(f"Adım {step}/{effective_max_steps} · Ekran inceleniyor{backup_suffix}...", "#38BDF8")
                self._set_overlays_visible_sync(False)
                try:
                    jpeg_bytes, visual_hash = capture_screen_jpeg_in_memory(get_virtual_screen_bounds())
                finally:
                    self._set_overlays_visible_sync(True)

                if self.stop_event.is_set():
                    return

                win_title = get_foreground_window_title()
                screen_sig = f"{win_title}|{visual_hash}"
                screen_changed = prev_screen_sig is None or prev_screen_sig != screen_sig
                prev_screen_sig = screen_sig

                loop_guard.observe_screen(screen_sig)
                recovery.observe_new_screen(screen_sig, screen_changed, last_progress)

                obs_ctx = DesktopObstacleDetector.detect_window_context(win_title)
                if obs_ctx and obs_ctx.needs_direct_handoff and screen_sig not in handed_off_sigs:
                    del jpeg_bytes
                    handed_off_sigs.add(screen_sig)
                    ans = self._request_user_handoff(obs_ctx.message)
                    if ans is None:
                        self._set_status("✕ İşlem iptal edildi.", "#FB7185")
                        return
                    completed_steps.append(f"Adım {step}: kullanıcı engeli ({obs_ctx.code}) tamamladı -> '{ans}'")
                    loop_guard.reset_on_user_steering()
                    nav_guard.reset_on_user_steering()
                    recovery.reset_on_user_steering_or_handoff()
                    prev_screen_sig = None
                    last_progress = ""
                    continue

                stuck_warning = loop_guard.build_stuck_warning(last_action_desc)
                recovery_hint = recovery.build_prompt_recovery_context(
                    unchanged_count=loop_guard.unchanged_count,
                    obstacle_hint=(obs_ctx.message if obs_ctx and not obs_ctx.needs_direct_handoff else None),
                )
                if pending_extra_warning:
                    recovery_hint = "\n".join(filter(None, [recovery_hint, pending_extra_warning]))
                    pending_extra_warning = None

                _drain_steering(step)

                def _on_model_switch(next_model: str, status_code: Optional[int]) -> None:
                    code_tag = f" (HTTP {status_code})" if status_code else ""
                    self._set_status(f"🔄 Yedek model: {next_model}{code_tag}", "#FBBF24")

                action = self.client.request_next_action(
                    goal=goal,
                    step=step,
                    max_steps=effective_max_steps,
                    jpeg_bytes=jpeg_bytes,
                    window_title=win_title,
                    current_plan=current_plan,
                    completed_steps=completed_steps,
                    steering_instructions=steering_instructions,
                    active_annotations=self.overlay.active_count,
                    stuck_warning=stuck_warning,
                    recovery_hint=recovery_hint,
                    should_abort=self.stop_event.is_set,
                    on_model_switch=_on_model_switch,
                    on_retry_status=lambda msg: self._set_status(f"⏳ {msg}", "#FBBF24"),
                )
                del jpeg_bytes
                last_progress = action.progress

                if action.plan:
                    current_plan = action.plan

                if self.stop_event.is_set():
                    return

                if action.action == "done":
                    summary = action.step_label or "Görev tamamlandı."
                    self._set_status(f"✓ {summary}", "#34D399")
                    return

                if action.action == "ask_user":
                    q = action.question or action.step_label or "İşlemi tamamlayıp 'Devam Et'e bas."
                    ans = self._request_user_handoff(f"❓ {q}")
                    if ans is None:
                        self._set_status("✕ İşlem iptal edildi.", "#FB7185")
                        return
                    completed_steps.append(f"Adım {step}: ask_user -> kullanıcı yanıtı: '{ans}'")
                    loop_guard.reset_on_user_steering()
                    recovery.reset_on_user_steering_or_handoff()
                    prev_screen_sig = None
                    last_progress = ""
                    continue

                if loop_guard.should_block_consecutive_capture(action.action):
                    completed_steps.append(f"Adım {step}: ardışık {action.action} engellendi.")
                    pending_extra_warning = (
                        "UYARI: Ekran görüntüsü az önce zaten alındı ve ekran değişmedi. "
                        "Tekrar capture_shot çağırma; sıradaki adıma geç."
                    )
                    step += 1
                    continue

                if action.action == "open_app":
                    nav_dec = nav_guard.evaluate_open_app(action.app, win_title)
                    if not nav_dec.allowed:
                        completed_steps.append(f"Adım {step}: open_app({action.app}) engellendi ({nav_dec.log_note})")
                        pending_extra_warning = nav_dec.warning_for_prompt
                        step += 1
                        continue

                action_sig = f"{action.action}:{action.x // 15}:{action.y // 15}:{action.app}:{action.text[:24]}"
                rec_dec = recovery.evaluate_before_execution(
                    screen_sig=screen_sig,
                    action_name=action.action,
                    action_sig=action_sig,
                    unchanged_count=loop_guard.unchanged_count,
                )
                if not rec_dec.allow_execution:
                    completed_steps.append(f"Adım {step}: {action.action} engellendi ({rec_dec.log_note})")
                    if rec_dec.escalate_to_handoff:
                        ans = self._request_user_handoff(
                            "⚠ Ekran değişmediği için durakladım. Engeli geçip 'Devam Et'e basabilir veya yeni komut yazabilirsin."
                        )
                        if ans is None:
                            self._set_status("✕ İşlem iptal edildi.", "#FB7185")
                            return
                        completed_steps.append(f"Adım {step}: kullanıcı takılma devrini tamamladı -> '{ans}'")
                        loop_guard.reset_on_user_steering()
                        nav_guard.reset_on_user_steering()
                        recovery.reset_on_user_steering_or_handoff()
                        prev_screen_sig = None
                        last_progress = ""
                        continue
                    pending_extra_warning = rec_dec.warning_for_prompt
                    step += 1
                    continue

                if loop_guard.should_block_repeated_action(action_sig):
                    last_action_desc = f"Engellendi ({action.action})"
                    completed_steps.append(f"Adım {step}: Aynı aksiyon tekrarlanmadı.")
                    pending_extra_warning = "UYARI: Aynı aksiyon ekranı değiştirmedi; farklı koordinat, Esc, Ctrl+F/Ctrl+L veya scroll dene."
                    step += 1
                    continue

                # Zorunlu hassas işlem onayı
                confirm_msg = SensitiveActionGuard.check_action(action)
                if confirm_msg:
                    approved = self._request_confirmation(confirm_msg)
                    if not approved:
                        self._set_status("✕ İşlem kullanıcı tarafından iptal edildi.", "#FB7185")
                        return

                speed = ActionSpeedProfile.from_key(self.config.action_speed)
                pill_label = action.step_label or action.action
                self._set_status(f"Adım {step}/{effective_max_steps} · {pill_label}{backup_suffix}", "#34D399")

                result_note = self.executor.execute(action, speed)
                loop_guard.record_action(action_sig)
                loop_guard.record_executed_action(action.action)
                if action.action == "open_app":
                    nav_guard.record_open_app(action.app)
                recovery.record_executed(screen_sig, action.action, action_sig, action.expected_screen)
                last_action_desc = f"{action.action} ({result_note})"
                completed_steps.append(f"Adım {step}: {result_note}")

                # Akıllı yerleşim beklemesi (kullanıcı devralma kontrolüyle kesilebilir)
                end_wait = time.monotonic() + speed.settle_sec
                while time.monotonic() < end_wait:
                    if self.stop_event.is_set():
                        return
                    time.sleep(0.08)

                step += 1

            self._set_status(f"Adım sınırına ulaşıldı ({effective_max_steps}/{effective_max_steps}).", "#FBBF24")
        except AgentAbortedError:
            return
        except Exception as exc:
            self._set_status(f"⚠ {str(exc)[:110]}", "#FB7185")
        finally:
            self.handoff_active = False
            self.is_running = False
            self._cleanup_privacy_artifacts()

    def _cleanup_privacy_artifacts(self) -> None:
        while self._temp_shot_paths:
            path = self._temp_shot_paths.pop()
            try:
                if os.path.exists(path):
                    os.remove(path)
            except Exception:
                pass

    def _setup_global_hotkeys_and_takeover(self) -> None:
        try:
            from pynput import keyboard as pynput_kb
            from pynput import mouse as pynput_mouse
        except Exception:
            return

        def _on_toggle_hotkey() -> None:
            self.root.after(0, self._toggle_collapse)

        def _on_key_press(key: Any) -> None:
            try:
                if key == pynput_kb.Key.esc:
                    if self.is_running and self.double_esc.register_esc():
                        self.stop_task("🛑 Çift Esc — acil durduruldu.", clear_overlay=True)
                    return
                if self.is_running and not self.handoff_active:
                    reason = self.takeover.register_physical_key()
                    if reason:
                        self.stop_task(reason)
            except Exception:
                pass

        def _on_mouse_move(x: int, y: int) -> None:
            if not self.is_running or self.handoff_active:
                return
            reason = self.takeover.check_mouse_position((int(x), int(y)))
            if reason:
                self.stop_task(reason)

        try:
            hk = pynput_kb.GlobalHotKeys({"<ctrl>+<space>": _on_toggle_hotkey})
            hk.daemon = True
            hk.start()
            self._listener_refs.append(hk)

            kl = pynput_kb.Listener(on_press=_on_key_press)
            kl.daemon = True
            kl.start()
            self._listener_refs.append(kl)

            ml = pynput_mouse.Listener(on_move=_on_mouse_move)
            ml.daemon = True
            ml.start()
            self._listener_refs.append(ml)
        except Exception:
            pass

    def _open_settings_dialog(self) -> None:
        dlg = tk.Toplevel(self.root)
        dlg.title("Özay Skydive Ayarları")
        dlg.configure(bg="#0F172A")
        dlg.attributes("-topmost", True)
        dlg.resizable(False, False)
        dlg.geometry("460x300")

        tk.Label(dlg, text="Gemini API Anahtarı veya OZAY-... Davet Kodu", bg="#0F172A", fg="#8AD8FF", font=("Segoe UI", 9, "bold")).pack(anchor="w", padx=16, pady=(14, 4))
        ent_key = tk.Entry(dlg, show="•", bg="#080D18", fg="#F8FAFC", insertbackground="#38BDF8", relief="flat", font=("Segoe UI", 10))
        ent_key.pack(fill="x", padx=16, ipady=6)
        if self.config.api_key:
            ent_key.insert(0, self.config.api_key)

        tk.Label(dlg, text=f"Model: {sanitize_model(self.config.model)} (otomatik güncel tutulur)", bg="#0F172A", fg="#94A3B8", font=("Segoe UI", 8)).pack(anchor="w", padx=16, pady=(4, 10))

        tk.Label(dlg, text="Özel Talimat (isteğe bağlı)", bg="#0F172A", fg="#8AD8FF", font=("Segoe UI", 9, "bold")).pack(anchor="w", padx=16, pady=(0, 4))
        ent_custom = tk.Entry(dlg, bg="#080D18", fg="#F8FAFC", insertbackground="#38BDF8", relief="flat", font=("Segoe UI", 10))
        ent_custom.pack(fill="x", padx=16, ipady=5)
        ent_custom.insert(0, self.config.custom_instructions)

        tts_var = tk.BooleanVar(value=self.config.tts_enabled)
        tk.Checkbutton(
            dlg, text="Sesli geri bildirim (varsayılan kapalı)", variable=tts_var,
            bg="#0F172A", fg="#E2E8F0", selectcolor="#1E293B", activebackground="#0F172A",
            activeforeground="white", font=("Segoe UI", 9),
        ).pack(anchor="w", padx=16, pady=(10, 8))

        def _save() -> None:
            raw_k = ent_key.get().strip()
            self.config.custom_instructions = ent_custom.get().strip()
            self.config.tts_enabled = bool(tts_var.get())
            try:
                if raw_k:
                    self.cfg_mgr.save_key_or_invite(self.config, raw_k)
                else:
                    self.cfg_mgr.save(self.config)
                self.client.config = self.config
                self.client.reset_model_session()
                self._set_status("✓ Ayarlar kaydedildi.", "#34D399")
                dlg.destroy()
            except ValueError as exc:
                messagebox.showerror("Geçersiz Anahtar", str(exc), parent=dlg)

        btn_row = tk.Frame(dlg, bg="#0F172A")
        btn_row.pack(fill="x", padx=16, pady=(10, 12))
        tk.Button(btn_row, text="Kaydet", bg="#2563EB", fg="white", relief="flat", font=("Segoe UI", 9, "bold"), padx=16, pady=6, command=_save).pack(side="right")
        tk.Button(btn_row, text="Kapat", bg="#1E293B", fg="#CBD5E1", relief="flat", font=("Segoe UI", 9), padx=12, pady=6, command=dlg.destroy).pack(side="right", padx=(0, 8))

    def run(self) -> None:
        self.root.mainloop()


# ---------------------------------------------------------------------------
# Kendi Kendini Test (GUI / Win32 bağımlılığı olmadan çalışır)
# ---------------------------------------------------------------------------

class SkydivePcSelfTests(unittest.TestCase):
    def test_model_sanitization_and_invite_decoding(self) -> None:
        self.assertEqual(DEFAULT_MODEL, "gemini-3.5-flash-lite")
        self.assertEqual(sanitize_model("gemini-1.5-flash"), DEFAULT_MODEL)
        self.assertEqual(sanitize_model("gemini-2.0-flash-exp"), DEFAULT_MODEL)
        self.assertEqual(sanitize_model("gemini-2.5-pro"), DEFAULT_MODEL)
        self.assertEqual(sanitize_model("models/gemini-2.5-flash"), DEFAULT_MODEL)
        self.assertEqual(sanitize_model("gemini-3.5-flash-lite"), "gemini-3.5-flash-lite")

        payload = json.dumps({"key": "dummy-test-token-12345", "model": "gemini-2.0-flash"}).encode("utf-8")
        invite = "OZAY-" + base64.urlsafe_b64encode(payload).decode("ascii").rstrip("=")
        key, model = decode_key_or_invite(invite)
        self.assertEqual(key, "dummy-test-token-12345")
        self.assertEqual(model, DEFAULT_MODEL)

    def test_turkish_text_and_self_correction(self) -> None:
        self.assertEqual(TurkishText.fold_tr_words("ÇĞİÖŞÜ ı ş ğ ü ö ç"), "cgiosu i s g u o c")
        self.assertEqual(TurkishText.fix_speech_typos("yutup ve spotifay ac"), "YouTube ve Spotify ac")
        self.assertEqual(TurkishText.fix_speech_typos("vatsap instigram"), "WhatsApp Instagram")
        self.assertEqual(
            TurkishText.resolve_self_correction("WhatsApp aç... ahh pardon Instagram aç"),
            "Instagram aç",
        )
        self.assertEqual(
            TurkishText.resolve_self_correction("Chrome kapat, vazgeçtim Not Defteri aç"),
            "Not Defteri aç",
        )

    def test_local_shortcut_guard(self) -> None:
        self.assertTrue(LocalShortcutGuard.is_eligible_for_local_shortcut("Not defteri aç"))
        self.assertTrue(LocalShortcutGuard.is_eligible_for_local_shortcut("Chrome aç"))
        self.assertFalse(LocalShortcutGuard.is_eligible_for_local_shortcut("Not defteri aç ve merhaba yaz"))
        self.assertFalse(LocalShortcutGuard.is_eligible_for_local_shortcut("Ayarlar nereden açılır bana göster"))
        self.assertFalse(LocalShortcutGuard.is_eligible_for_local_shortcut("Wi-Fi nasıl kapatılır öğret"))

    def test_annotation_color_and_shape_resolver(self) -> None:
        self.assertEqual(AnnotationColorResolver.resolve_hex("sarı", "#FFFFFF"), "#FACC15")
        self.assertEqual(AnnotationColorResolver.resolve_hex("kırmızı", "#FFFFFF"), "#EF4444")
        self.assertEqual(AnnotationColorResolver.resolve_hex("#0f8", "#FFFFFF"), "#00FF88")
        self.assertEqual(AnnotationColorResolver.resolve_hex("#EB0F172A", "#FFFFFF"), "#0F172A")
        self.assertEqual(AnnotationColorResolver.resolve_hex("bilinmeyen", "#123456"), "#123456")

        self.assertEqual(AnnotationColorResolver.normalize_shape("ok"), "arrow")
        self.assertEqual(AnnotationColorResolver.normalize_shape("balon"), "callout")
        self.assertEqual(AnnotationColorResolver.normalize_shape("vurgu"), "highlight")
        self.assertEqual(AnnotationColorResolver.normalize_shape("daire"), "circle")

    def test_normalized_coords_and_speed_profiles(self) -> None:
        bounds = (0, 0, 1920, 1080)
        self.assertEqual(NormalizedCoords.to_pixel(0, 0, bounds), (0, 0))
        self.assertEqual(NormalizedCoords.to_pixel(1000, 1000, bounds), (1919, 1079))
        self.assertEqual(NormalizedCoords.to_normalized(960, 540, bounds), (500, 500))

        self.assertEqual(ActionSpeedProfile.SLOW.next(), ActionSpeedProfile.NORMAL)
        self.assertEqual(ActionSpeedProfile.NORMAL.next(), ActionSpeedProfile.TURBO)
        self.assertEqual(ActionSpeedProfile.TURBO.next(), ActionSpeedProfile.SLOW)
        self.assertLess(ActionSpeedProfile.TURBO.move_duration, ActionSpeedProfile.NORMAL.move_duration)
        self.assertLess(ActionSpeedProfile.NORMAL.move_duration, ActionSpeedProfile.SLOW.move_duration)

    def test_loop_guard_and_visual_hash(self) -> None:
        h1 = compute_visual_grid_hash([i * 16 for i in range(16)])
        h2 = compute_visual_grid_hash([min(255, i * 16 + 3) for i in range(16)])
        h3 = compute_visual_grid_hash([255 - i * 16 for i in range(16)])
        self.assertEqual(h1, h2)
        self.assertNotEqual(h1, h3)

        lg = LoopGuard()
        self.assertEqual(lg.observe_screen("A"), 0)
        lg.record_action("click:100:200")
        self.assertEqual(lg.observe_screen("A"), 1)
        lg.record_action("click:100:200")
        self.assertEqual(lg.observe_screen("A"), 2)
        self.assertIsNotNone(lg.build_stuck_warning("click"))
        self.assertTrue(lg.should_block_repeated_action("click:100:200"))

        lg.reset_on_user_steering()
        self.assertEqual(lg.unchanged_count, 0)
        self.assertFalse(lg.should_block_repeated_action("click:100:200"))

    def test_parser_extract_and_annotations(self) -> None:
        raw = (
            "Açıklama {örnek}:\n```json\n"
            '{"plan":["Göster"],"thought":"Hazır {tamam}","step_label":"İşaretleniyor","action":"annotate_screen",'
            '"params":{"clear_previous":true,"annotations":['
            '{"shape":"ok","x":400,"y":600,"x2":500,"y2":500,"label":"Buraya tıkla","color":"sarı"},'
            '{"shape":"balon","x":300,"y":300,"label":null,"bg_color":"siyah","text_color":"beyaz"}'
            "]}}\n``` ekstra }"
        )
        act = AgentActionParser.parse_strict(raw)
        self.assertEqual(act.action, "annotate_screen")
        self.assertEqual(len(act.annotations), 2)
        self.assertTrue(act.annotations[0].clear_previous)
        self.assertFalse(act.annotations[1].clear_previous)
        self.assertEqual(act.annotations[0].shape, "arrow")
        self.assertEqual(act.annotations[0].stroke_color, "#FACC15")
        self.assertEqual(act.annotations[1].shape, "callout")
        self.assertEqual(act.annotations[1].label, "")
        self.assertEqual(AgentActionParser.parse_strict('{"action":"clear_overlay"}').action, "clear_annotations")

    def test_retry_executor_429_and_json_repair(self) -> None:
        calls = {"n": 0}

        def flaky() -> str:
            calls["n"] += 1
            if calls["n"] < 3:
                raise HttpRetryableError(429, "rate limit")
            return '{"action":"done","step_label":"OK"}'

        slept: List[float] = []
        res = RetryExecutor.run_with_retry(flaky, sleep_fn=slept.append)
        self.assertIn("done", res)
        self.assertEqual(calls["n"], 3)
        self.assertEqual(slept, [2.0, 2.0])

        repair_calls: List[Optional[str]] = []

        def bad_then_good(hint: Optional[str]) -> str:
            repair_calls.append(hint)
            if hint is None:
                return "not-json-at-all"
            return '{"action":"clear_annotations","step_label":"Temizlendi"}'

        repaired = RetryExecutor.parse_with_json_repair(bad_then_good, sleep_fn=lambda _: None)
        self.assertEqual(repaired.action, "clear_annotations")
        self.assertEqual(len(repair_calls), 2)
        self.assertIsNotNone(repair_calls[1])

    def test_double_esc_and_user_takeover(self) -> None:
        esc = DoubleEscDetector(window_sec=1.0)
        self.assertFalse(esc.register_esc(now=10.0))
        self.assertTrue(esc.register_esc(now=10.8))
        self.assertFalse(esc.register_esc(now=11.0))
        self.assertFalse(esc.register_esc(now=12.5))

        td = UserTakeoverDetector(threshold_px=38.0)
        td.mark_agent_move((100, 100), duration_sec=0.3, now=0.0)
        self.assertIsNone(td.check_mouse_position((200, 200), now=0.2))  # Ajan hareket penceresi
        self.assertIsNone(td.check_mouse_position((110, 110), now=2.0))  # Küçük titreme
        self.assertIsNotNone(td.check_mouse_position((160, 100), now=2.0))  # Kullanıcı müdahalesi

        td.mark_agent_key(duration_sec=0.4, now=5.0)
        self.assertIsNone(td.register_physical_key(now=5.2))
        self.assertIsNotNone(td.register_physical_key(now=6.0))

    def test_sensitive_action_guard(self) -> None:
        self.assertIsNotNone(SensitiveActionGuard.check_action(AgentAction(action="click", step_label="Mesajı gönder")))
        self.assertIsNotNone(SensitiveActionGuard.check_action(AgentAction(action="click", step_label="Dosyayı kalıcı sil")))
        self.assertIsNotNone(SensitiveActionGuard.check_action(AgentAction(action="click", step_label="Satın al")))
        self.assertIsNotNone(SensitiveActionGuard.check_action(AgentAction(action="hotkey", keys=["shift", "delete"])))
        self.assertIsNotNone(SensitiveActionGuard.check_action(AgentAction(action="click", confirm_required=True)))
        self.assertIsNone(SensitiveActionGuard.check_action(AgentAction(action="click", step_label="Ayarları aç")))
        self.assertIsNone(SensitiveActionGuard.check_action(AgentAction(action="annotate_screen", step_label="Sil butonunu göster")))

    def test_safe_paste_text_restores_clipboard_and_preserves_turkish(self) -> None:
        state = {"clip": "Önceki pano değeri", "events": []}

        def copy_fn(val: str) -> None:
            state["clip"] = val
            state["events"].append(("copy", val))

        def get_fn() -> str:
            return state["clip"]

        def hotkey_fn(*keys: str) -> None:
            state["events"].append(("hotkey", "+".join(keys)))

        def press_fn(key: str) -> None:
            state["events"].append(("press", key))

        scheduled: List[Tuple[float, Callable[[], None]]] = []
        sample = "Merhaba Dünya! ğüşiöç ĞÜŞİÖÇ"
        safe_paste_text(
            sample,
            clear_first=True,
            submit=True,
            copy_fn=copy_fn,
            paste_get_fn=get_fn,
            hotkey_fn=hotkey_fn,
            press_fn=press_fn,
            sleep_fn=lambda _: None,
            schedule_fn=lambda d, fn: scheduled.append((d, fn)),
        )
        self.assertEqual(state["clip"], sample)
        self.assertIn(("hotkey", "ctrl+a"), state["events"])
        self.assertIn(("hotkey", "ctrl+v"), state["events"])
        self.assertIn(("press", "enter"), state["events"])
        self.assertEqual(len(scheduled), 1)
        self.assertAlmostEqual(scheduled[0][0], CLIPBOARD_RESTORE_DELAY_SEC)
        scheduled[0][1]()
        self.assertEqual(state["clip"], "Önceki pano değeri")

    def test_config_defaults_preserve_user_preferences(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            cfg_path = Path(tmp) / "config.json"
            mgr = ConfigManager(cfg_path)
            cfg = mgr.load()
            self.assertEqual(cfg.model, "gemini-3.5-flash-lite")
            self.assertFalse(cfg.tts_enabled)
            self.assertEqual(cfg.action_speed, "normal")
            self.assertEqual(INPUT_HINT_TR, "Komut yaz...")

    def test_model_chain_failover_sticky_and_compression_constants(self) -> None:
        expected = (
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-helium",
            "gemini-3.6-flash",
            "gemini-3.1-flash-lite",
        )
        self.assertEqual(MODEL_CHAIN, expected)
        self.assertEqual(tuple(build_model_chain("gemini-3.5-flash-lite")), expected)
        self.assertEqual(tuple(build_model_chain("gemini-2.5-flash")), expected)
        self.assertEqual(CAPTURE_MAX_WIDTH, 720)
        self.assertEqual(CAPTURE_JPEG_QUALITY, 72)

        session = ModelChainSession(expected)
        called: List[str] = []
        switches: List[Tuple[str, Optional[int]]] = []
        slept_buckets: List[float] = []
        cur_sleep = {"v": 0.0}

        def sleep_fn(sec: float) -> None:
            cur_sleep["v"] += sec

        def call_model(model: str, _hint: Optional[str]) -> str:
            if cur_sleep["v"] > 0:
                slept_buckets.append(round(cur_sleep["v"], 2))
                cur_sleep["v"] = 0.0
            called.append(model)
            if model == "gemini-3.5-flash-lite":
                raise HttpRetryableError(503, '{"error":{"message":"Overloaded"}}')
            if model == "gemini-3.8-flash":
                raise HttpRetryableError(429, "Quota exceeded")
            return '{"action":"click","params":{"x":400,"y":300},"expected_screen":"Menu","progress":"yaklasiyor"}'

        act = ModelChainExecutor.execute(
            session=session,
            call_model=call_model,
            sleep_fn=sleep_fn,
            on_model_switch=lambda nxt, code: switches.append((nxt, code)),
        )
        self.assertEqual(act.action, "click")
        self.assertEqual(act.expected_screen, "Menu")
        self.assertEqual(act.progress, "yaklasiyor")
        self.assertEqual(called, ["gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-helium"])
        self.assertEqual(slept_buckets, [0.6, 0.6])
        self.assertEqual(switches, [("gemini-3.8-flash", 503), ("gemini-helium", 429)])
        self.assertTrue(session.is_using_fallback)
        self.assertEqual(session.current_model, "gemini-helium")

        # Next call stays sticky on gemini-helium
        called2: List[str] = []
        act2 = ModelChainExecutor.execute(
            session=session,
            call_model=lambda m, _h: (called2.append(m) or '{"action":"done","step_label":"OK"}'),
            sleep_fn=lambda _: None,
        )
        self.assertEqual(act2.action, "done")
        self.assertEqual(called2, ["gemini-helium"])

        # All 5 models failing -> full HTTP code + short message
        fail_session = ModelChainSession(expected)
        with self.assertRaises(RuntimeError) as ctx:
            ModelChainExecutor.execute(
                session=fail_session,
                call_model=lambda _m, _h: (_ for _ in ()).throw(HttpRetryableError(503, '{"error":{"message":"Busy now"}}')),
                sleep_fn=lambda _: None,
            )
        self.assertIn("503", str(ctx.exception))
        self.assertIn("Busy now", str(ctx.exception))

        # FatalApiError (401) stops immediately on first model
        fatal_calls = {"n": 0}

        def fatal_call(_m: str, _h: Optional[str]) -> str:
            fatal_calls["n"] += 1
            raise FatalApiError("HTTP 401")

        with self.assertRaises(FatalApiError):
            ModelChainExecutor.execute(session=ModelChainSession(expected), call_model=fatal_call, sleep_fn=lambda _: None)
        self.assertEqual(fatal_calls["n"], 1)

    def test_desktop_recovery_planner_nav_guard_and_obstacle_detector(self) -> None:
        parsed = AgentActionParser.parse_strict(
            '{"action":"click","params":{"x":100,"y":200},"expected_screen":"Arama sayfası","progress":"stalled"}'
        )
        self.assertEqual(parsed.expected_screen, "Arama sayfası")
        self.assertEqual(parsed.progress, "ayni")

        # Obstacle detector: UAC requires direct handoff; login/CAPTCHA gives prompt hint
        uac = DesktopObstacleDetector.detect_window_context("Kullanıcı Hesabı Denetimi")
        self.assertIsNotNone(uac)
        self.assertTrue(uac.needs_direct_handoff)

        login = DesktopObstacleDetector.detect_window_context("Oturum aç - Google Chrome")
        self.assertIsNotNone(login)
        self.assertFalse(login.needs_direct_handoff)

        self.assertIsNone(DesktopObstacleDetector.detect_window_context("Adsız - Not Defteri"))

        # Nav guard: redundant open_app blocked when already in foreground
        nav = DesktopNavigationGuard()
        self.assertFalse(nav.evaluate_open_app("not defteri", "Adsız - Notepad").allowed)
        self.assertTrue(nav.evaluate_open_app("chrome", "Adsız - Notepad").allowed)
        nav.record_open_app("chrome")
        nav.record_open_app("chrome")
        self.assertFalse(nav.evaluate_open_app("chrome", "Masaüstü").allowed)

        # Recovery planner: repeated action blocked + ping-pong oscillation + handoff reset
        rec = DesktopRecoveryPlanner()
        rec.observe_new_screen("S1", screen_changed=True, previous_progress="")
        self.assertTrue(rec.evaluate_before_execution("S1", "click", "click:10:20", unchanged_count=0).allow_execution)
        rec.record_executed("S1", "click", "click:10:20", "Ayarlar")
        rec.observe_new_screen("S1", screen_changed=False, previous_progress="ayni")
        d2 = rec.evaluate_before_execution("S1", "click", "click:10:20", unchanged_count=1)
        self.assertFalse(d2.allow_execution)
        self.assertIn("double_click", d2.warning_for_prompt or "")
        self.assertIn("Ayarlar", rec.build_prompt_recovery_context(unchanged_count=1) or "")

        d3 = rec.evaluate_before_execution("S1", "click", "click:10:20", unchanged_count=2)
        self.assertFalse(d3.allow_execution)
        self.assertTrue(d3.escalate_to_handoff)

        rec.observe_new_screen("S2", screen_changed=True, previous_progress="yaklasiyor")
        rec.observe_new_screen("S1", screen_changed=True, previous_progress="uzaklasti")
        rec.observe_new_screen("S2", screen_changed=True, previous_progress="uzaklasti")
        self.assertTrue(rec.has_ping_pong_oscillation())
        rec.reset_on_user_steering_or_handoff()
        self.assertFalse(rec.has_ping_pong_oscillation())
        self.assertEqual(rec.last_expected_screen, "")


def main(argv: Sequence[str]) -> int:
    if "--self-test" in argv:
        suite = unittest.defaultTestLoader.loadTestsFromTestCase(SkydivePcSelfTests)
        runner = unittest.TextTestRunner(verbosity=2)
        result = runner.run(suite)
        return 0 if result.wasSuccessful() else 1

    app = SkydivePillApp()
    app.run()
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
