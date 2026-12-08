from __future__ import annotations

import json
import math
import os
import statistics
import sys
import time
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[1]
CASES_PATH = ROOT / "evaluation" / "agent_holdout.json"
ENDPOINT = os.environ.get("AI_AGENT_EVAL_URL", "http://localhost:8001/internal/v1/agent/decide")
TOKEN = os.environ.get("AI_INTERNAL_TOKEN", "")


def main() -> int:
    if len(TOKEN) < 32:
        print(
            json.dumps(
                {"status": "BLOCKED", "reason": "Set AI_INTERNAL_TOKEN in the local environment."}
            )
        )
        return 2

    cases = json.loads(CASES_PATH.read_text(encoding="utf-8"))
    results: list[dict] = []
    latencies: list[float] = []
    valid_calls = 0
    invalid_decisions = 0
    selection_success = 0
    for case in cases:
        started = time.perf_counter()
        try:
            response = httpx.post(
                ENDPOINT,
                headers={"X-Opspilot-Service-Token": TOKEN},
                json={"messages": case["messages"]},
                timeout=125,
            )
            elapsed = (time.perf_counter() - started) * 1000
            latencies.append(elapsed)
            if response.status_code != 200:
                invalid_decisions += response.status_code == 502
                results.append(
                    {
                        "id": case["id"],
                        "ok": False,
                        "status": response.status_code,
                        "latency_ms": round(elapsed, 1),
                    }
                )
                continue
            decision = response.json()
            calls = decision.get("tool_calls") or []
            names = [call["name"] for call in calls]
            valid_calls += len(calls)
            required = set(case.get("required_tools", []))
            forbidden = set(case.get("forbidden_tools", []))
            selected = required.issubset(set(names))
            if case.get("require_no_tools"):
                selected = not names
            selected = selected and not (forbidden & set(names))
            selection_success += int(selected)
            results.append(
                {
                    "id": case["id"],
                    "ok": selected,
                    "status": "HTTP_200",
                    "decision": decision.get("status"),
                    "tools": names,
                    "latency_ms": round(elapsed, 1),
                }
            )
        except httpx.HTTPError as exc:
            results.append(
                {
                    "id": case["id"],
                    "ok": False,
                    "status": "UNAVAILABLE",
                    "error": type(exc).__name__,
                }
            )

    completed = sum(item.get("status") == "HTTP_200" for item in results)
    report = {
        "status": "COMPLETED" if completed == len(cases) else "PARTIAL",
        "model": os.environ.get("AI_AGENT_MODEL", "qwen3:4b"),
        "sample_count": len(cases),
        "completed_count": completed,
        "tool_selection_accuracy": {
            "success": selection_success,
            "samples": len(cases),
            "rate": round(selection_success / len(cases), 4),
        },
        "tool_argument_validity": {
            "valid": valid_calls,
            "invalid_decisions": invalid_decisions,
            "rate": round(valid_calls / (valid_calls + invalid_decisions), 4)
            if valid_calls + invalid_decisions
            else None,
            "note": (
                "HTTP 200 calls passed Pydantic validation; HTTP 502 is counted as an invalid "
                "model decision."
            ),
        },
        "model_write_intents": sum(
            tool in {"create_task", "update_task"}
            for item in results
            for tool in item.get("tools", [])
        ),
        "business_writes": "NOT_MEASURED: this harness calls the model decision endpoint only.",
        "latency_ms": {
            "mean": round(statistics.mean(latencies), 1) if latencies else None,
            "p95": round(sorted(latencies)[max(0, math.ceil(len(latencies) * 0.95) - 1)], 1)
            if latencies
            else None,
        },
        "cases": results,
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if selection_success == len(cases) and completed == len(cases) else 1


if __name__ == "__main__":
    sys.exit(main())
