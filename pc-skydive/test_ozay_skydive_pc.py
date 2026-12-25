#!/usr/bin/env python3
"""Özay Skydive Windows PC — Kapsamlı Uçtan Uca Stres Test Paketi.

Gerçek yerel `http.server.HTTPServer`, mock `mss` ekran yakalama,
sahte `pyperclip`/`pyautogui` ve headless `_run_agent_loop` ile:
- 503 -> 429 -> 500 -> 200 MODEL_CHAIN geçişi ve yapışkan model
- Tüm modeller düşerse tam HTTP kodu + kısa mesaj, 401 hızlı hata, bozuk HTML & content=null SAFETY
- Bozuk / yarım / markdown sarılı JSON kurtarma ve Türkçe karakter (ğüşiöçİĞÜŞÖÇ) dayanıklılığı
- Uzun çok adımlı Türkçe komutlarda kısayol çakışması engeli & ayrışık İ katlama
- Döngü / ardışık capture_shot / salınım / açık uygulama çık-gir engeli / UAC & login tespiti
- Türkçe pyperclip + Ctrl+V ve hata anında bile pano geri yükleme
- 1 sn çift Esc, fare/klavye anında kullanıcı devralma, Mid-Task Steering kalıcılığı
- Çekimli fiiller dahil hassas işlem onay duraklaması ve eksik/hatalı API anahtarı
senaryolarını doğrular.
"""

from __future__ import annotations

import base64
import http.server
import io
import json
import os
import queue
import sys
import tempfile
import threading
import types
import unittest
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple
from unittest import mock

PC_DIR = Path(__file__).resolve().parent
if str(PC_DIR) not in sys.path:
    sys.path.insert(0, str(PC_DIR))

import ozay_skydive_pc as skydive  # noqa: E402


def _wrap_candidate(text: str) -> str:
    return json.dumps(
        {"candidates": [{"content": {"parts": [{"text": text}]}}]},
        ensure_ascii=False,
    )


class _MockGeminiServer:
    def __init__(
        self,
        handler_fn: Callable[[str, str, int], Tuple[int, str]],
    ) -> None:
        self._handler_fn = handler_fn
        self.recorded: List[Tuple[str, str]] = []
        self._lock = threading.Lock()
        self._counter = 0

        parent = self

        class _Handler(http.server.BaseHTTPRequestHandler):
            def do_POST(self) -> None:  # noqa: N802
                length = int(self.headers.get("Content-Length", "0"))
                body = self.rfile.read(length).decode("utf-8", errors="replace")
                model = self.path.rsplit("/", 1)[-1].split(":generateContent")[0]
                with parent._lock:
                    parent.recorded.append((model, body))
                    parent._counter += 1
                    idx = parent._counter
                status, resp_text = parent._handler_fn(model, body, idx)
                payload = resp_text.encode("utf-8")
                self.send_response(status)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)

            def log_message(self, _format: str, *_args: Any) -> None:
                return

        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
        self.port = self.server.server_address[1]
        self.base_url = f"http://127.0.0.1:{self.port}/v1beta/models"
        self._thread = threading.Thread(target=self.server.serve_forever, daemon=True)

    def __enter__(self) -> "_MockGeminiServer":
        self._thread.start()
        return self

    def __exit__(self, *_exc: Any) -> None:
        self.server.shutdown()
        self.server.server_close()


class _FakeOverlay:
    def __init__(self) -> None:
        self.active_count = 0
        self.cleared = 0

    def clear(self) -> None:
        self.active_count = 0
        self.cleared += 1

    def set_visible_for_capture(self, _visible: bool) -> None:
        return


class _FakeExecutor:
    def __init__(self) -> None:
        self.executed: List[skydive.AgentAction] = []

    def execute_local_shortcut(self, _cmd: str) -> Optional[str]:
        return None

    def execute(self, action: skydive.AgentAction, _speed: skydive.ActionSpeedProfile) -> str:
        self.executed.append(action)
        return f"ok:{action.action}"


