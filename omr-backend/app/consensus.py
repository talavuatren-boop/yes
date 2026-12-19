"""Real MusicXML normalization, 10-dimension comparison, and consensus adjudicator.

Never blindly merges conflicting results or invents notes. Uses only stdlib XML so it
runs fast with low memory inside the orchestrator and standalone benchmark CLI.
"""
from __future__ import annotations

import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple


ENGINE_PRIORITY = ["audiveris", "homr", "score_reader", "clarity_omr"]
CATEGORIES = [
    "key_signature",
    "time_signature",
    "clef",
    "pitch",
    "octave",
    "chord",
    "rhythm",
    "rest",
    "tie",
    "accidental",
]


@dataclass
class NormNote:
    beat_slot: int  # quarter-beats * 240
    staff: int
    voice: int
    is_rest: bool
    step: str = ""
    alter: int = 0
    octave: int = 0
    duration_beats: float = 0.0
    tie_start: bool = False
    tie_stop: bool = False
    accidental: str = ""


@dataclass
class NormMeasure:
    number: int
    key_fifths: Optional[int] = None
    time_sig: Optional[Tuple[int, int]] = None
    clefs: Dict[int, str] = field(default_factory=dict)
    notes: List[NormNote] = field(default_factory=list)
    is_implicit: bool = False


@dataclass
class NormScore:
    engine: str
    measures: List[NormMeasure] = field(default_factory=list)


def _strip_ns(tag: str) -> str:
    return tag.split("}", 1)[1] if "}" in tag else tag


def parse_musicxml_normalized(xml_text: str, engine: str) -> NormScore:
    root = ET.fromstring(xml_text)
    measures_by_num: Dict[int, NormMeasure] = {}
    for part in root.iter():
        if _strip_ns(part.tag) != "part":
            continue
        divisions = 1.0
        for m_el in list(part):
            if _strip_ns(m_el.tag) != "measure":
                continue
            num_raw = m_el.attrib.get("number", "1")
            num = int("".join(ch for ch in num_raw if ch.isdigit()) or "1")
            is_imp = m_el.attrib.get("implicit", "").lower() == "yes"
            nm = measures_by_num.setdefault(num, NormMeasure(number=num, is_implicit=is_imp))
            if is_imp:
                nm.is_implicit = True
            cursor = 0.0
            last_onset = 0.0
            for child in list(m_el):
                tag = _strip_ns(child.tag)
                if tag == "attributes":
                    for attr in list(child):
                        at = _strip_ns(attr.tag)
                        if at == "divisions" and (attr.text or "").strip():
                            divisions = max(1.0, float(attr.text.strip()))
                        elif at == "key":
                            for k in list(attr):
                                if _strip_ns(k.tag) == "fifths" and (k.text or "").strip():
                                    nm.key_fifths = int(k.text.strip())
                        elif at == "time":
                            beats = beat_type = None
                            for t in list(attr):
                                tt = _strip_ns(t.tag)
                                if tt == "beats" and (t.text or "").strip():
                                    beats = int(t.text.strip())
                                elif tt == "beat-type" and (t.text or "").strip():
                                    beat_type = int(t.text.strip())
                            if beats and beat_type:
                                nm.time_sig = (beats, beat_type)
                        elif at == "clef":
                            snum = int(attr.attrib.get("number", "1"))
                            sign = "G"
                            line = ""
                            for c in list(attr):
                                ct = _strip_ns(c.tag)
                                if ct == "sign" and (c.text or "").strip():
                                    sign = c.text.strip().upper()
                                elif ct == "line" and (c.text or "").strip():
                                    line = c.text.strip()
                            nm.clefs[snum] = f"{sign}{line}"
                elif tag == "backup":
                    for d in list(child):
                        if _strip_ns(d.tag) == "duration" and (d.text or "").strip():
                            cursor = max(0.0, cursor - float(d.text.strip()) / divisions)
                elif tag == "forward":
                    for d in list(child):
                        if _strip_ns(d.tag) == "duration" and (d.text or "").strip():
                            cursor += float(d.text.strip()) / divisions
                elif tag == "note":
                    is_chord = False
                    is_rest = False
                    is_grace = False
                    step = ""
                    alter = 0
                    octave = 0
                    dur = 0.0
                    staff = 1
                    voice = 1
                    tie_start = False
                    tie_stop = False
                    acc = ""
                    for nc in list(child):
                        nt = _strip_ns(nc.tag)
                        if nt == "chord":
                            is_chord = True
                        elif nt == "rest":
                            is_rest = True
                        elif nt == "grace":
                            is_grace = True
                        elif nt == "pitch":
                            for pc in list(nc):
                                pt = _strip_ns(pc.tag)
                                if pt == "step" and (pc.text or "").strip():
                                    step = pc.text.strip().upper()
                                elif pt == "alter" and (pc.text or "").strip():
                                    alter = int(round(float(pc.text.strip())))
                                elif pt == "octave" and (pc.text or "").strip():
                                    octave = int(pc.text.strip())
                        elif nt == "duration" and (nc.text or "").strip():
                            dur = float(nc.text.strip()) / divisions
                        elif nt == "staff" and (nc.text or "").strip():
                            staff = int(nc.text.strip())
                        elif nt == "voice" and (nc.text or "").strip():
                            voice = int(nc.text.strip())
                        elif nt == "tie":
                            t_type = nc.attrib.get("type", "").lower()
                            if t_type == "start":
                                tie_start = True
                            elif t_type == "stop":
                                tie_stop = True
                        elif nt == "accidental" and (nc.text or "").strip():
                            acc = nc.text.strip().lower()
                    if is_grace:
                        continue
                    onset = last_onset if is_chord else cursor
                    nm.notes.append(
                        NormNote(
                            beat_slot=int(round(onset * 240)),
                            staff=staff,
                            voice=voice,
                            is_rest=is_rest,
                            step=step,
                            alter=alter,
                            octave=octave,
                            duration_beats=round(dur, 4),
                            tie_start=tie_start,
                            tie_stop=tie_stop,
                            accidental=acc,
                        )
                    )
                    if not is_chord:
                        last_onset = cursor
                        cursor += dur
    return NormScore(
        engine=engine,
        measures=[measures_by_num[k] for k in sorted(measures_by_num.keys())],
    )


