#!/usr/bin/env python3
"""Persistent lightweight MuMu12 nemu_ipc capture worker for OASA Build Console."""
from __future__ import annotations

import base64
import json
import os
import sys
from pathlib import Path

ENGINE_DIR = Path(os.environ.get("OASA_ENGINE_DIR", r"E:\OASA\OnmyojiAutoScript"))
if str(ENGINE_DIR) not in sys.path:
    sys.path.insert(0, str(ENGINE_DIR))


def _resolve_nemu_folder() -> str:
    cfg_path = ENGINE_DIR / "config" / "oas1.json"
    if cfg_path.is_file():
        try:
            data = json.loads(cfg_path.read_text(encoding="utf-8", errors="replace"))
            exe = str(data.get("script", {}).get("device", {}).get("emulatorinfo_path", "")).strip()
            if exe:
                p = Path(exe)
                if p.parent.name.lower() in ("nx_main", "shell"):
                    return str(p.parent.parent)
                return str(p.parent)
        except Exception:
            pass
    for candidate in (
        r"E:\Program Files\Netease\MuMu",
        r"C:\Program Files\Netease\MuMuPlayer-12.0",
        r"D:\Program Files\Netease\MuMuPlayer-12.0",
    ):
        if Path(candidate).exists():
            return candidate
    return r"E:\Program Files\Netease\MuMu"


ONMYOJI_PACKAGES = (
    "com.netease.onmyoji.wyzymnqsd_cps",
    "com.netease.onmyoji",
    "com.netease.onmyoji.bili",
    "com.netease.onmyoji.huawei",
    "com.netease.onmyoji.mi",
    "com.netease.onmyoji.uc",
    "com.netease.onmyoji.qihoo",
    "com.netease.onmyoji.vivo",
    "com.netease.onmyoji.nearme.gamecenter",
)


def _auto_detect_display_id(ipc) -> int:
    fn = getattr(ipc.lib, "nemu_get_display_id", None)
    if fn is None:
        return 0
    for pkg in ONMYOJI_PACKAGES:
        try:
            did = int(fn(ipc.connect_id, pkg.encode("utf-8"), 0))
            if did > 0:
                return did
        except Exception:
            continue
    return 0


def main() -> None:
    real_stdout = sys.stdout
    sys.stdout = sys.stderr

    import cv2
    from module.device.method.nemu_ipc import NemuIpcImpl

    nemu_folder = _resolve_nemu_folder()
    ipc = None
    cur_key = (0, -1)

    def send_json(obj: dict) -> None:
        real_stdout.write(json.dumps(obj, ensure_ascii=False) + "\n")
        real_stdout.flush()

    def ensure_ipc(instance_id: int = 0, display_id: int = -1):
        nonlocal ipc, cur_key
        key = (int(instance_id), int(display_id))
        if ipc is not None and cur_key != key:
            try:
                ipc.disconnect()
            except Exception:
                pass
            ipc = None
        if ipc is None:
            ipc = NemuIpcImpl(nemu_folder=nemu_folder, instance_id=key[0], display_id=max(0, key[1]))
            ipc.connect()
            if key[1] < 0:
                ipc.display_id = _auto_detect_display_id(ipc)
            cur_key = key
        elif key[1] < 0 and ipc.display_id == 0:
            detected = _auto_detect_display_id(ipc)
            if detected > 0:
                ipc.display_id = detected
        return ipc

    def grab_bgr(instance_id: int = 0, display_id: int = -1):
        nonlocal ipc
        try:
            img = ensure_ipc(instance_id, display_id).screenshot()
        except Exception:
            if ipc is not None:
                try:
                    ipc.disconnect()
                except Exception:
                    pass
            ipc = None
            img = ensure_ipc(instance_id, display_id).screenshot()
        if img is None:
            raise RuntimeError("nemu_ipc returned empty frame")
        if len(img.shape) == 3 and img.shape[2] == 4:
            img = cv2.cvtColor(img, cv2.COLOR_RGBA2BGR)
        elif len(img.shape) == 3 and img.shape[2] == 3:
            img = cv2.cvtColor(img, cv2.COLOR_RGB2BGR)
        cv2.flip(img, 0, dst=img)
        return img

    # Signal ready
    send_json({"ready": True, "nemu_folder": nemu_folder})

    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
            cmd = req.get("cmd", "")
            if cmd == "quit":
                break
            inst_id = int(req.get("instance_id", 0))
            disp_id = int(req.get("display_id", -1))
            if cmd == "frame":
                img = grab_bgr(inst_id, disp_id)
                h, w = img.shape[:2]
                ok, buf = cv2.imencode(".jpg", img, [int(cv2.IMWRITE_JPEG_QUALITY), 95])
                if not ok:
                    raise RuntimeError("jpeg encode failed")
                b64 = base64.b64encode(buf.tobytes()).decode("ascii")
                resp = {"ok": True, "width": int(w), "height": int(h), "jpeg_b64": b64}
            elif cmd == "snap":
                out_path = Path(str(req.get("path", "")))
                if not str(out_path):
                    raise RuntimeError("missing output path")
                out_path.parent.mkdir(parents=True, exist_ok=True)
                img = grab_bgr(inst_id, disp_id)
                h, w = img.shape[:2]
                ok, buf = cv2.imencode(".png", img)
                if not ok:
                    raise RuntimeError("png encode failed")
                out_path.write_bytes(buf.tobytes())
                resp = {"ok": True, "width": int(w), "height": int(h), "size": len(buf), "path": str(out_path)}
            else:
                resp = {"ok": False, "error": f"unknown cmd: {cmd}"}
        except Exception as exc:
            resp = {"ok": False, "error": f"{type(exc).__name__}: {exc}"}
        send_json(resp)

    if ipc is not None:
        try:
            ipc.disconnect()
        except Exception:
            pass


if __name__ == "__main__":
    main()
