"""Per-task touch trace recorder for anti-ban analysis and timeline heatmap playback."""
from __future__ import annotations

import json
import re
import threading
import time
from datetime import datetime
from pathlib import Path

_MAX_FILES = 60
_FLUSH_INTERVAL_SEC = 1.5
_FLUSH_EVERY_N = 6
_LOCK = threading.Lock()
_ACTIVE: "TouchSession | None" = None


def _safe_token(text: str, fallback: str = "unknown") -> str:
    cleaned = re.sub(r"[^A-Za-z0-9_.-]+", "_", str(text or "").strip())
    return cleaned.strip("._") or fallback


class TouchSession:
    def __init__(self, touch_dir: Path, preset: str, task: str, task_title: str, width: int = 1280, height: int = 720):
        self.touch_dir = Path(touch_dir)
        self.preset = str(preset or "oas1")
        self.task = str(task or "unknown")
        self.task_title = str(task_title or self.task)
        self.width = int(width)
        self.height = int(height)
        now = datetime.now()
        self.started_at = now.strftime("%Y-%m-%d %H:%M:%S")
        self.started_at_ms = int(now.timestamp() * 1000)
        self._start_mono = time.monotonic()
        self._last_flush_mono = self._start_mono
        self._dirty_count = 0
        stamp = now.strftime("%Y-%m-%d_%H_%M_%S")
        self.filename = f"OASA-touch-{_safe_token(self.preset, 'oas1')}-{_safe_token(self.task, 'task')}-{stamp}.json"
        self.path = self.touch_dir / self.filename
        self.status = "running"
        self.ended_at = ""
        self.detail = ""
        self.events: list[dict] = []

    def add(self, event_type: str, control: str = "", **fields) -> None:
        t_ms = max(0, int((time.monotonic() - self._start_mono) * 1000))
        item = {"t": t_ms, "type": str(event_type)}
        if control:
            item["control"] = str(control)
        for k, v in fields.items():
            if v is not None:
                item[k] = v
        self.events.append(item)
        self._dirty_count += 1
        now_mono = time.monotonic()
        if self._dirty_count >= _FLUSH_EVERY_N or (now_mono - self._last_flush_mono) >= _FLUSH_INTERVAL_SEC:
            self.flush()

    def _payload(self) -> dict:
        clicks = 0
        long_clicks = 0
        swipes = 0
        drags = 0
        paths = 0
        for ev in self.events:
            tp = ev.get("type")
            if tp == "click":
                clicks += 1
            elif tp == "long_click":
                long_clicks += 1
            elif tp == "swipe":
                swipes += 1
            elif tp == "drag":
                drags += 1
            elif tp == "path":
                paths += 1
        duration_ms = max(0, int((time.monotonic() - self._start_mono) * 1000))
        return {
            "version": 1,
            "filename": self.filename,
            "preset": self.preset,
            "task": self.task,
            "taskTitle": self.task_title,
            "status": self.status,
            "detail": self.detail,
            "width": self.width,
            "height": self.height,
            "startedAt": self.started_at,
            "startedAtMs": self.started_at_ms,
            "endedAt": self.ended_at,
            "durationMs": duration_ms,
            "summary": {
                "total": len(self.events),
                "click": clicks,
                "longClick": long_clicks,
                "swipe": swipes,
                "drag": drags,
                "path": paths,
            },
            "events": self.events,
        }

    def flush(self) -> None:
        if not self.events and self.status == "running":
            return
        try:
            self.touch_dir.mkdir(parents=True, exist_ok=True)
            tmp = self.touch_dir / (self.filename + ".tmp")
            tmp.write_text(json.dumps(self._payload(), ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
            tmp.replace(self.path)
            self._last_flush_mono = time.monotonic()
            self._dirty_count = 0
        except Exception:
            pass

    def finish(self, status: str = "finished", detail: str = "") -> None:
        self.status = str(status or "finished")
        self.detail = str(detail or "")
        self.ended_at = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        if not self.events:
            try:
                if self.path.exists():
                    self.path.unlink()
            except Exception:
                pass
            return
        self.flush()
        try:
            existing = sorted(self.touch_dir.glob("OASA-touch-*.json"), key=lambda p: p.stat().st_mtime, reverse=True)
            for stale in existing[_MAX_FILES:]:
                try:
                    stale.unlink()
                except Exception:
                    pass
        except Exception:
            pass


def start_session(touch_dir: Path | None, preset: str, task: str, task_title: str) -> TouchSession | None:
    global _ACTIVE
    if touch_dir is None:
        return None
    sess = TouchSession(touch_dir, preset, task, task_title)
    with _LOCK:
        _ACTIVE = sess
    return sess


def record_touch(event_type: str, control: str = "", **fields) -> None:
    with _LOCK:
        sess = _ACTIVE
    if sess is None:
        return
    try:
        sess.add(event_type, control=control, **fields)
    except Exception:
        pass


def finish_session(sess: TouchSession | None, status: str = "finished", detail: str = "") -> None:
    global _ACTIVE
    if sess is None:
        return
    try:
        sess.finish(status=status, detail=detail)
    finally:
        with _LOCK:
            if _ACTIVE is sess:
                _ACTIVE = None
