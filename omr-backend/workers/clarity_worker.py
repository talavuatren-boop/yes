"""Clarity-OMR worker wrapping clquwu/Clarity-OMR (GPL-3.0 code + CC-BY-SA-4.0 weights)."""
import os
import subprocess
import tempfile
import time
from pathlib import Path

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

app = FastAPI(title="Clarity-OMR Worker (GPL-3.0 / CC-BY-SA-4.0)")
ALLOWED_EXT = {".pdf", ".png", ".jpg", ".jpeg"}
CLARITY_DIR = Path("/opt/Clarity-OMR")


class JobRequest(BaseModel):
    input_path: str


@app.get("/health")
def health():
    script = CLARITY_DIR / "omr.py"
    return {
        "engine": "clarity_omr",
        "license": "GPL-3.0 (code) / CC-BY-SA-4.0 (weights)",
        "available": script.exists(),
    }


@app.post("/run")
def run_job(req: JobRequest):
    src = Path(req.input_path).resolve()
    if not src.exists() or src.suffix.lower() not in ALLOWED_EXT:
        raise HTTPException(status_code=400, detail="Unsupported or missing input file.")
    t0 = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="clarity_") as tmp:
        out_xml = Path(tmp) / "output.musicxml"
        cmd = [
            "python",
            str(CLARITY_DIR / "omr.py"),
            str(src),
            "-o",
            str(out_xml),
            "--device",
            os.environ.get("CLARITY_DEVICE", "cpu"),
        ]
        if os.environ.get("CLARITY_FAST", "1") == "1":
            cmd.append("--fast")
        try:
            proc = subprocess.run(
                cmd,
                cwd=str(CLARITY_DIR),
                capture_output=True,
                text=True,
                timeout=int(os.environ.get("ENGINE_TIMEOUT_SEC", "240")),
            )
            if proc.returncode != 0:
                raise RuntimeError(proc.stderr.strip()[-500:] or f"Clarity-OMR exit {proc.returncode}")
            if not out_xml.exists():
                raise RuntimeError("Clarity-OMR finished without writing output.musicxml.")
            return {
                "engine": "clarity_omr",
                "status": "ok",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "musicxml": out_xml.read_text(encoding="utf-8", errors="replace"),
            }
        except Exception as exc:
            return {
                "engine": "clarity_omr",
                "status": "error",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "error": str(exc),
            }
