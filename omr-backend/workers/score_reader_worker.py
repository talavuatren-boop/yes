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


def _merge_musicxml_pages(xml_pages: list[str]) -> str:
    """Sequentially merges single-page MusicXML documents without discarding pages 2..N."""
    if not xml_pages:
        return ""
    if len(xml_pages) == 1:
        return xml_pages[0]

    import copy
    import xml.etree.ElementTree as ET

    base_root = ET.fromstring(xml_pages[0])
    base_parts = [el for el in list(base_root) if el.tag.split("}", 1)[-1] == "part"]
    if not base_parts:
        return xml_pages[0]

    last_measure_num = 0
    for m in list(base_parts[0]):
        if m.tag.split("}", 1)[-1] == "measure":
            raw = m.attrib.get("number", "")
            digits = "".join(ch for ch in raw if ch.isdigit())
            if digits:
                last_measure_num = max(last_measure_num, int(digits))

    for page_xml in xml_pages[1:]:
        p_root = ET.fromstring(page_xml)
        p_parts = [el for el in list(p_root) if el.tag.split("}", 1)[-1] == "part"]
        if not p_parts:
            continue
        for idx, base_part in enumerate(base_parts):
            src_part = p_parts[idx] if idx < len(p_parts) else None
            if src_part is None:
                continue
            page_m_offset = last_measure_num
            max_seen = last_measure_num
            for m_el in list(src_part):
                if m_el.tag.split("}", 1)[-1] != "measure":
                    continue
                cloned = copy.deepcopy(m_el)
                raw = cloned.attrib.get("number", "")
                digits = "".join(ch for ch in raw if ch.isdigit())
                m_num = page_m_offset + (int(digits) if digits else 1)
                cloned.set("number", str(m_num))
                max_seen = max(max_seen, m_num)
                base_part.append(cloned)
            if idx == 0:
                last_measure_num = max_seen

    return ET.tostring(base_root, encoding="unicode", xml_declaration=True)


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
            merged_xml = _merge_musicxml_pages(xml_outputs)
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            return {
                "engine": "score_reader",
                "status": "ok",
                "elapsed_ms": elapsed_ms,
                "musicxml": merged_xml,
                "page_count": len(xml_outputs),
                "notes": (
                    "Single-page MusicXML returned."
                    if len(xml_outputs) == 1
                    else f"Merged {len(xml_outputs)} PDF pages sequentially into a single MusicXML document."
                ),
            }
        except Exception as exc:
            return {
                "engine": "score_reader",
                "status": "error",
                "elapsed_ms": int((time.monotonic() - t0) * 1000),
                "error": str(exc),
            }
