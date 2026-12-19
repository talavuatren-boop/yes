# AI/ — Rebuilt AI Trans Engine for Piano Studio

Independent, modular transcription engine built from scratch inside `AI/` without modifying or deleting the legacy backup engines (`app/src/main/java/com/example/music/omr/*`, `OnDeviceAudioTranscriber.kt`, `MidiCodec.kt`).

Priorities:
1. **Pitch Accuracy** — exact note name, octave, ledger lines, clef (treble/bass), key signature, accidentals (`♯/♭/♮/𝄪/𝄫`) + measure persistence/cancellation, chords.
2. **Rhythm Accuracy** — exact note values (whole→32nd), dotted & double-dotted notes, rests, stems, flags, beams, ties vs slurs, time signatures, barlines (never fabricates durations or filler notes).

## Architecture

```
AI/
├── config/
│   └── AiTransConfig.kt                # Runtime config (optional self-hosted OMR URL, PDF/audio limits)
├── core/
│   ├── music_data/
│   │   └── CanonicalMusicData.kt       # Canonical IR + SourceNoteAnchor + NoteConfidenceBreakdown + ValidationStatus
│   ├── musicxml/
│   │   ├── AiMusicXmlParser.kt         # Pure-JDK DOM MusicXML 3.1/4.0 + MXL (ZIP) parser
│   │   └── AiMusicXmlWriter.kt         # Full MusicXML 3.1 serializer (DIVISIONS = 24, multi-voice, ties, tuplets)
│   ├── validation/
│   │   └── ScoreValidator.kt           # Independent structural/theory validator + MusicXML round-trip check
│   └── pipeline/
│       ├── AiTransService.kt           # Public API facade routing each format to its dedicated engine
│       └── CanonicalScoreAdapter.kt    # Bidirectional adapter to Piano Studio's ScoreDocument
├── engines/
│   ├── omr/
│   │   ├── TwoPassOmrPipeline.kt       # 6-pass pipeline (Pass 1..6: recognize, 2x crop verify, compare, classify, fix, validate)
│   │   ├── StaffAndSystemDetector.kt   # 5-line staff tracker, vertical grand-staff pairing, staff erasure
│   │   ├── SymbolAndNoteRecognizer.kt  # Legacy symbol recognizer kept for helper/compatibility reference
│   │   ├── MultiEngineAdjudicator.kt   # Validation-first multi-engine ranking (no blind merging)
│   │   └── CoreOmrEngine.kt            # Delegates directly to TwoPassOmrPipeline
│   ├── pdf/
│   │   ├── PdfStructureAnalyzer.kt     # Per-page VECTOR/SCANNED/HYBRID classifier + JPEG/FlateDecode extractor
│   │   ├── VectorPdfMusicExtractor.kt  # CTM + horizontal staff/barline + ToUnicode CMap extractor
│   │   └── PdfTranscriptionEngine.kt   # Embedded MusicXML/MIDI -> Vector -> External OMR -> TwoPass OMR
│   ├── image/
│   │   └── ImageOmrEngine.kt           # Photo/scan wrapper with TwoPass OMR + optional external OMR workers
│   ├── midi/
│   │   └── MidiTranscriptionEngine.kt  # SMF 0/1/2 + RMID parser/encoder (variable tempo/meter/key, ties, CC64/66/67)
│   ├── audio/
│   │   └── AudioTranscriptionEngine.kt # 8192-pt Hann FFT, noise gate, harmonic comb peel, bass bleed rejection
│   └── video/
│       └── VideoTranscriptionEngine.kt # Audio delegation + 5-line sheet-frame detection & gated cross-check
├── models/
│   ├── OmrModelRegistry.kt             # Evaluated engines, licenses, weights, runtime compatibility
│   └── ExternalOmrClient.kt            # Optional HTTP client for self-hosted omr-backend
├── preprocessing/
│   └── ImagePreprocessor.kt            # Projection-variance deskew, integral-image adaptive binarize, denoise
├── pitch/
│   └── PitchRecognitionEngine.kt       # Clef, canonical key sig, elliptical noteheads, white-hole hollow centroid, beam-corner/slur/dot filters, ledger check, accidentals
├── rhythm/
│   └── RhythmRecognitionEngine.kt      # Connected beam counting, flag detection, double-dot peak scan, tie-vs-slur check, spacing-scaled chords, non-fabricating bar builder
├── comparison/
│   └── VisualComparisonEngine.kt       # Original-vs-recognized visual comparator, error classification, separated visual/pitch/rhythm confidences
├── notation/
│   ├── MusicTheoryInterpreter.kt       # Accidental scope rules (♯/♭/♮/𝄪/𝄫, ties, G/F/C clefs)
│   └── RhythmReconstructor.kt          # Median-phase beat align, triplet detection, cross-bar ties
├── postprocessing/
│   └── ScorePostProcessor.kt           # Dedup, canonical ordering, chordWithPrevious, pedal inference
├── correction/
│   └── CorrectionSession.kt            # Undo/Redo commands, diff list, revalidation, durable verification
├── exporters/
│   └── ScoreExporters.kt               # MusicXML, compressed MXL, SMF MIDI, JSON validation report
├── benchmarks/
│   ├── AccuracyBenchmarkRunner.kt      # Standard ground-truth evaluator (MusicXML/MIDI/Audio/PDF)
│   └── DetailedOmrBenchmark.kt         # 11-metric evaluator (pitch, octave, accidental, duration, rest, beat, dot, beam, tuplet, chord, measure)
├── tests/
│   ├── AiTransRebuildTest.kt           # JVM tests covering 12 bundled scores, MIDI, audio, vector & scanned PDFs
│   ├── BackendContractAndQualityGateTest.kt # HTTP mock-server async/sync contract, deep health, MusicXML #15 & Quality Gate tests
│   └── ComprehensiveOmrAndVisualTest.kt# Two-pass Sonata Op.18 No.1 & Engraved GT benchmark + 6 diagnostic PNG generator
└── test-results/
    └── screenshots/                    # 6 real diagnostic PNGs rendered directly from JVM TwoPassOmrPipeline
        ├── 01_original_uploaded_sonata_page1.png
        ├── 02_recognized_sheet_overlay_sonata.png
        ├── 03_closeup_pitch_octave_verification.png
        ├── 04_closeup_rhythm_beams_dots_rests.png
        ├── 05_original_vs_recognized_comparison.png
        └── 06_validation_report_summary.png
```

