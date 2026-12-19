# Third-Party OMR Engines — License, Dependency & Compatibility Audit

Piano Studio integrates three open-source Optical Music Recognition (OMR) engines via strict process and HTTP isolation. **No paid APIs, cloud credits, or proprietary SDKs are used.**

| Engine | Role | Upstream Repository | Code License | Weights / Runtime License | Runtime Stack | Android On-Device? |
|---|---|---|---|---|---|---|
| **Score Reader** (on-device + `oemer` backend) | Primary recognition engine | On-device: built-in `OnDeviceSheetOmrEngine.kt` / Backend: `BreezeWhite/oemer` | MIT (`oemer`) | MIT / ONNX checkpoints (downloaded on first run) | Backend: Python 3.11, `onnxruntime`/`onnxruntime-gpu`, OpenCV, scipy, scikit-learn | On-device engine: **Yes** (bundled Kotlin). `oemer`: **No** (ONNX/Python backend). |
| **Audiveris** | Secondary recognition & validation engine | `Audiveris/audiveris` | **AGPL-3.0** | Tesseract `.traineddata` (Apache-2.0) | Java 25, Gradle, FreeType (PDF vectors), Tesseract OCR, 2–4 GB RAM | **No** (requires JVM 25 + native Tesseract/FreeType). |
| **Clarity-OMR** | Third recognition & experimental cross-check | `clquwu/Clarity-OMR` | **GPL-3.0** | **CC-BY-SA-4.0** (`huggingface.co/clquwu/Clarity-OMR`: `yolo.pt`, `info/model.safetensors`, ~200M params F32) | Python, PyTorch, `ultralytics` YOLOv8, `timm` DaViT-Base, `music21` | **No** (requires PyTorch + ~800 MB+ weights + RAM/GPU). |

## License Compliance Notes

### 1. Audiveris (AGPL-3.0)
- **AGPL-3.0** is a strong network copyleft license.
- **Architectural Isolation**: Audiveris runs strictly as an isolated Docker worker container (`omr-backend/Dockerfile.audiveris`) invoked via its official headless CLI (`Audiveris -batch -export -output ...`), communicating only via temporary files and HTTP JSON/MusicXML envelopes.
- **Network Source Disclosure Obligation**: If you deploy and expose the `audiveris` worker or this multi-engine backend as a public network service, you **must** make the complete corresponding source code of the modified Audiveris service/backend available to users under AGPL-3.0 and retain Audiveris copyright notices.
- **Official Source Warning**: Only build/download Audiveris from `https://github.com/Audiveris/audiveris` (avoid lookalike `.com`/`.net` domains).

### 2. Clarity-OMR (GPL-3.0 + CC-BY-SA-4.0 Weights)
- Inference code is **GPL-3.0** (`https://github.com/clquwu/Clarity-OMR`).
- Model weights hosted on Hugging Face (`https://huggingface.co/clquwu/Clarity-OMR`) are **CC-BY-SA-4.0** (attribution + ShareAlike required for derivative weights).
- Runs isolated in `omr-backend/Dockerfile.clarity` via `python omr.py <input> -o <output.musicxml> --device cpu --fast` (or GPU if configured).

### 3. Score Reader (`oemer`, MIT)
- Permissive **MIT** license (`https://github.com/BreezeWhite/oemer`).
- Note: `oemer` weights (`1st_*` UNet and `2nd_*` SegNet checkpoints) are fetched automatically on first container startup unless cached in a mounted Docker volume.
- On Android devices without a configured self-hosted backend, Piano Studio runs its built-in on-device **Score Reader** (`OnDeviceSheetOmrEngine.kt`) directly offline and honestly reports `Audiveris` and `Clarity-OMR` as `UNAVAILABLE` (never generating fake outputs).

## Single Source of Truth
All engines normalize to standard **MusicXML 3.1/4.0**. Piano Studio verifies MusicXML round-trip integrity and drives Score Studio, Piano Player, Waterfall, Virtual Hands, and Audio/MIDI export from that single verified MusicXML document.
