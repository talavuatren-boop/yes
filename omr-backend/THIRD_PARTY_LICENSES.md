# Third-Party OMR Engines — License, Version & Compliance Audit

Piano Studio integrates open-source Optical Music Recognition (OMR) engines via strict process and HTTP isolation. **No paid APIs, cloud credits, or proprietary SDKs are used.**

| Engine | ID | Role | Upstream Repository | Code License | Weights / Runtime | Default Enabled? |
|---|---|---|---|---|---|---|
| **Audiveris 5.11.0** | `audiveris` | **Primary** printed PDFs & scans | `https://github.com/Audiveris/audiveris` (tag `5.11.0`) | **AGPL-3.0** | Tesseract `.traineddata` (Apache-2.0), JDK 25 | **Yes** (`docker compose up`) |
| **homr** | `homr` | Optional second opinion (camera photos) | `https://github.com/liebharc/homr` | **AGPL-3.0** (with special separation notice for `homr/`) | **CC-BY-SA-4.0** pretrained weights; Python 3.11 | No (`--profile photos`) |
| **oemer** | `score_reader` | Optional neural worker | `https://github.com/BreezeWhite/oemer` | **MIT** | ONNX checkpoints (`1st_*` / `2nd_*`) | No (`--profile oemer`) |
| **Clarity-OMR** | `clarity_omr` | Experimental only (**unverified**) | Claimed `clquwu/Clarity-OMR` | **Unverified** — confirm upstream license before deployment | Unverified | **No** (`--profile experimental`) |
| **AI/ Offline Draft** | `ai_core_omr` | **Offline Draft Fallback ONLY** (not a trained model) | First-party (`AI/engines/omr/TwoPassOmrPipeline.kt`) | First-party | Pure JVM / Android (no weights) | Fallback when server offline |

## AGPL-3.0 Compliance Notes
- **Audiveris 5.11.0** runs **unmodified** in an isolated container (`Dockerfile.audiveris`) invoked via its official headless CLI (`Audiveris -batch -export -output ...`), exchanging only temporary files and MusicXML over HTTP.
- Exposing Audiveris over a network triggers AGPL-3.0 source-offer obligations: publish a link to the corresponding source code (`AGPL_SOURCE_URL` / `BACKEND_SOURCE_URL`, exposed at `GET /api/v1/licenses`).
- **homr** carries AGPL-3.0 with a special separation notice in `homr/` plus CC-BY-SA-4.0 weights. Confirm all terms before commercial redistribution.
- **Clarity-OMR** license/repository claims could not be independently verified during the technical diagnosis and it is therefore **excluded from the default path**.