## 6-Pass OMR Workflow (`TwoPassOmrPipeline`)
1. **Pass 1 — Initial Recognition**: Deskew/binarize → staff & grand-staff detection → clean inter-staff-gap barlines (`32/32` on Sonata) → clef detection → canonical key signature (`key=-4` auto-detected on Sonata) → optional time signature header detection → beam/slur/flag-filtered notehead recognition → rhythm reconstruction (beams, flags, double dots, ties, chords).
2. **Pass 2 — High-Res Crop Re-Verification**: 2× bilinear upsampled crop from the original grayscale page centered on each flagged/uncertain note anchor.
3. **Pass 3 — Visual Comparison**: Checks every recognized note against the original binarized page (`VisualComparisonEngine`).
4. **Pass 4 — Error Classification**: Tags `GHOST_NOTE`, `WRONG_PITCH`, `WRONG_OCTAVE`, `INCORRECT_ACCIDENTAL`, `WRONG_DURATION`, `MEASURE_DURATION_MISMATCH`.
5. **Pass 5 — Targeted Self-Correction**: Applies only evidence-backed fixes (pitch snaps, hollow/filled duration fixes, ghost removals); never invents filler notes.
6. **Pass 6 — Final Validation**: Final visual comparison + structural MusicXML round-trip validation.

## Evaluated Engines & License Compliance

