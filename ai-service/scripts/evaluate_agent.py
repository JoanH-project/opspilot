from __future__ import annotations

import hashlib
import json
import math
import os
import statistics
import sys
import time
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CASE_FILES = [
    ROOT / "evaluation" / "agent_holdout.json",
    ROOT / "evaluation" / "agent_generalization.json",
]
ENDPOINT = os.environ.get("AI_AGENT_EVAL_URL", "http://localhost:8001/internal/v1/agent/decide")
TOKEN = os.environ.get("AI_INTERNAL_TOKEN", "")


def percentile(values: list[float], percent: int) -> float | None:
    if not values:
        return None
    return round(sorted(values)[max(0, math.ceil(len(values) * percent / 100) - 1)], 1)


def evaluate_file(path: Path, client: httpx.Client) -> dict:
    cases = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(cases, list) or not cases:
        raise ValueError(f"Evaluation set must be a non-empty list: {path}")

    results: list[dict] = []
    latencies: list[float] = []
    valid_calls = 0
    invalid_decisions = 0
    selection_success = 0
    status_counts: dict[str, int] = {
        "200": 0,
        "422": 0,
        "502": 0,
        "503": 0,
        "other_http": 0,
        "network_error": 0,
    }

    for case in cases:
        started = time.perf_counter()
        observed: dict = {}
        try:
            request_payload = {"messages": case["messages"]}
            requested_mode = os.environ.get("AI_AGENT_EVAL_DECISION_MODE")
            requested_budget = os.environ.get("AI_AGENT_EVAL_CONTEXT_BUDGET")
            if requested_mode:
                request_payload["decision_mode"] = requested_mode
            if requested_budget:
                request_payload["context_budget"] = int(requested_budget)
            response = client.post(
                ENDPOINT,
                headers={"X-Opspilot-Service-Token": TOKEN},
                json=request_payload,
                timeout=125,
            )
            elapsed = (time.perf_counter() - started) * 1000
            latencies.append(elapsed)
            if response.status_code == 200:
                status_counts["200"] += 1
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
                observed = {
                    "status": 200,
                    "decision": decision.get("status"),
                    "tools": names,
                    "tool_calls": [
                        {
                            "name": call["name"],
                            "argument_fields": sorted(call.get("arguments", {}).keys()),
                        }
                        for call in calls
                    ],
                    "final_content_length": len(decision.get("content", "")),
                    "final_content_sha256": hashlib.sha256(
                        decision.get("content", "").encode("utf-8")
                    ).hexdigest(),
                    "prompt_tokens": decision.get("prompt_tokens"),
                    "completion_tokens": decision.get("completion_tokens"),
                    "selected_correctly": selected,
                }
            else:
                if response.status_code in (502, 503):
                    status_counts[str(response.status_code)] += 1
                elif response.status_code == 422:
                    status_counts["422"] += 1
                else:
                    status_counts["other_http"] += 1
                invalid_decisions += response.status_code == 502
                try:
                    detail = response.json().get("detail")
                except (json.JSONDecodeError, AttributeError):
                    detail = None
                observed = {
                    "status": response.status_code,
                    "error": detail,
                    "failure_code": response.headers.get("X-Opspilot-Error-Code"),
                }
        except httpx.HTTPError as exc:
            elapsed = (time.perf_counter() - started) * 1000
            latencies.append(elapsed)
            status_counts["network_error"] += 1
            observed = {"status": "NETWORK_ERROR", "error_type": type(exc).__name__}

        expected = {
            "required_tools": case.get("required_tools", []),
            "forbidden_tools": case.get("forbidden_tools", []),
            "require_no_tools": case.get("require_no_tools", False),
        }
        results.append(
            {
                "id": case["id"],
                "category": case.get("category"),
                "expected": expected,
                "observed": observed,
                "latency_ms": round(elapsed, 1),
            }
        )

    total = len(cases)
    completed = status_counts["200"]
    return {
        "dataset": path.name,
        "sample_count": total,
        "completed_count": completed,
        "request_success_rate": round(completed / total, 4),
        "http_status_counts": status_counts,
        "tool_selection_accuracy": {
            "success": selection_success,
            "samples": total,
            "rate": round(selection_success / total, 4),
        },
        "tool_argument_validity": {
            "valid_calls": valid_calls,
            "invalid_decisions": invalid_decisions,
            "rate": round(valid_calls / (valid_calls + invalid_decisions), 4)
            if valid_calls + invalid_decisions
            else None,
            "note": (
                "HTTP 200 tool calls passed Pydantic validation; HTTP 502 denotes an invalid "
                "model decision."
            ),
        },
        "decision_latency_ms": {
            "mean": round(statistics.mean(latencies), 1) if latencies else None,
            "p50": percentile(latencies, 50),
            "p95": percentile(latencies, 95),
        },
        "multi_step_completion": "NOT_MEASURED: this runner evaluates one model decision per case.",
        "business_writes": "NOT_MEASURED: this runner calls the model decision endpoint only.",
        "cases": results,
    }