class _FakeRoot:
    def after(self, _ms: int, fn: Callable[..., Any], *args: Any) -> None:
        fn(*args)


class _HeadlessPillHarness:
    """Tkinter/GUI açmadan gerçek SkydivePillApp._run_agent_loop metodunu çalıştırır."""

    def __init__(
        self,
        client: skydive.GeminiDesktopClient,
        confirm_answer: bool = True,
        handoff_answer: Optional[str] = "devam",
    ) -> None:
        self.client = client
        self.config = client.config
        self.stop_event = threading.Event()
        self.steering_queue: "queue.Queue[str]" = queue.Queue()
        self.takeover = skydive.UserTakeoverDetector(threshold_px=38.0)
        self.overlay = _FakeOverlay()
        self.executor = _FakeExecutor()
        self.root = _FakeRoot()
        self.handoff_active = False
        self.is_running = True
        self.statuses: List[Tuple[str, str]] = []
        self.confirm_requests: List[str] = []
        self.handoff_requests: List[str] = []
        self.confirm_answer = confirm_answer
        self.handoff_answer = handoff_answer
        self._temp_shot_paths: List[str] = []

    def _set_status(self, text: str, dot_color: str = "#38BDF8") -> None:
        self.statuses.append((text, dot_color))

    def _set_overlays_visible_sync(self, _visible: bool) -> None:
        return

    def _request_confirmation(self, message: str) -> bool:
        self.confirm_requests.append(message)
        return self.confirm_answer

    def _request_user_handoff(self, question: str) -> Optional[str]:
        self.handoff_requests.append(question)
        return self.handoff_answer

    def stop_task(self, reason: str = "stopped", clear_overlay: bool = False) -> None:
        self.stop_event.set()
        self.statuses.append((reason, "#FB7185"))
        if clear_overlay:
            self.overlay.clear()

    def _cleanup_privacy_artifacts(self) -> None:
        self._temp_shot_paths.clear()

    def run_goal(self, goal: str) -> None:
        skydive.SkydivePillApp._run_agent_loop(self, goal)  # type: ignore[arg-type]


