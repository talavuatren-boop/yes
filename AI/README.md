# AI/ — Rebuilt AI Trans Engine for Piano Studio

Independent, modular transcription engine built from scratch inside `AI/` without modifying or deleting the legacy backup engines (`app/src/main/java/com/example/music/omr/*`, `OnDeviceAudioTranscriber.kt`, `MidiCodec.kt`).

## Architecture

```
AI/
├── config/
│   └── AiTransConfig.kt              # Runtime config (optional self-hosted OMR URL, PDF/audio limits)
├── core/
│   ├── music_data/
│   │   └── CanonicalMusicData.kt     # Engine-independent canonical IR (pitch, key, meter, notes, validation)
│   ├── musicxml/
│   │   ├── AiMusicXmlParser.kt       # Pure-JDK DOM MusicXML 3.1/4.0 + MXL (ZIP) parser
│   │   └── AiMusicXmlWriter.kt       # Full MusicXML 3.1 serializer (DIVISIONS = 24, multi-voice, ties, tuplets)
│   ├── validation/
│   │   └── ScoreValidator.kt         # Independent structural/theory validator + MusicXML round-trip check
│   └── pipeline/
│       ├── AiTransService.kt         # Public API facade routing each format to its dedicated engine
│       └── CanonicalScoreAdapter.kt  # Bidirectional adapter to Piano Studio's ScoreDocument
├── engines/
│   ├── omr/
│   │   ├── StaffAndSystemDetector.kt # 5-line staff tracker, vertical grand-staff pairing, staff erasure
│   │   ├── SymbolAndNoteRecognizer.kt# Barlines, noteheads, stems, beams, dots, accidentals, chords
│   │   ├── MultiEngineAdjudicator.kt # Validation-first multi-engine ranking (no blind merging)
│   │   └── CoreOmrEngine.kt          # Orchestrates preprocessing -> staff -> symbols -> post-processing
│   ├── pdf/
│   │   ├── PdfStructureAnalyzer.kt   # Per-page VECTOR/SCANNED/HYBRID classifier + JPEG/FlateDecode extractor
│   │   ├── VectorPdfMusicExtractor.kt# CTM + horizontal staff/barline + ToUnicode CMap extractor
│   │   └── PdfTranscriptionEngine.kt # Embedded MusicXML/MIDI -> Vector -> External OMR -> Core OMR
│   ├── image/
│   │   └── ImageOmrEngine.kt         # Photo/scan wrapper with Core OMR + optional external OMR workers
│   ├── midi/
│   │   └── MidiTranscriptionEngine.kt# SMF 0/1/2 + RMID parser/encoder (variable tempo/meter/key, ties, CC64/66/67)
│   ├── audio/
│   │   └── AudioTranscriptionEngine.kt# 8192-pt Hann FFT, noise gate, 74% harmonic peel, bass bleed rejection
│   └── video/
│       └── VideoTranscriptionEngine.kt# Audio delegation + 5-line sheet-frame detection & gated cross-check
├── models/
│   ├── OmrModelRegistry.kt           # Evaluated engines, licenses, weights, runtime compatibility
│   └── ExternalOmrClient.kt          # Optional HTTP client for self-hosted omr-backend
├── preprocessing/
│   └── ImagePreprocessor.kt          # Projection-variance deskew, integral-image adaptive binarize, denoise
├── notation/
│   ├── MusicTheoryInterpreter.kt     # Accidental scope rules (♯/♭/♮/𝄪/𝄫, ties, G/F/C clefs)
│   └── RhythmReconstructor.kt        # Median-phase beat align, triplet detection, cross-bar ties, rest filling
├── postprocessing/
│   └── ScorePostProcessor.kt         # Dedup, canonical ordering, chordWithPrevious, pedal inference
├── correction/
│   └── CorrectionSession.kt          # Undo/Redo commands, diff list, revalidation, durable verification
├── exporters/
│   └── ScoreExporters.kt             # MusicXML, compressed MXL, SMF MIDI, JSON validation report
├── benchmarks/
│   └── AccuracyBenchmarkRunner.kt    # Independent ground-truth evaluator (note/pitch/octave/rhythm/accidental/chord/rest)
└── tests/
    └── AiTransRebuildTest.kt         # Comprehensive JVM tests including real uploaded PDFs & all 12 bundled scores
```

## Evaluated Engines & License Compliance

| Engine ID | Name | Role | License | On-Device Android | External Weights |
|---|---|---|---|---|---|
| `vector_pdf_smufl` | AI/ Vector PDF SMuFL Parser | Vector PDF geometry/CMap inspection | First-party | Yes | None |
| `ai_core_omr` | AI/ Core Vision OMR | Primary on-device scanned PDF & photo OMR | First-party | Yes | None |
| `oemer` | Score Reader (`oemer`) | Neural primary backend worker | MIT | No (self-hosted HTTP) | ONNX checkpoints (`1st_*`/`2nd_*`) |
| `audiveris` | Audiveris | Secondary validation worker | AGPL-3.0 (isolated worker) | No (self-hosted HTTP) | Tesseract `.traineddata` |
| `clarity_omr` | Clarity-OMR | Third experimental cross-check worker | GPL-3.0 / CC-BY-SA-4.0 weights | No (self-hosted HTTP) | `clquwu/Clarity-OMR` (~200M params) |
| `polyphonic_dsp_v2` | AI/ Polyphonic DSP v2 | On-device polyphonic audio transcription | First-party | Yes | None (analytical DSP) |

