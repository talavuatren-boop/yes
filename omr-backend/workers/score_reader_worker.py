"""Score Reader worker wrapping BreezeWhite/oemer (MIT License)."""
import os
import shutil
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

app = FastAPI(title="Score Reader Worker (oemer · MIT)")
ALLOWED_EXT = {".pdf", ".png", ".jpg", ".jpeg"}


class JobRequest(BaseModel):
    input_path: str


def _extract_musicxml(out_dir: Path) -> str:
    for ext in ("*.musicxml", "*.xml"):
        hits = sorted(out_dir.rglob(ext))
        for p in hits:
            if p.name.lower() != "container.xml":
                return p.read_text(encoding="utf-8", errors="replace")
    for mxl in sorted(out_dir.rglob("*.mxl")):
        with zipfile.ZipFile(mxl, "r") as zf:
            for name in zf.namelist():
                if name.endswith((".musicxml", ".xml")) and "META-INF" not in name:
                    return zf.read(name).decode("utf-8", errors="replace")
    raise RuntimeError("oemer completed without emitting a MusicXML file.")


def _pdf_to_images(pdf_path: Path, work_dir: Path) -> list[Path]:
    from pdf2image import convert_from_path
    max_pages = int(os.environ.get("MAX_PAGES", "12"))
    pages = convert_from_path(str(pdf_path), dpi=220, last_page=max_pages)
    paths: list[Path] = []
    for i, img in enumerate(pages):
        p = work_dir / f"page_{i + 1:03d}.png"
        img.save(p, "PNG")
        paths.append(p)
    return paths


@app.get("/health")
def health():
    has_oemer = shutil.which("oemer") is not None
    return {
        "engine": "score_reader",
        "backend": "oemer",
        "license": "MIT",
        "available": has_oemer,
    }


@app.post("/run")
def run_job(req: JobRequest):
    src = Path(req.input_path).resolve()
    if not src.exists() or src.suffix.lower() not in ALLOWED_EXT:
        raise HTTPException(status_code=400, detail="Unsupported or missing input file.")
    t0 = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="oemer_") as tmp:
        work = Path(tmp)
        out_dir = work / "out"
        out_dir.mkdir()
        try:
            targets = _pdf_to_images(src, work) if src.suffix.lower() == ".pdf" else [src]
            # Process first page cleanly or merge single-page MusicXML parts in order
            xml_outputs: list[str] = []
            for target in targets:
                page_out = out_dir / target.stem
                page_out.mkdir(exist_ok=True)
                proc = subprocess.run(
                    ["oemer", "-o", str(page_out), str(target)],
                    capture_output=True,
                    text=True,
                    timeout=int(os.environ.get("ENGINE_TIMEOUT_SEC", "180")),
                )
                if proc.returncode != 0:
                    raise RuntimeError(proc.stderr.strip()[-500:] or f"oemer exit {proc.returncode}")
                xml_outputs.append(_extract_musicxml(page_out))
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            return {
                "engine": "score_reader",
                "status": "ok",
                "elapsed_ms": elapsed_ms,
                "musicxml": xml_outputs[0],
                "page_count": len(xml_outputs),
                "notes": "Single-page primary XML returned." if len(xml_outputs) == 1 else f"Processed {len(xml_outputs)} PDF pages (page 1 canonical XML).",
            }
        except Exception as exc:
            return {
                "engine": "score_reader",
                "status": "error",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "error": str(exc),
            }