def _measure_signature(nm: NormMeasure, category: str) -> str:
    if category == "key_signature":
        return str(nm.key_fifths)
    if category == "time_signature":
        return f"{nm.time_sig[0]}/{nm.time_sig[1]}" if nm.time_sig else ""
    if category == "clef":
        return ",".join(f"{k}:{nm.clefs[k]}" for k in sorted(nm.clefs))
    sounding = sorted(
        (n for n in nm.notes if not n.is_rest),
        key=lambda x: (x.beat_slot, x.staff, x.octave, x.step, x.alter),
    )
    if category == "pitch":
        return "|".join(f"{n.beat_slot}:{n.staff}:{n.step}{n.alter}" for n in sounding)
    if category == "octave":
        return "|".join(f"{n.beat_slot}:{n.staff}:{n.octave}" for n in sounding)
    if category == "chord":
        groups: Dict[Tuple[int, int], List[str]] = {}
        for n in sounding:
            groups.setdefault((n.beat_slot, n.staff), []).append(f"{n.step}{n.alter}{n.octave}")
        chords = {k: sorted(v) for k, v in groups.items() if len(v) >= 2}
        return "|".join(f"{k[0]}:{k[1]}={','.join(v)}" for k, v in sorted(chords.items()))
    if category == "rhythm":
        return "|".join(f"{n.beat_slot}:{n.staff}:{n.duration_beats:.3f}" for n in sounding)
    if category == "rest":
        rests = sorted((n for n in nm.notes if n.is_rest), key=lambda x: (x.beat_slot, x.staff, x.duration_beats))
        return "|".join(f"{r.beat_slot}:{r.staff}:{r.duration_beats:.3f}" for r in rests)
    if category == "tie":
        return "|".join(f"{n.beat_slot}:{n.staff}:{int(n.tie_start)}{int(n.tie_stop)}" for n in sounding)
    if category == "accidental":
        return "|".join(f"{n.beat_slot}:{n.staff}:{n.step}:{n.alter}:{n.accidental}" for n in sounding)
    return ""


def _measure_expected_beats(time_sig: Tuple[int, int]) -> float:
    beats, beat_type = time_sig
    return (beats * 4.0) / max(1, beat_type)


