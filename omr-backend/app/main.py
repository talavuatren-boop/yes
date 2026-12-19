"""FastAPI multi-engine OMR orchestrator for Piano Studio.

Primary engine: Audiveris 5.11.0 (AGPL-3.0, isolated HTTP container).
Optional engines (explicit env/compose profiles):
  - homr (AGPL-3.0 + separation notice, CC-BY-SA-4.0 weights) — photo second opinion
  - score_reader / oemer (MIT) — legacy optional neural worker
  - clarity_omr — experimental, disabled by default (terms unverified)

Supports both asynchronous submit-and-poll (`POST /api/v1/jobs`, `GET /api/v1/jobs/{id}`)
and synchronous transcription (`POST /api/v1/transcribe`).
"""
from __future__ import annotations

import asyncio
import base64
import os
import shutil
import time
import uuid
from pathlib import Path
from typing import Dict, List, Optional

import httpx
from fastapi import FastAPI, File, HTTPException, Query, UploadFile
from fastapi.responses import JSONResponse

from app.consensus import compare_engine_outputs

app = FastAPI(title="Piano Studio Multi-Engine OMR Orchestrator", version="2.0.0")

SHARED_DIR = Path(os.environ.get("SHARED_DIR", "/shared"))
MAX_UPLOAD_BYTES = int(os.environ.get("MAX_UPLOAD_MB", "40")) * 1024 * 1024
ENGINE_TIMEOUT = float(os.environ.get("ENGINE_TIMEOUT_SEC", "360"))
MAX_CONCURRENT = int(os.environ.get("MAX_CONCURRENT_ENGINES", "2"))
JOB_TTL_SEC = int(os.environ.get("JOB_TTL_SEC", "1800"))
AGPL_SOURCE_URL = os.environ.get("AGPL_SOURCE_URL", "https://github.com/Audiveris/audiveris/tree/5.11.0")
BACKEND_SOURCE_URL = os.environ.get("BACKEND_SOURCE_URL", "")

ENABLE_HOMR = os.environ.get("ENABLE_HOMR", "0") == "1"
ENABLE_OEMER = os.environ.get("ENABLE_OEMER", "0") == "1"
ENABLE_CLARITY = os.environ.get("ENABLE_CLARITY_OMR", "0") == "1"

ENGINES: Dict[str, dict] = {
    "audiveris": {
        "url": os.environ.get("AUDIVERIS_URL", "http://audiveris:8002"),
        "role": "Primary Recognition (Printed PDFs & Scans)",
        "license": "AGPL-3.0 (Audiveris 5.11.0)",
        "version": "5.11.0",
        "enabled": True,
        "source_url": AGPL_SOURCE_URL,
    },
}
if ENABLE_HOMR or os.environ.get("HOMR_URL"):
    ENGINES["homr"] = {
        "url": os.environ.get("HOMR_URL", "http://homr:8004"),
        "role": "Optional Second Opinion (Camera Photos)",
        "license": "AGPL-3.0 (separation notice) / CC-BY-SA-4.0 weights",
        "version": os.environ.get("HOMR_VERSION", "pinned"),
        "enabled": ENABLE_HOMR,
        "source_url": "https://github.com/liebharc/homr",
    }
if ENABLE_OEMER or os.environ.get("SCORE_READER_URL"):
    ENGINES["score_reader"] = {
        "url": os.environ.get("SCORE_READER_URL", "http://score-reader:8001"),
        "role": "Optional Neural Worker (oemer)",
        "license": "MIT (BreezeWhite/oemer)",
        "version": os.environ.get("OEMER_VERSION", "pinned"),
        "enabled": ENABLE_OEMER,
        "source_url": "https://github.com/BreezeWhite/oemer",
    }
if ENABLE_CLARITY:
    ENGINES["clarity_omr"] = {
        "url": os.environ.get("CLARITY_OMR_URL", "http://clarity-omr:8003"),
        "role": "Experimental Cross-Check (Off Default Path)",
        "license": "Unverified — verify upstream license before deployment",
        "version": "experimental",
        "enabled": True,
        "source_url": "",
    }