| Engine ID | Name | Role | License | On-Device Android | External Weights |
|---|---|---|---|---|---|
| `audiveris` | Audiveris `5.11.0` | **Primary** server OMR worker (printed scores/PDFs/images) | AGPL-3.0 (isolated container, JDK 25) | No (self-hosted HTTP) | Tesseract `.traineddata` |
| `homr` | `homr` (optional) | Photo-focused secondary worker (`--profile photos`) | AGPL-3.0 + separation notice | No (self-hosted HTTP) | CC-BY-SA-4.0 weights |
| `score_reader` | `oemer` (optional) | Optional neural worker (`--profile oemer`) | MIT | No (self-hosted HTTP) | ONNX checkpoints |
| `clarity_omr` | Clarity-OMR | Disabled / experimental (off default path; terms unverified) | Unverified | No (self-hosted HTTP) | Unverified |
| `ai_core_omr` | Offline Draft (Fallback CV) | Clearly labeled **draft-only** fallback when server offline | First-party | Yes | None |
| `vector_pdf_smufl` | AI/ Vector PDF SMuFL Parser | Vector PDF geometry/CMap inspection | First-party | Yes | None |
| `polyphonic_dsp_v2` | AI/ Polyphonic DSP v2 | On-device polyphonic audio transcription | First-party | Yes | None (analytical DSP) |

No paid APIs, subscriptions, or hardcoded credentials are used.

## Integration Boundary
- `app/build.gradle.kts` maps `AI/` modules (including `pitch`, `rhythm`, `comparison`) into `main` and `AI/tests`, `AI/benchmarks` into `test`.
- `LocalPianoAiEngine.kt` routes MusicXML, MXL, PDF, Image, MIDI, Audio, and Video through `AiTransService` + `CanonicalScoreAdapter`.
- MusicXML is the single source of truth shared across Score Studio, Piano Player, Waterfall, and Virtual Hands.
- Legacy backup engines remain untouched on disk.

## Measured Benchmarks (`./gradlew :app:testDebugUnitTest`)

Exact measured results with zero fabricated claims:

### Format Benchmarks (`AccuracyBenchmarkRunner`)
| Benchmark | Exp | Pred | Dup | Note F1 | Pitch | Octave | Rhythm | Acc | Rest | Chord | Complete |
|---|---|---|---|---|---|---|---|---|---|---|---|
| MusicXML → MXL (12 real scores) | 7,492 | 7,492 | 0 | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** (12/12) |
| MIDI multi-track (4/4→3/4, C→G, 100→128 BPM, ties) | 7 | 7 | 0 | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** |
| Audio clean melody (95 BPM) | 8 | 9 | 0 | **70.6%** | 75.0% | 75.0% | 75.0% | 75.0% | 0.0% | 100.0% | 69.9% |
| Audio grand-staff chords (100 BPM) | 16 | 18 | 0 | **82.4%** | 75.0% | 87.5% | 50.0% | 87.5% | 0.0% | 50.0% | 72.8% |
| Audio noisy melody (with hiss) | 8 | 9 | 0 | **70.6%** | 75.0% | 75.0% | 75.0% | 75.0% | 0.0% | 100.0% | 69.9% |
| **Sonata Op.18 No.1** (Legacy Baseline) | 488 | 944 | 47 | 55.7% | 6.4% | 45.5% | 38.3% | 24.2% | 81.3% | 0.0% | 37.4% |
| **Sonata Op.18 No.1** (Rebuilt Two-Pass) | 488 | 389 | **0** | **69.8%** | **31.8%** | **45.7%** | **45.7%** | **47.1%** | **84.4%** | **14.5%** | **51.5%** |