def _normalize_pickup_offset(score: NormScore) -> NormScore:
    """Aligns pickup measure numbering (0 vs 1) when an engine numbers anacrusis as measure 0."""
    if not score.measures:
        return score
    first_num = score.measures[0].number
    if first_num == 0:
        shifted = [
            NormMeasure(
                number=m.number + 1,
                key_fifths=m.key_fifths,
                time_sig=m.time_sig,
                clefs=dict(m.clefs),
                notes=list(m.notes),
                is_implicit=m.is_implicit,
            )
            for m in score.measures
        ]
        return NormScore(engine=score.engine, measures=shifted)
    return score


def validate_score_structure(score: NormScore) -> dict:
    """Checks bar duration sums and duplicate simultaneous notes per (staff, voice).

    Prevents blind voting where 2-3 engines agree on the same structurally broken bar.
    """
    active_ts: Tuple[int, int] = (4, 4)
    valid_measures = 0
    duplicates = 0
    issues: List[dict] = []

    for idx, m in enumerate(score.measures):
        if m.time_sig is not None:
            active_ts = m.time_sig
        expected = _measure_expected_beats(active_ts)
        by_sv: Dict[Tuple[int, int], List[NormNote]] = {}
        seen = set()
        for n in m.notes:
            by_sv.setdefault((n.staff, n.voice), []).append(n)
            if not n.is_rest:
                dk = (n.staff, n.voice, n.beat_slot, n.step, n.alter, n.octave)
                if dk in seen:
                    duplicates += 1
                    issues.append({
                        "measure_number": m.number,
                        "issue_type": "duplicate_note",
                        "detail": f"Duplicate {n.step}{n.alter}/{n.octave} at slot {n.beat_slot}",
                    })
                seen.add(dk)

        m_ok = True
        for (staff, voice), notes in by_sv.items():
            max_end = max((n.beat_slot / 240.0 + n.duration_beats for n in notes), default=0.0)
            # Allow authentic pickup bar only when explicitly marked implicit="yes"
            # or as a short opening bar of a multi-measure score. Never mask a broken single bar.
            if (m.is_implicit or (idx == 0 and len(score.measures) >= 2)) and 0.1 < max_end < expected - 0.15:
                continue
            if max_end > expected + 0.12 or max_end < expected - 0.15:
                m_ok = False
                issues.append({
                    "measure_number": m.number,
                    "issue_type": "timing_mismatch",
                    "detail": f"staff {staff} v{voice} ends at {max_end:.2f}/{expected:.2f} beats",
                })
        if m_ok:
            valid_measures += 1

    total = len(score.measures)
    ratio = (valid_measures / total) if total > 0 else 0.0
    return {
        "valid_measures": valid_measures,
        "total_measures": total,
        "timing_ratio": round(ratio, 4),
        "duplicate_count": duplicates,
        "issues": issues,
    }


