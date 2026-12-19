"""FastAPI multi-engine OMR orchestrator for Piano Studio.

Supports PDF, PNG, and JPG uploads with strict size checks, bounded concurrency,
parallel execution of Score Reader (oemer, MIT), Audiveris (AGPL-3.0), and
Clarity-OMR (GPL-3.0 / CC-BY-SA-4.0), and real MusicXML consensus reporting.
"""
import asyncio
import os
import shutil
import tempfile
import uuid
from pathlib import Path

import httpx
from fastapi import FastAPI, File, HTTPException, UploadFile

from app.consensus import compare_engine_outputs

app = FastAPI(title="Piano Studio Multi-Engine OMR Orchestrator")

SHARED_DIR = Path(os.environ.get("SHARED_DIR", "/shared"))
MAX_UPLOAD_BYTES = int(os.environ.get("MAX_UPLOAD_MB", "40")) * 1024 * 1024
ENGINE_TIMEOUT = float(os.environ.get("ENGINE_TIMEOUT_SEC", "180"))
MAX_CONCURRENT = int(os.environ.get("MAX_CONCURRENT_ENGINES", "2"))

ENGINES = {
    "score_reader": {
        "url": os.environ.get("SCORE_READER_URL", "http://score-reader:8001"),
        "role": "Primary Recognition Engine",
        "license": "MIT (BreezeWhite/oemer)",
    },
    "audiveris": {
        "url": os.environ.get("AUDIVERIS_URL", "http://audiveris:8002"),
        "role": "Secondary Recognition & Validation",
        "license": "AGPL-3.0 (Audiveris/audiveris)",
    },
    "clarity_omr": {
        "url": os.environ.get("CLARITY_OMR_URL", "http://clarity-omr:8003"),
        "role": "Experimental Cross-Check",
        "license": "GPL-3.0 code / CC-BY-SA-4.0 weights (clquwu/Clarity-OMR)",
    },
}

ALLOWED_EXT = {".pdf", ".png", ".jpg", ".jpeg"}


def _has_valid_magic(header: bytes, ext: str) -> bool:
    if ext == ".pdf":
        return b"%PDF-" in header[:1024]
    if ext == ".png":
        return header.startswith(b"\x89PNG\r\n\x1a\n")
    if ext in {".jpg", ".jpeg"}:
        return header.startswith(b"\xff\xd8\xff")
    return False


@app.get("/health")
def health():
    return {"status": "ok", "engines": list(ENGINES.keys())}


@app.get("/api/v1/engines")
async def list_engines():
    statuses = []
    async with httpx.AsyncClient(timeout=4.0) as client:
        for eng_id, meta in ENGINES.items():
            available = False
            detail = "unreachable"
            try:
                r = await client.get(f"{meta['url']}/health")
                if r.status_code == 200:
                    data = r.json()
                    available = bool(data.get("available", False))
                    detail = "ready" if available else "binary/weights missing"
            except Exception as exc:
                detail = str(exc)
            statuses.append({
                "id": eng_id,
                "role": meta["role"],
                "license": meta["license"],
                "available": available,
                "detail": detail,
            })
    return {"engines": statuses}


async def _invoke_worker(sem: asyncio.Semaphore, eng_id: str, url: str, input_path: Path) -> dict:
    async with sem:
        try:
            async with httpx.AsyncClient(timeout=ENGINE_TIMEOUT) as client:
                resp = await client.post(f"{url}/run", json={"input_path": str(input_path)})
                resp.raise_for_status()
                return resp.json()
        except Exception as exc:
            return {"engine": eng_id, "status": "unavailable", "error": str(exc), "elapsed_ms": 0}


@app.post("/api/v1/transcribe")
async def transcribe(file: UploadFile = File(...)):
    name = (file.filename or "upload").strip()
    ext = Path(name).suffix.lower()
    if ext not in ALLOWED_EXT:
        raise HTTPException(status_code=400, detail=f"Unsupported file type '{ext}'. Allowed: PDF, PNG, JPG.")

    SHARED_DIR.mkdir(parents=True, exist_ok=True)
    job_dir = SHARED_DIR / f"job_{uuid.uuid4().hex[:12]}"
    job_dir.mkdir(parents=True, exist_ok=True)
    input_path = job_dir / f"source{ext}"

    try:
        data = await file.read(MAX_UPLOAD_BYTES + 1)
        if not data:
            raise HTTPException(status_code=400, detail="Uploaded file is empty.")
        if len(data) > MAX_UPLOAD_BYTES:
            raise HTTPException(status_code=413, detail="Uploaded file exceeds max upload limit.")
        if not _has_valid_magic(data[:1024], ext):
            raise HTTPException(status_code=400, detail=f"Invalid {ext.upper()} file signature.")
        input_path.write_bytes(data)

        sem = asyncio.Semaphore(max(1, MAX_CONCURRENT))
        tasks = [
            _invoke_worker(sem, eng_id, meta["url"], input_path)
            for eng_id, meta in ENGINES.items()
        ]
        results = await asyncio.gather(*tasks)

        xml_map = {
            r["engine"]: r["musicxml"]
            for r in results
            if r.get("status") == "ok" and r.get("musicxml")
        }
        consensus = compare_engine_outputs(xml_map)
        return {
            "filename": name,
            "consensus": consensus,
            "engines": [
                {
                    "id": r.get("engine"),
                    "status": r.get("status"),
                    "elapsed_ms": r.get("elapsed_ms", 0),
                    "error": r.get("error"),
                    "musicxml": r.get("musicxml"),
                }
                for r in results
            ],
        }
    finally:
        shutil.rmtree(job_dir, ignore_errors=True)
