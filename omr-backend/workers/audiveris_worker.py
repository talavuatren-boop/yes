"""Audiveris worker wrapping Audiveris/audiveris CLI (AGPL-3.0 License).

AGPL-3.0 NOTICE: Deploying this worker over a network requires making the corresponding
source code available under AGPL-3.0. Official source: https://github.com/Audiveris/audiveris
"""
import os
import shutil
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

app = FastAPI(title="Audiveris Worker (AGPL-3.0)")
ALLOWED_EXT = {".pdf", ".png", ".jpg", ".jpeg"}


class JobRequest(BaseModel):
    input_path: str


def _extract_musicxml(out_dir: Path) -> str:
    for mxl in sorted(out_dir.rglob("*.mxl")):
        with zipfile.ZipFile(mxl, "r") as zf:
            for name in zf.namelist():
                if name.endswith((".musicxml", ".xml")) and "META-INF" not in name:
                    return zf.read(name).decode("utf-8", errors="replace")
    for ext in ("*.musicxml", "*.xml"):
        for p in sorted(out_dir.rglob(ext)):
            if p.name.lower() != "container.xml":
                return p.read_text(encoding="utf-8", errors="replace")
    raise RuntimeError("Audiveris finished without exporting a MusicXML/.mxl file.")


@app.get("/health")
def health():
    binary = shutil.which("Audiveris")
    return {
        "engine": "audiveris",
        "version": os.environ.get("AUDIVERIS_VERSION", "5.11.0"),
        "license": "AGPL-3.0",
        "available": binary is not None,
        "binary": binary,
    }


@app.post("/run")
def run_job(req: JobRequest):
    src = Path(req.input_path).resolve()
    if not src.exists() or src.suffix.lower() not in ALLOWED_EXT:
        raise HTTPException(status_code=400, detail="Unsupported or missing input file.")
    t0 = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="audiveris_") as tmp:
        out_dir = Path(tmp) / "out"
        out_dir.mkdir()
        try:
            proc = subprocess.run(
                [
                    "Audiveris",
                    "-batch",
                    "-export",
                    "-output",
                    str(out_dir),
                    "--",
                    str(src),
                ],
                capture_output=True,
                text=True,
                timeout=int(os.environ.get("ENGINE_TIMEOUT_SEC", "360")),
            )
            if proc.returncode != 0:
                raise RuntimeError(proc.stderr.strip()[-500:] or f"Audiveris exit {proc.returncode}")
            xml_text = _extract_musicxml(out_dir)
            return {
                "engine": "audiveris",
                "status": "ok",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "musicxml": xml_text,
            }
        except Exception as exc:
            return {
                "engine": "audiveris",
                "status": "error",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "error": str(exc),
            }
