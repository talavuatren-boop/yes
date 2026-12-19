"""Optional homr worker wrapping liebharc/homr CLI (AGPL-3.0 + separation notice; weights CC-BY-SA-4.0)."""
import os
import shutil
import subprocess
import tempfile
import time
from pathlib import Path

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

app = FastAPI(title="homr Worker (AGPL-3.0)")
ALLOWED_EXT = {".pdf", ".png", ".jpg", ".jpeg"}


class JobRequest(BaseModel):
    input_path: str


@app.get("/health")
def health():
    binary = shutil.which("homr")
    return {
        "engine": "homr",
        "version": os.environ.get("HOMR_VERSION", "unknown"),
        "license": "AGPL-3.0 (separation notice) / CC-BY-SA-4.0 weights",
        "available": binary is not None,
        "binary": binary,
    }


@app.post("/run")
def run_job(req: JobRequest):
    src = Path(req.input_path).resolve()
    if not src.exists() or src.suffix.lower() not in ALLOWED_EXT:
        raise HTTPException(status_code=400, detail="Unsupported or missing input file.")
    t0 = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="homr_") as tmp:
        out_xml = Path(tmp) / "score.musicxml"
        try:
            proc = subprocess.run(
                ["homr", "--input", str(src), "--output", str(out_xml)],
                capture_output=True,
                text=True,
                timeout=int(os.environ.get("ENGINE_TIMEOUT_SEC", "360")),
            )
            if proc.returncode != 0 or not out_xml.exists():
                # Fallback lookup if homr writes next to input
                candidates = sorted(Path(tmp).rglob("*.musicxml")) + sorted(src.parent.glob(f"{src.stem}*.musicxml"))
                if not candidates:
                    raise RuntimeError(proc.stderr.strip()[-500:] or f"homr exit {proc.returncode}")
                xml_text = candidates[0].read_text(encoding="utf-8", errors="replace")
            else:
                xml_text = out_xml.read_text(encoding="utf-8", errors="replace")
            return {
                "engine": "homr",
                "status": "ok",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "musicxml": xml_text,
            }
        except Exception as exc:
            return {
                "engine": "homr",
                "status": "error",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "error": str(exc),
            }
