"""Real multi-engine OMR benchmark CLI.

Usage:
    python benchmark.py --pairs ./eval_pairs --server http://localhost:8080

Where ./eval_pairs contains matching pairs:
    piece_01.pdf (or .png/.jpg) + piece_01.musicxml (ground truth)
"""
import argparse
import json
from pathlib import Path
from typing import Dict, List

import httpx

from app.consensus import CATEGORIES, benchmark_against_truth


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--pairs", required=True, help="Directory with sheet (.pdf/.png/.jpg) + ground-truth .musicxml pairs")
    parser.add_argument("--server", default="http://localhost:8080", help="Orchestrator base URL")
    parser.add_argument("--out", default="benchmark_report.json", help="Output JSON report path")
    args = parser.parse_args()

    pairs_dir = Path(args.pairs)
    truths = sorted(pairs_dir.glob("*.musicxml"))
    if not truths:
        raise SystemExit(f"No ground-truth .musicxml files found in {pairs_dir}")

    totals: Dict[str, Dict[str, List[float]]] = {}
    per_piece = []

    with httpx.Client(timeout=300.0) as client:
        for truth_path in truths:
            stem = truth_path.stem
            sheet_path = next(
                (pairs_dir / f"{stem}{ext}" for ext in (".pdf", ".png", ".jpg", ".jpeg") if (pairs_dir / f"{stem}{ext}").exists()),
                None,
            )
            if not sheet_path:
                print(f"[SKIP] No matching PDF/PNG/JPG for {truth_path.name}")
                continue
            print(f"[RUN] {sheet_path.name} vs {truth_path.name}")
            with sheet_path.open("rb") as fh:
                resp = client.post(
                    f"{args.server.rstrip('/')}/api/v1/transcribe",
                    files={"file": (sheet_path.name, fh)},
                )
            resp.raise_for_status()
            data = resp.json()
            eng_xml = {
                e["id"]: e["musicxml"]
                for e in data["engines"]
                if e.get("status") == "ok" and e.get("musicxml")
            }
            piece_scores = benchmark_against_truth(truth_path.read_text(encoding="utf-8"), eng_xml)
            per_piece.append({"piece": stem, "scores": piece_scores})
            for eng, cat_map in piece_scores.items():
                totals.setdefault(eng, {c: [] for c in CATEGORIES})
                for c, val in cat_map.items():
                    totals[eng][c].append(val)

    summary = {}
    winners = {}
    for cat in CATEGORIES:
        best_eng = None
        best_val = -1.0
        for eng, cat_lists in totals.items():
            avg = round(sum(cat_lists[cat]) / max(1, len(cat_lists[cat])), 2)
            summary.setdefault(eng, {})[cat] = avg
            if avg > best_val:
                best_val = avg
                best_eng = eng
        winners[cat] = {"engine": best_eng, "avg_accuracy_pct": best_val}

    report = {"summary_avg_pct": summary, "best_engine_by_category": winners, "pieces": per_piece}
    Path(args.out).write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report["best_engine_by_category"], indent=2))


if __name__ == "__main__":
    main()