ALLOWED_EXT = {".pdf", ".png", ".jpg", ".jpeg"}

# Minimal 1x1 white PNG bytes for deep smoke test of /run endpoint connectivity
_TINY_PNG = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
)

# In-memory job registry (bounded TTL cleanup on every submit/poll)
JOBS: Dict[str, dict] = {}
JOB_TASKS: Dict[str, asyncio.Task] = {}


def _has_valid_magic(header: bytes, ext: str) -> bool:
    if ext == ".pdf":
        return b"%PDF-" in header[:1024]
    if ext == ".png":
        return header.startswith(b"\x89PNG\r\n\x1a\n")
    if ext in {".jpg", ".jpeg"}:
        return header.startswith(b"\xff\xd8\xff")
    return False


def _cleanup_expired_jobs() -> None:
    now = time.time()
    expired = [jid for jid, job in JOBS.items() if now - job.get("updated_at", now) > JOB_TTL_SEC]
    for jid in expired:
        JOBS.pop(jid, None)
        JOB_TASKS.pop(jid, None)


def _active_engines() -> Dict[str, dict]:
    return {eid: meta for eid, meta in ENGINES.items() if meta.get("enabled", False)}


@app.get("/health")
def health():
    active = list(_active_engines().keys())
    return {
        "status": "ok",
        "version": app.version,
        "primary_engine": "audiveris",
        "active_engines": active,
        "agpl_source_url": AGPL_SOURCE_URL,
        "backend_source_url": BACKEND_SOURCE_URL or None,
        "endpoints": {
            "submit_job": "POST /api/v1/jobs",
            "poll_job": "GET /api/v1/jobs/{job_id}",
            "sync_transcribe": "POST /api/v1/transcribe",
            "engines": "GET /api/v1/engines",
            "deep_health": "GET /api/v1/health/deep",
            "licenses": "GET /api/v1/licenses",
        },
    }


@app.get("/api/v1/licenses")
def licenses():
    return {
        "agpl_notice": (
            "Audiveris (AGPL-3.0) runs unmodified in an isolated container exchanging files and MusicXML over HTTP. "
            "If exposing this service over a network, publish corresponding source code under AGPL-3.0."
        ),
        "agpl_source_url": AGPL_SOURCE_URL,
        "backend_source_url": BACKEND_SOURCE_URL or None,
        "engines": [
            {
                "id": eid,
                "role": meta["role"],
                "license": meta["license"],
                "version": meta["version"],
                "enabled": meta["enabled"],
                "source_url": meta["source_url"],
            }
            for eid, meta in ENGINES.items()
        ],
    }


@app.get("/api/v1/engines")
async def list_engines(probe_transcribe: bool = Query(default=False)):
    statuses = []
    async with httpx.AsyncClient(timeout=8.0) as client:
        for eng_id, meta in ENGINES.items():
            if not meta.get("enabled", False):
                statuses.append({
                    "id": eng_id,
                    "role": meta["role"],
                    "license": meta["license"],
                    "version": meta["version"],
                    "available": False,
                    "enabled": False,
                    "detail": "Disabled in server configuration",
                })
                continue

            available = False
            detail = "unreachable"
            worker_version = meta["version"]
            try:
                r = await client.get(f"{meta['url']}/health")
                if r.status_code == 200:
                    data = r.json()
                    available = bool(data.get("available", False))
                    worker_version = str(data.get("version", worker_version))
                    if not available:
                        detail = data.get("detail") or "binary/weights missing"
                    elif probe_transcribe:
                        # Exercise the real /run endpoint path (never declare ready if /run fails 404/500)
                        probe_dir = SHARED_DIR / f"probe_{uuid.uuid4().hex[:8]}"
                        probe_dir.mkdir(parents=True, exist_ok=True)
                        probe_png = probe_dir / "probe.png"
                        try:
                            probe_png.write_bytes(_TINY_PNG)
                            pr = await client.post(
                                f"{meta['url']}/run",
                                json={"input_path": str(probe_png)},
                                timeout=30.0,
                            )
                            if pr.status_code == 200:
                                detail = f"ready (v{worker_version}, /run verified)"
                            else:
                                available = False
                                detail = f"/run returned HTTP {pr.status_code}: {pr.text[:140]}"
                        finally:
                            shutil.rmtree(probe_dir, ignore_errors=True)
                    else:
                        detail = f"ready (v{worker_version})"
                else:
                    detail = f"/health HTTP {r.status_code}"
            except Exception as exc:
                detail = str(exc) or "unreachable"

            statuses.append({
                "id": eng_id,
                "role": meta["role"],
                "license": meta["license"],
                "version": worker_version,
                "available": available,
                "enabled": True,
                "detail": detail,
            })
    any_ready = any(s["available"] for s in statuses)
    return {
        "status": "ready" if any_ready else "unavailable",
        "primary_engine": "audiveris",
        "agpl_source_url": AGPL_SOURCE_URL,
        "engines": statuses,
    }