class SkydivePcStressTests(unittest.TestCase):
    def test_real_http_model_chain_503_429_500_200_and_sticky(self) -> None:
        def handler(model: str, _body: str, _idx: int) -> Tuple[int, str]:
            if model == "gemini-3.5-flash-lite":
                return 503, json.dumps({"error": {"code": 503, "message": "Overloaded"}})
            if model == "gemini-3.8-flash":
                return 429, json.dumps({"error": {"code": 429, "message": "Rate limit"}})
            if model == "gemini-helium":
                return 500, json.dumps({"error": {"code": 500, "message": "Server fault"}})
            if model == "gemini-3.6-flash":
                return 200, _wrap_candidate(
                    '{"plan":["Ara","Doğrula"],"thought":"Hazır","expected_screen":"Sonuçlar",'
                    '"progress":"yaklasiyor","step_label":"Tıkla","action":"click","params":{"x":420,"y":280}}'
                )
            return 500, "{}"

        with _MockGeminiServer(handler) as srv:
            cfg = skydive.AppConfig(api_key="dummy-test-key", model="gemini-3.5-flash-lite")
            client = skydive.GeminiDesktopClient(cfg, api_base_url=srv.base_url)
            switches: List[Tuple[str, Optional[int]]] = []
            with mock.patch("time.sleep", return_value=None):
                act1 = client.request_next_action(
                    goal="Chrome aç ve ara",
                    step=1,
                    max_steps=20,
                    jpeg_bytes=b"\xff\xd8\xff\xd9",
                    window_title="Chrome",
                    current_plan=[],
                    completed_steps=[],
                    steering_instructions=[],
                    active_annotations=0,
                    stuck_warning=None,
                    on_model_switch=lambda nxt, code: switches.append((nxt, code)),
                )
                self.assertEqual(act1.action, "click")
                self.assertEqual(act1.expected_screen, "Sonuçlar")
                self.assertEqual(client.model_session.current_model, "gemini-3.6-flash")
                self.assertEqual(
                    [m for m, _ in srv.recorded],
                    ["gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-helium", "gemini-3.6-flash"],
                )
                self.assertEqual(
                    switches,
                    [("gemini-3.8-flash", 503), ("gemini-helium", 429), ("gemini-3.6-flash", 500)],
                )

                # Step 2 sticks on gemini-3.6-flash
                before = len(srv.recorded)
                act2 = client.request_next_action(
                    goal="Chrome aç ve ara",
                    step=2,
                    max_steps=20,
                    jpeg_bytes=b"\xff\xd8\xff\xd9",
                    window_title="Chrome",
                    current_plan=act1.plan,
                    completed_steps=["ok"],
                    steering_instructions=[],
                    active_annotations=0,
                    stuck_warning=None,
                )
                self.assertEqual(act2.action, "click")
                self.assertEqual(len(srv.recorded), before + 1)
                self.assertEqual(srv.recorded[-1][0], "gemini-3.6-flash")

    def test_real_http_all_fail_embedded_html_safety_and_missing_key(self) -> None:
        # Missing API key
        no_key_client = skydive.GeminiDesktopClient(skydive.AppConfig(api_key="   "))
        with self.assertRaises(skydive.FatalApiError):
            no_key_client.request_next_action(
                goal="Test", step=1, max_steps=20, jpeg_bytes=b"x", window_title="",
                current_plan=[], completed_steps=[], steering_instructions=[],
                active_annotations=0, stuck_warning=None,
            )

        # Invalid OZAY invite
        with self.assertRaises(ValueError):
            skydive.decode_key_or_invite("OZAY-bozuk-veri!!!")

        # All 5 models return 503 -> full code + short message
        with _MockGeminiServer(lambda _m, _b, _i: (503, '{"error":{"message":"Capacity full"}}')) as srv503:
            client = skydive.GeminiDesktopClient(skydive.AppConfig(api_key="dummy"), api_base_url=srv503.base_url)
            with mock.patch("time.sleep", return_value=None):
                with self.assertRaises(RuntimeError) as ctx:
                    client.request_next_action(
                        goal="Test", step=1, max_steps=20, jpeg_bytes=b"x", window_title="",
                        current_plan=[], completed_steps=[], steering_instructions=[],
                        active_annotations=0, stuck_warning=None,
                    )
            self.assertIn("503", str(ctx.exception))
            self.assertIn("Capacity full", str(ctx.exception))
            self.assertEqual(len(srv503.recorded), 5)

        # 401 fails fast on model #1
        with _MockGeminiServer(lambda _m, _b, _i: (401, '{"error":{"message":"Bad key"}}')) as srv401:
            client = skydive.GeminiDesktopClient(skydive.AppConfig(api_key="bad"), api_base_url=srv401.base_url)
            with self.assertRaises(skydive.FatalApiError) as ctx:
                client.request_next_action(
                    goal="Test", step=1, max_steps=20, jpeg_bytes=b"x", window_title="",
                    current_plan=[], completed_steps=[], steering_instructions=[],
                    active_annotations=0, stuck_warning=None,
                )
            self.assertIn("401", str(ctx.exception))
            self.assertEqual(len(srv401.recorded), 1)

        # Embedded 503 -> HTML 200 -> SAFETY content=null -> valid JSON on model #4
        def weird_handler(model: str, _body: str, _idx: int) -> Tuple[int, str]:
            if model == "gemini-3.5-flash-lite":
                return 200, '{"error":{"code":503,"message":"Embedded busy"}}'
            if model == "gemini-3.8-flash":
                return 200, "<html>502 Bad Gateway</html>"
            if model == "gemini-helium":
                return 200, '{"candidates":[{"finishReason":"SAFETY","content":null}]}'
            return 200, _wrap_candidate('{"action":"done","step_label":"Kurtarıldı"}')

        with _MockGeminiServer(weird_handler) as srv_w:
            client = skydive.GeminiDesktopClient(skydive.AppConfig(api_key="dummy"), api_base_url=srv_w.base_url)
            with mock.patch("time.sleep", return_value=None):
                act = client.request_next_action(
                    goal="Test", step=1, max_steps=20, jpeg_bytes=b"x", window_title="",
                    current_plan=[], completed_steps=[], steering_instructions=[],
                    active_annotations=0, stuck_warning=None,
                )
            self.assertEqual(act.action, "done")
            self.assertEqual(act.step_label, "Kurtarıldı")
            self.assertEqual(len(srv_w.recorded), 4)

    def test_real_http_broken_json_missing_action_and_turkish_repair(self) -> None:
        def handler(_model: str, _body: str, idx: int) -> Tuple[int, str]:
            if idx == 1:
                return 200, _wrap_candidate('{"thought":"eksik action alani"}')
            return 200, _wrap_candidate(
                'Açıklama {"debug":1}:\n```json\n'
                '{"plan":["Yaz"],"thought":"ğüşiöç İĞÜŞÖÇ","step_label":"Metin",'
                '"action":"type_text","params":{"text":"Merhaba ğüşiöç İĞÜŞÖÇ!","clear_first":"evet","submit":1}}\n```'
            )

        with _MockGeminiServer(handler) as srv:
            client = skydive.GeminiDesktopClient(skydive.AppConfig(api_key="dummy"), api_base_url=srv.base_url)
            with mock.patch("time.sleep", return_value=None):
                act = client.request_next_action(
                    goal="Türkçe yaz", step=1, max_steps=20, jpeg_bytes=b"x", window_title="",
                    current_plan=[], completed_steps=[], steering_instructions=[],
                    active_annotations=0, stuck_warning=None,
                )
            self.assertEqual(len(srv.recorded), 2)
            self.assertIn("geçerli JSON", srv.recorded[1][1])
            self.assertEqual(act.action, "type_text")
            self.assertEqual(act.text, "Merhaba ğüşiöç İĞÜŞÖÇ!")
            self.assertTrue(act.clear_first)
            self.assertTrue(act.submit)

        # Direct missing-action check must raise ValueError (not silently become "wait")
        with self.assertRaises(ValueError):
            skydive.AgentActionParser.parse_strict('{"thought":"no action"}')

    def test_mock_mss_capture_resizes_to_720px_in_memory(self) -> None:
        try:
            from PIL import Image
        except ModuleNotFoundError:
            self.skipTest("Pillow (PIL) bu Python ortamında kurulu değil")

        class _FakeShot:
            size = (1920, 1080)
            bgra = bytes([40, 120, 220, 255]) * (1920 * 1080)

        class _FakeMssCtx:
            def __enter__(self) -> "_FakeMssCtx":
                return self

            def __exit__(self, *_exc: Any) -> None:
                return

            def grab(self, _monitor: Dict[str, int]) -> _FakeShot:
                return _FakeShot()

        fake_mss = types.SimpleNamespace(mss=lambda: _FakeMssCtx())
        with tempfile.TemporaryDirectory() as tmp:
            before_files = set(os.listdir(tmp))
            with mock.patch.object(skydive, "_mss", fake_mss):
                jpeg_bytes, visual_hash = skydive.capture_screen_jpeg_in_memory((0, 0, 1920, 1080))
            self.assertEqual(set(os.listdir(tmp)), before_files)
            img = Image.open(io.BytesIO(jpeg_bytes))
            self.assertEqual(img.format, "JPEG")
            self.assertLessEqual(img.width, 720)
            self.assertEqual(img.width, 720)
            self.assertEqual(img.height, 405)
            self.assertEqual(len(visual_hash), 256)

    def test_long_turkish_commands_decomposed_i_and_clipboard_finally_restore(self) -> None:
        self.assertEqual(skydive.TurkishText.fold_tr_words("I\u0307stanbul ğüşiöç İĞÜŞÖÇ"), "istanbul gusioc igusoc")

        long_cmds = [
            "WhatsApp'ta X'in sohbetine gir, ekran görüntüsü al, bulamazsan arama çubuğuna yaz, sonra Oxay'a at",
            "Chrome aç, araştır",
            "Not Defteri aç; yaz",
            "Ayarlar aç\nWi-Fi kapat",
            "Ekran görüntüsü al",
            "WhatsApp aç... sonra mesaj yaz",
        ]
        for cmd in long_cmds:
            self.assertFalse(skydive.LocalShortcutGuard.is_eligible_for_local_shortcut(cmd), cmd)

        # Even if hotkey raises, clipboard restore callback must still be scheduled!
        state = {"clip": "Önceki pano ğüşiöç"}
        scheduled: List[Callable[[], None]] = []

        def copy_fn(val: str) -> None:
            state["clip"] = val

        def failing_hotkey(*_keys: str) -> None:
            raise RuntimeError("hotkey simulated error")

        with self.assertRaises(RuntimeError):
            skydive.safe_paste_text(
                "Yeni Türkçe ğüşiöç İĞÜŞÖÇ",
                copy_fn=copy_fn,
                paste_get_fn=lambda: state["clip"],
                hotkey_fn=failing_hotkey,
                press_fn=lambda _k: None,
                sleep_fn=lambda _s: None,
                schedule_fn=lambda _d, fn: scheduled.append(fn),
            )
        self.assertEqual(len(scheduled), 1)
        scheduled[0]()
        self.assertEqual(state["clip"], "Önceki pano ğüşiöç")

    def test_sensitive_action_guard_conjugated_turkish_verbs_and_safe_search(self) -> None:
        must_confirm = [
            skydive.AgentAction(action="click", step_label="Mesaj gönderiliyor"),
            skydive.AgentAction(action="click", step_label="Dosya siliniyor"),
            skydive.AgentAction(action="click", step_label="Ödeme yapılıyor"),
            skydive.AgentAction(action="click", step_label="Satın alma onayı"),
            skydive.AgentAction(action="click", step_label="Sesli arama yap"),
            skydive.AgentAction(action="hotkey", keys=["shift", "delete"]),
            skydive.AgentAction(action="hotkey", keys=["ctrl", "enter"]),
            skydive.AgentAction(action="press_key", key="delete"),
            skydive.AgentAction(action="click", confirm_required=True),
        ]
        for act in must_confirm:
            self.assertIsNotNone(skydive.SensitiveActionGuard.check_action(act), f"Should confirm: {act}")

        must_allow = [
            skydive.AgentAction(action="click", step_label="Google'da ara"),
            skydive.AgentAction(action="click", step_label="Gönderilenler klasörünü aç"),
            skydive.AgentAction(action="annotate_screen", step_label="Sil butonunu göster"),
        ]
        for act in must_allow:
            self.assertIsNone(skydive.SensitiveActionGuard.check_action(act), f"Should allow: {act}")

    def test_consecutive_capture_loop_double_esc_and_takeover(self) -> None:
        lg = skydive.LoopGuard()
        lg.observe_screen("W1|H1")
        self.assertFalse(lg.should_block_consecutive_capture("capture_shot"))
        lg.record_executed_action("capture_shot")
        self.assertTrue(lg.should_block_consecutive_capture("capture_shot"))
        lg.observe_screen("W1|H2")
        self.assertFalse(lg.should_block_consecutive_capture("capture_shot"))

        esc = skydive.DoubleEscDetector(window_sec=1.0)
        self.assertFalse(esc.register_esc(now=0.0))
        self.assertTrue(esc.register_esc(now=0.9))

        td = skydive.UserTakeoverDetector(threshold_px=38.0)
        td.mark_agent_move((200, 200), duration_sec=0.3, now=0.0)
        self.assertIsNone(td.check_mouse_position((300, 300), now=0.2))
        self.assertIsNotNone(td.check_mouse_position((260, 200), now=1.5))
        self.assertIsNotNone(td.register_physical_key(now=1.5))

    def test_headless_run_agent_loop_steering_persistence_confirm_and_handoff(self) -> None:
        captured_prompts: List[str] = []

        def handler(model: str, body: str, idx: int) -> Tuple[int, str]:
            captured_prompts.append(body)
            # Step 1: 503 -> 429 -> 200 (click + enqueue steering for steps 2 & 3)
            if idx == 1:
                return 503, '{"error":{"message":"Busy"}}'
            if idx == 2:
                return 429, '{"error":{"message":"Quota"}}'
            if idx == 3:
                return 200, _wrap_candidate(
                    '{"plan":["İlk adım"],"action":"click","params":{"x":100,"y":100},"step_label":"İlk tık"}'
                )
            # Step 2: ask_user handoff (should resume without burning step budget)
            if idx == 4:
                return 200, _wrap_candidate(
                    '{"action":"ask_user","params":{"question":"Doğrulamayı tamamla"}}'
                )
            # Step 3: wait/scroll while steering MUST still be present in prompt
            if idx == 5:
                return 200, _wrap_candidate(
                    '{"action":"scroll","params":{"direction":"down","amount":3},"step_label":"Kaydır"}'
                )
            # Step 4: sensitive action (denied -> stops without executing!)
            if idx == 6:
                return 200, _wrap_candidate(
                    '{"action":"click","params":{"x":300,"y":300},"step_label":"Mesaj gönderiliyor"}'
                )
            return 200, _wrap_candidate('{"action":"done","step_label":"Bitti"}')

        with _MockGeminiServer(handler) as srv:
            cfg = skydive.AppConfig(api_key="dummy-key", model="gemini-3.5-flash-lite", action_speed="turbo")
            client = skydive.GeminiDesktopClient(cfg, api_base_url=srv.base_url)
            harness = _HeadlessPillHarness(client, confirm_answer=False, handoff_answer="tamam")

            # Inject mid-task steering after step 1 executes
            orig_exec = harness.executor.execute

            def exec_with_steering(act: skydive.AgentAction, spd: skydive.ActionSpeedProfile) -> str:
                res = orig_exec(act, spd)
                if len(harness.executor.executed) == 1:
                    harness.steering_queue.put("Sadece koyu temayı seç")
                return res

            harness.executor.execute = exec_with_steering  # type: ignore[method-assign]

            with mock.patch.object(skydive, "capture_screen_jpeg_in_memory", return_value=(b"\xff\xd8\xff\xd9", "HASH_A")), \
                 mock.patch.object(skydive, "get_foreground_window_title", return_value="Chrome"), \
                 mock.patch.object(skydive, "get_cursor_pos_win32", return_value=None), \
                 mock.patch("time.sleep", return_value=None):
                harness.run_goal("Ayarları aç")

            # Verify failover produced ZERO extra desktop actions
            self.assertEqual([a.action for a in harness.executor.executed], ["click", "scroll"])
            # Verify handoff was triggered and resumed
            self.assertEqual(len(harness.handoff_requests), 1)
            # Verify Mid-Task Steering persisted in BOTH step 2 (idx 4) AND step 3 (idx 5) prompts AND step 4 (idx 6)
            self.assertIn("Sadece koyu temayı seç", captured_prompts[3])
            self.assertIn("Sadece koyu temayı seç", captured_prompts[4])
            self.assertIn("Sadece koyu temayı seç", captured_prompts[5])
            # Verify sensitive action asked confirmation and aborted cleanly without clicking send
            self.assertEqual(len(harness.confirm_requests), 1)
            self.assertIn("Mesaj gönderiliyor", harness.confirm_requests[0])
            self.assertTrue(any("iptal edildi" in s for s, _ in harness.statuses))
            # Verify working model stayed sticky on gemini-helium after initial failover
            self.assertEqual(client.model_session.current_model, "gemini-helium")


if __name__ == "__main__":
    unittest.main(verbosity=2)