No paid APIs, subscriptions, or hardcoded credentials are used. External backends (`oemer`, `audiveris`, `clarity_omr`) are strictly optional self-hosted workers accessed via `AiTransConfig.omrBackendUrl`. When offline or unconfigured, they are reported honestly as `NOT_CONFIGURED` or `UNAVAILABLE`.

## Integration Boundary

- `app/build.gradle.kts` includes `../AI` in `main` (excluding `tests/**` and `benchmarks/**`) and `../AI/tests`, `../AI/benchmarks` in `test`.
- `LocalPianoAiEngine.kt` routes MusicXML, MXL, PDF, Image, MIDI, Audio, and Video through `AiTransService` + `CanonicalScoreAdapter`.
- All downstream consumers (Score Studio, Piano Player, Waterfall, Virtual Hands) receive verified `ScoreDocument` derived from MusicXML as the single source of truth.
- Legacy backup engine files remain untouched on disk until further validation confirms full parity across all user scores.

## Measured Benchmarks (`./gradlew :app:testDebugUnitTest`)

Exact measured results from `AiTransRebuildTest` (no fabricated or projected metrics):

| Benchmark | Expected | Predicted | Note F1 | Pitch | Octave | Rhythm | Accidental | Rest | Chord | Complete |
|---|---|---|---|---|---|---|---|---|---|---|
| MusicXML → MXL round-trip (12 real scores) | 7,492 | 7,492 | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** (12/12) |
| MIDI multi-track (4/4→3/4, C→G, 100→128 BPM, ties) | 7 | 7 | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** | **100.0%** |
| Audio clean melody (95 BPM) | 8 | 9 | **70.6%** | 75.0% | 75.0% | 75.0% | 75.0% | 0.0% | 100.0% | 69.9% |
| Audio grand-staff chords (100 BPM) | 16 | 18 | **82.4%** | 75.0% | 87.5% | 50.0% | 87.5% | 0.0% | 50.0% | 72.8% |
| Audio noisy melody (with hiss) | 8 | 9 | **70.6%** | 75.0% | 75.0% | 75.0% | 75.0% | 0.0% | 100.0% | 69.9% |
| Uploaded **Sonata Op.18 No.1** scanned PDF (`CoreOmrEngine`) | 488 | 944 | 55.7% | 6.4% | 45.5% | 38.3% | 24.2% | 81.3% | 0.0% | 37.4% (conf capped at 45%) |

### Real Uploaded PDF Inspection
- `Sonata_In_A_Flat_Major_-_Op18_No1__Patchubun_dccfb57f.pdf`: classified `SCANNED`, 2 pages, extracted 2 embedded `1654x2140` JPEG pages, detected 8 grand-staff systems (5 + 3) and 33 bars (21 + 12).
- `fur-elise_11d2f4a9.pdf`: classified `VECTOR`, 4 pages, fonts `[MScore, BravuraText, MScoreText]`, 37 staves, 998 barline segments, 23 ToUnicode entries, 1,586 mapped glyphs (`unmappedGlyphs=0`).
- `ludwig-van-beethoven-ode-to-joy-piano-arranged_f00dbf33.pdf`: classified `VECTOR`, 5 pages, fonts `[MScore, BravuraText, MScoreText]`, 38 staves, 1,359 barline segments, 49 ToUnicode entries, 2,385 mapped glyphs (`unmappedGlyphs=0`).

## Known Limitations
- **Dense scanned PDFs (99% target NOT reached on-device):** Pure-JVM geometric CV (`CoreOmrEngine`) reliably detects staff systems and barlines on real scans (e.g., 33 bars on the Sonata PDF), but still produces substantial pitch/rhythm errors on dense polyphonic engraving (slurs, beams, chords, ornaments). For high-accuracy scanned OMR, deploy the self-hosted `omr-backend` (`oemer` MIT + `Audiveris` AGPL-3.0 + `Clarity-OMR` GPL-3.0) and set `omrBackendUrl`.
- **Vector PDFs without rasterization:** `VectorPdfMusicExtractor` extracts exact staves, barlines, and glyph maps honestly without fabricating pitches; direct SMuFL notehead-to-MusicXML assembly is not yet implemented, so Android uses `PdfRenderer` + `CoreOmrEngine` (or optional external `omr-backend`).
- **Audio tempo/onset accuracy:** Analytical DSP (`polyphonic_dsp_v2`) suppresses broadband hiss and harmonic overtones cleanly (0 duplicates on all 3 audio benchmarks), but lags neural transcription models (e.g. Basic Pitch / Onsets & Frames) on dense real-world piano recordings.