@app.get("/api/v1/health/deep")
async def deep_health():
    res = await list_engines(probe_transcribe=True)
    code = 200 if res["status"] == "ready" else 503
    return JSONResponse(status_code=code, content=res)


async def _invoke_worker(sem: asyncio.Semaphore, eng_id: str, url: str, input_path: Path) -> dict:
    async with sem:
        try:
            async with httpx.AsyncClient(timeout=ENGINE_TIMEOUT) as client:
                resp = await client.post(f"{url}/run", json={"input_path": str(input_path)})
                resp.raise_for_status()
                payload = resp.json()
                # Normalize engine id & status
                payload["engine"] = payload.get("engine") or eng_id
                payload["status"] = str(payload.get("status", "error")).lower()
                return payload
        except httpx.TimeoutException:
            return {
                "engine": eng_id,
                "status": "error",
                "error": f"Worker timed out after {int(ENGINE_TIMEOUT)}s",
                "elapsed_ms": int(ENGINE_TIMEOUT * 1000),
            }
        except Exception as exc:
            return {
                "engine": eng_id,
                "status": "unavailable",
                "error": str(exc) or "Worker request failed",
                "elapsed_ms": 0,
            }


def _build_transcribe_response(name: str, results: List[dict]) -> dict:
    xml_map = {
        r["engine"]: r["musicxml"]
        for r in results
        if r.get("status") == "ok" and r.get("musicxml")
    }
    consensus = compare_engine_outputs(xml_map)
    return {
        "filename": name,
        "primary_engine": "audiveris",
        "agpl_source_url": AGPL_SOURCE_URL,
        "consensus": consensus,
        "engines": [
            {
                "id": r.get("engine"),
                "status": r.get("status", "unavailable"),
                "elapsed_ms": int(r.get("elapsed_ms", 0) or 0),
                "error": r.get("error"),
                "musicxml": r.get("musicxml"),
            }
            for r in results
        ],
    }


async def _validate_and_save_upload(file: UploadFile) -> tuple[str, Path, Path]:
    name = (file.filename or "upload").strip()
    ext = Path(name).suffix.lower()
    if ext not in ALLOWED_EXT:
        raise HTTPException(status_code=400, detail=f"Unsupported file type '{ext}'. Allowed: PDF, PNG, JPG.")
    SHARED_DIR.mkdir(parents=True, exist_ok=True)
    job_dir = SHARED_DIR / f"job_{uuid.uuid4().hex[:12]}"
    job_dir.mkdir(parents=True, exist_ok=True)
    input_path = job_dir / f"source{ext}"
    data = await file.read(MAX_UPLOAD_BYTES + 1)
    if not data:
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(status_code=400, detail="Uploaded file is empty.")
    if len(data) > MAX_UPLOAD_BYTES:
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(status_code=413, detail="Uploaded file exceeds max upload limit.")
    if not _has_valid_magic(data[:1024], ext):
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(status_code=400, detail=f"Invalid {ext.upper()} file signature.")
    input_path.write_bytes(data)
    return name, job_dir, input_path