def compare_engine_outputs(engine_xml: Dict[str, str]) -> dict:
    parsed: Dict[str, NormScore] = {}
    validations: Dict[str, dict] = {}
    for eng, xml_text in engine_xml.items():
        if xml_text:
            norm = _normalize_pickup_offset(parse_musicxml_normalized(xml_text, eng))
            parsed[eng] = norm
            validations[eng] = validate_score_structure(norm)

    if not parsed:
        return {
            "selected_engine": None,
            "musicxml": "",
            "confidence_percent": 0,
            "category_agreement": {},
            "disagreements": [],
            "validation_summary": {},
        }

    engines = [e for e in ENGINE_PRIORITY if e in parsed] + [e for e in parsed if e not in ENGINE_PRIORITY]
    selected_engine = engines[0]

    if len(engines) == 1:
        val = validations[selected_engine]
        raw_conf = int(round(val["timing_ratio"] * 100 - val["duplicate_count"] * 5))
        if val["total_measures"] > 0 and val["valid_measures"] == 0:
            cap = 35
        elif val["timing_ratio"] < 0.5:
            cap = 45
        elif val["timing_ratio"] < 0.85:
            cap = 75
        else:
            cap = 92
        return {
            "selected_engine": selected_engine,
            "musicxml": engine_xml[selected_engine],
            "confidence_percent": max(0, min(cap, raw_conf)),
            "single_engine_only": True,
            "category_agreement": {},  # Single engine has no cross-engine agreement
            "disagreements": [],
            "validation_summary": validations,
            "structural_warnings": val["issues"],
        }

    all_mnums = sorted({m.number for sc in parsed.values() for m in sc.measures})
    disagreements = []
    agree_counts = {c: 0 for c in CATEGORIES}
    total_checks = {c: 0 for c in CATEGORIES}

    for mnum in all_mnums:
        m_map = {e: next((m for m in parsed[e].measures if m.number == mnum), None) for e in engines}
        for cat in CATEGORIES:
            sigs = {}
            for e, m in m_map.items():
                if m is not None:
                    sigs[e] = _measure_signature(m, cat)
            if len(sigs) < 2:
                continue
            total_checks[cat] += 1
            unique_vals = set(sigs.values())
            if len(unique_vals) == 1:
                agree_counts[cat] += 1
            else:
                disagreements.append({
                    "measure_number": mnum,
                    "category": cat,
                    "engine_values": sigs,
                })

    cat_agreement = {
        c: (round(agree_counts[c] / total_checks[c], 4) if total_checks[c] > 0 else 1.0)
        for c in CATEGORIES
    }
    avg_agree = sum(cat_agreement.values()) / len(CATEGORIES)

    # Pick best engine weighted by BOTH structural validity and inter-engine agreement.
    # Blind voting alone cannot beat a structurally valid score.
    best_engine = selected_engine
    best_rank = (-1.0, -1, -1, -999)
    for e in engines:
        agree_score = 0
        for mnum in all_mnums:
            m_e = next((m for m in parsed[e].measures if m.number == mnum), None)
            if m_e is None:
                continue
            for cat in CATEGORIES:
                s_e = _measure_signature(m_e, cat)
                agree_score += sum(
                    1 for other in engines if other != e
                    and any(om.number == mnum and _measure_signature(om, cat) == s_e for om in parsed[other].measures)
                )
        v = validations[e]
        timing_valid = v["timing_ratio"]
        dup_penalty = -v["duplicate_count"]
        prio = -ENGINE_PRIORITY.index(e) if e in ENGINE_PRIORITY else -10
        rank = (timing_valid, dup_penalty, agree_score, prio)
        if rank > best_rank:
            best_rank = rank
            best_engine = e

    best_val = validations[best_engine]
    raw_conf = int(round((avg_agree * 0.55 + best_val["timing_ratio"] * 0.45) * 100 - best_val["duplicate_count"] * 5))
    # Cap confidence strictly when structural validation fails — 3 wrong agreeing engines never earn high confidence
    if best_val["total_measures"] > 0 and best_val["valid_measures"] == 0:
        cap = 45
    elif best_val["timing_ratio"] < 0.5:
        cap = 62
    elif best_val["timing_ratio"] < 0.85:
        cap = 78
    else:
        cap = 99
    confidence = max(0, min(cap, raw_conf))

    return {
        "selected_engine": best_engine,
        "musicxml": engine_xml[best_engine],
        "confidence_percent": confidence,
        "single_engine_only": False,
        "category_agreement": cat_agreement,
        "disagreements": disagreements,
        "validation_summary": validations,
        "structural_warnings": best_val["issues"],
    }


def benchmark_against_truth(truth_xml: str, engine_xml: Dict[str, str]) -> Dict[str, Dict[str, float]]:
    truth = _normalize_pickup_offset(parse_musicxml_normalized(truth_xml, "ground_truth"))
    truth_by_num = {m.number: m for m in truth.measures}
    report: Dict[str, Dict[str, float]] = {}
    for eng, xml_text in engine_xml.items():
        pred = _normalize_pickup_offset(parse_musicxml_normalized(xml_text, eng))
        pred_by_num = {m.number: m for m in pred.measures}
        scores: Dict[str, float] = {}
        for cat in CATEGORIES:
            hit = 0
            total = 0
            for mnum, tm in truth_by_num.items():
                pm = pred_by_num.get(mnum)
                total += 1
                if pm is not None and _measure_signature(tm, cat) == _measure_signature(pm, cat):
                    hit += 1
            scores[cat] = round((hit * 100.0 / total) if total else 100.0, 2)
        report[eng] = scores
    return report