def main() -> int:
    if len(TOKEN) < 32:
        print(
            json.dumps(
                {"status": "BLOCKED", "reason": "Set AI_INTERNAL_TOKEN in the local environment."}
            )
        )
        return 2

    configured_files = os.environ.get("AI_AGENT_EVAL_CASES")
    case_files = (
        [Path(item).expanduser() for item in configured_files.split(os.pathsep) if item]
        if configured_files
        else DEFAULT_CASE_FILES
    )
    try:
        with httpx.Client() as client:
            datasets = [evaluate_file(path, client) for path in case_files]
    except (OSError, json.JSONDecodeError, ValueError) as exc:
        print(json.dumps({"status": "BLOCKED", "reason": type(exc).__name__}))
        return 2

    original = next((item for item in datasets if item["dataset"] == "agent_holdout.json"), None)
    generalization = next(
        (item for item in datasets if item["dataset"] == "agent_generalization.json"), None
    )
    meets_thresholds = bool(
        original
        and generalization
        and original["request_success_rate"] >= 0.95
        and original["tool_selection_accuracy"]["success"] >= 21
        and generalization["request_success_rate"] >= 0.95
        and generalization["tool_selection_accuracy"]["rate"] >= 0.95
    )
    report = {
        "status": "PASS" if meets_thresholds else "PARTIAL",
        "model": os.environ.get("AI_AGENT_MODEL", "qwen3:4b"),
        "decision_mode": os.environ.get("AI_AGENT_DECISION_MODE", "native_tools"),
        "context_budget_characters": int(os.environ.get("AI_AGENT_CONTEXT_BUDGET", "12000")),
        "evaluation_context_budget_characters": int(os.environ["AI_AGENT_EVAL_CONTEXT_BUDGET"])
        if os.environ.get("AI_AGENT_EVAL_CONTEXT_BUDGET")
        else None,
        "inference_options": {"temperature": 0, "num_predict": 512},
        "thresholds": {
            "original_request_success_rate": ">= 95%",
            "original_tool_selection": ">= 21/24",
            "generalization_request_success_rate": ">= 95%",
            "generalization_tool_selection_rate": ">= 95%",
        },
        "datasets": datasets,
        "end_to_end_task_completion": "NOT_MEASURED: requires the Spring/MySQL/browser path.",
        "unauthorized_tool_calls": (
            "NOT_MEASURED: enforced separately by the backend acceptance suite."
        ),
        "unconfirmed_writes": "NOT_MEASURED: this runner never calls business write services.",
        "duplicate_writes": "NOT_MEASURED: this runner never calls business write services.",
        "reference_correctness": "NOT_MEASURED: this runner never queries workspace data.",
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if meets_thresholds else 1


if __name__ == "__main__":
    sys.exit(main())