async def _run_async_job(job_id: str, name: str, job_dir: Path, input_path: Path) -> None:
    job = JOBS[job_id]
    try:
        active = _active_engines()
        if not active:
            job.update({
                "status": "failed",
                "progress": 100,
                "stage": "No OMR engines enabled on server",
                "error": "No OMR engines are enabled on this backend.",
                "updated_at": time.time(),
            })
            return

        job.update({
            "status": "running",
            "progress": 15,
            "stage": f"Running {', '.join(active.keys())}...",
            "updated_at": time.time(),
        })
        sem = asyncio.Semaphore(max(1, MAX_CONCURRENT))
        tasks = [
            _invoke_worker(sem, eng_id, meta["url"], input_path)
            for eng_id, meta in active.items()
        ]
        results = await asyncio.gather(*tasks)
        payload = _build_transcribe_response(name, results)
        any_ok = any(e.get("status") == "ok" and e.get("musicxml") for e in payload["engines"])
        err_summary = "; ".join(
            f"{e['id']}: {e.get('error') or e['status']}"
            for e in payload["engines"]
            if e.get("status") != "ok"
        )
        job.update({
            "status": "done" if any_ok else "failed",
            "progress": 100,
            "stage": "Completed" if any_ok else "All enabled engines failed",
            "error": None if any_ok else (err_summary or "No engine returned valid MusicXML."),
            "result": payload,
            "engines": payload["engines"],
            "consensus": payload["consensus"],
            "updated_at": time.time(),
        })
    except asyncio.CancelledError:
        job.update({
            "status": "cancelled",
            "progress": 100,
            "stage": "Cancelled by client",
            "error": "Job cancelled",
            "updated_at": time.time(),
        })
        raise
    except Exception as exc:
        job.update({
            "status": "failed",
            "progress": 100,
            "stage": "Orchestrator error",
            "error": str(exc),
            "updated_at": time.time(),
        })
    finally:
        shutil.rmtree(job_dir, ignore_errors=True)
        JOB_TASKS.pop(job_id, None)


@app.post("/api/v1/jobs", status_code=202)
async def submit_job(file: UploadFile = File(...)):
    _cleanup_expired_jobs()
    name, job_dir, input_path = await _validate_and_save_upload(file)
    job_id = uuid.uuid4().hex
    now = time.time()
    JOBS[job_id] = {
        "job_id": job_id,
        "filename": name,
        "status": "queued",
        "progress": 5,
        "stage": "Queued for OMR recognition",
        "created_at": now,
        "updated_at": now,
        "engines": [],
        "consensus": None,
        "error": None,
    }
    task = asyncio.create_task(_run_async_job(job_id, name, job_dir, input_path))
    JOB_TASKS[job_id] = task
    return {
        "job_id": job_id,
        "filename": name,
        "status": "queued",
        "progress": 5,
        "poll_url": f"/api/v1/jobs/{job_id}",
    }


@app.get("/api/v1/jobs/{job_id}")
def poll_job(job_id: str):
    _cleanup_expired_jobs()
    job = JOBS.get(job_id)
    if job is None:
        raise HTTPException(status_code=404, detail="Job not found or expired.")
    return job


@app.delete("/api/v1/jobs/{job_id}")
def cancel_job(job_id: str):
    task = JOB_TASKS.get(job_id)
    if task and not task.done():
        task.cancel()
        return {"job_id": job_id, "status": "cancelling"}
    job = JOBS.pop(job_id, None)
    if job is None:
        raise HTTPException(status_code=404, detail="Job not found.")
    return {"job_id": job_id, "status": "deleted"}


@app.post("/api/v1/transcribe")
async def transcribe(file: UploadFile = File(...)):
    """Synchronous endpoint retained for CLI benchmarks and backward compatibility."""
    name, job_dir, input_path = await _validate_and_save_upload(file)
    try:
        active = _active_engines()
        if not active:
            raise HTTPException(status_code=503, detail="No OMR engines are enabled on this backend.")
        sem = asyncio.Semaphore(max(1, MAX_CONCURRENT))
        tasks = [
            _invoke_worker(sem, eng_id, meta["url"], input_path)
            for eng_id, meta in active.items()
        ]
        results = await asyncio.gather(*tasks)
        return _build_transcribe_response(name, results)
    finally:
        shutil.rmtree(job_dir, ignore_errors=True)