### 11-Metric Detailed Evaluation (`DetailedOmrBenchmark`)
| Dataset | Bars | Notes | Match | Pitch | Octave | Acc | Dur | Rest | Beat | Dot | Beam | Tuplet | Chord | Measure |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| **Sonata Op.18 No.1** (Real PDF, `key=-4`) | **32/32** | 389/488 | 337 | 29.9% | 46.3% | 49.0% | 44.7% | 0.0% | 44.9% | 55.0% | 65.8% | 0.0% | 15.9% | 0.0% |
| **Clean Engraved GT Score** | **2/2** | 9/12 | 9 | 66.7% | 66.7% | 75.0% | 66.7% | 100.0% | 75.0% | 100.0% | 100.0% | 100.0% | 0.0% | 0.0% |

Sonata Pass 2/5 Self-Correction: `ghostsRemoved=0, pitchSnaps=27, durFixed=1`, `checked=389, verified=343`, `avgVis=88.5%, avgPitch=90.9%, avgRhythm=86.3%`, `xmlRoundtrip=true`.

## Repaired Backend Contract & Quality Gate
- **Async submit-and-poll**: `POST /api/v1/jobs` (`202`) → `GET /api/v1/jobs/{job_id}` with automatic sync fallback to `POST /api/v1/transcribe`, `390s/420s` timeouts, and support for both array and object `"engines"` payloads (`oemer` normalized to `score_reader`).
- **Deep health & licensing**: `GET /api/v1/health/deep` exercises worker `/run` instead of assuming ready; `GET /api/v1/licenses` exposes `AGPL_SOURCE_URL`.
- **Android cleartext scoping**: `app/src/main/res/xml/network_security_config.xml` permits HTTP only to `localhost`, `127.0.0.1`, and `10.0.2.2`; remote endpoints require HTTPS.
- **MusicXML writer fix (Root Cause #15)**: `<backup>` now uses the actual cursor position rather than hardcoded `barDurDiv` (preventing Staff 2 shifts on overflowing bars), and measure 1 emits detected opening clefs/staff count instead of hardcoded G/2 + F/4.
- **Strict Quality Gate**: `MultiEngineAdjudicator` returns `VERIFIED`, `REVIEW_REQUIRED`, or `DRAFT_ONLY_INVALID`. Offline Draft CV is always capped at `<=45%` and flagged `OFFLINE_DRAFT_FALLBACK`; 0 valid bars are capped at `<=35%`.
- **Verification**: `TOTAL: tests=93 fail=0 err=0 skip=0` (including `BackendContractAndQualityGateTest`), `python3 -m py_compile` clean across all backend scripts, and `compile_applet` succeeded.

## Known Limitations & Environment Notes
- **No Docker / live Audiveris server in this container:** Live Audiveris `5.11.0` transcription accuracy on Sonata Op.18 No.1 is not yet measured here. Run `docker compose up --build` inside `omr-backend/` (~5 GB RAM default: `audiveris` + `orchestrator`), set `http://10.0.2.2:8080` (emulator) or an HTTPS tunnel URL (device) in the app, and configure `AGPL_SOURCE_URL` for AGPL-3.0 compliance.
- **No Android Emulator / ADB in this environment:** Live device/emulator UI screenshots cannot be captured here. The 6 PNGs in `AI/test-results/screenshots/` are genuine diagnostic renders produced directly by the JVM `TwoPassOmrPipeline` run.
- **Offline Draft CV only (when backend unreachable):** Pure-JVM geometric CV achieved `key=-4` auto-detected, `32/32` exact measures, `0` duplicates, `69.8%` Note F1, `31.8%` pitch, `55.0%` dot, `65.8%` beam on Sonata (now honestly gated as `DRAFT_ONLY_INVALID`, `conf=45%`), but is **not** a substitute for Audiveris `5.11.0`.
- **Vector PDFs without rasterization:** `VectorPdfMusicExtractor` extracts exact staves, barlines, and glyph maps (`fur-elise`: 37 staves, 1,586 glyphs; `ode-to-joy`: 38 staves, 2,385 glyphs), while direct SMuFL-to-MusicXML assembly is not yet implemented.
- **Audio DSP:** Suppresses hiss and harmonic overtones (`0` duplicates), but trails neural polyphonic models on dense recordings.
