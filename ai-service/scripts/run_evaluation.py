from __future__ import annotations

import argparse
import hashlib
import json
import os
import platform
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import UTC, datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REPO_ROOT = ROOT.parent
RESULTS = ROOT / "evaluation" / "results"
AGENT_SCRIPT = ROOT / "scripts" / "evaluate_agent.py"
RAG_SCRIPT = ROOT / "scripts" / "evaluate_retrieval.py"
DATASETS = {
    "agent_holdout.json": ROOT / "evaluation" / "agent_holdout.json",
    "agent_generalization.json": ROOT / "evaluation" / "agent_generalization.json",
    "corpus.json": ROOT / "evaluation" / "corpus.json",
}


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def git_sha() -> str | None:
    configured = os.environ.get("OPSPILOT_GIT_SHA")
    if configured and all(character in "0123456789abcdef" for character in configured.lower()):
        return configured.lower()
    try:
        return subprocess.check_output(
            ["git", "-C", str(REPO_ROOT), "rev-parse", "HEAD"],
            text=True,
            stderr=subprocess.DEVNULL,
        ).strip()
    except (OSError, subprocess.CalledProcessError):
        return None


def host_memory_bytes() -> int | None:
    if platform.system() == "Darwin":
        try:
            return int(subprocess.check_output(["sysctl", "-n", "hw.memsize"], text=True).strip())
        except (OSError, subprocess.CalledProcessError, ValueError):
            return None
    try:
        for line in Path("/proc/meminfo").read_text(encoding="utf-8").splitlines():
            if line.startswith("MemTotal:"):
                return int(line.split()[1]) * 1024
    except (OSError, ValueError):
        return None
    return None


def execution_memory_limit_bytes() -> int | None:
    """Return the current cgroup memory cap when the evaluator runs in a container."""
    if platform.system() != "Linux":
        return None
    candidates = (
        Path("/sys/fs/cgroup/memory.max"),
        Path("/sys/fs/cgroup/memory/memory.limit_in_bytes"),
    )
    for candidate in candidates:
        try:
            raw = candidate.read_text(encoding="utf-8").strip()
            if raw == "max":
                return None
            limit = int(raw)
            if limit > 0:
                return limit
        except (OSError, ValueError):
            continue
    return None


def ollama_state() -> dict:
    base_url = os.environ.get("AI_AGENT_EVAL_OLLAMA_URL", "http://localhost:11434")
    try:
        request = urllib.request.Request(f"{base_url.rstrip('/')}/api/ps", method="GET")
        with urllib.request.urlopen(request, timeout=1.5) as response:
            payload = json.loads(response.read().decode("utf-8"))
        running = payload.get("models", [])
        target = os.environ.get("AI_AGENT_MODEL", "qwen3:4b")
        loaded = any(item.get("name") == target or item.get("model") == target for item in running)
        return {"reachable": True, "target_model_loaded_before_run": loaded}
    except (OSError, TimeoutError, urllib.error.URLError, json.JSONDecodeError):
        return {"reachable": False, "target_model_loaded_before_run": None}


def run_script(
    script: Path, decision_mode: str | None = None, context_budget: int | None = None
) -> tuple[dict, int, float]:
    environment = os.environ.copy()
    if decision_mode:
        environment["AI_AGENT_EVAL_DECISION_MODE"] = decision_mode
        environment["AI_AGENT_DECISION_MODE"] = decision_mode
    if context_budget:
        environment["AI_AGENT_EVAL_CONTEXT_BUDGET"] = str(context_budget)
    started = time.perf_counter()
    result = subprocess.run(
        [sys.executable, str(script)],
        cwd=ROOT,
        env=environment,
        text=True,
        capture_output=True,
        timeout=int(os.environ.get("AI_EVALUATION_SCRIPT_TIMEOUT_SECONDS", "14400")),
        check=False,
    )
    elapsed = round(time.perf_counter() - started, 3)
    try:
        payload = json.loads(result.stdout)
    except json.JSONDecodeError as exc:
        if result.returncode < 0:
            payload = {
                "status": "BLOCKED",
                "error_category": "SUBPROCESS_TERMINATED_BY_SIGNAL",
                "signal_number": -result.returncode,
            }
        elif result.returncode != 0 and not result.stdout.strip():
            payload = {
                "status": "BLOCKED",
                "error_category": "SUBPROCESS_EXITED_WITHOUT_REPORT",
            }
        else:
            payload = {
                "status": "BLOCKED",
                "error_category": "EVALUATOR_OUTPUT_INVALID_JSON",
                "stderr_category": type(exc).__name__,
            }
    return payload, result.returncode, elapsed


def safe_results(payload: dict) -> list[dict]:
    datasets = payload.get("datasets", [])
    if not isinstance(datasets, list):
        return []
    return [item for item in datasets if isinstance(item, dict)]


def render_markdown(report: dict) -> str:
    lines = [
        "# OpsPilot V5 Evaluation Run",
        "",
        f"- Status: `{report['status']}`",
        f"- Run ID: `{report['run_id']}`",
        f"- Git SHA: `{report.get('git_sha') or 'unknown'}`",
        f"- Model: `{report['configuration']['model']}`",
        f"- Decision mode: `{report['configuration']['decision_mode']}`",
        f"- Configured context budget: `"
        f"{report['configuration']['context_budget_characters']}` characters",
        f"- Quantization: `{report['configuration']['quantization'] or 'not reported'}`",
        f"- Ollama reachable before run: `{report['runtime']['ollama']['reachable']}`",
        f"- Host memory: `{report['runtime']['host_memory_bytes'] or 'not observed'}` bytes",
        "",
        "Reports contain case IDs and outcomes only. Sensitive inputs and generated prose "
        "are omitted.",
        "Runner status indicates execution completion. Agent quality status separately evaluates "
        "the frozen gates.",
        "",
    ]
    for run in report["runs"]:
        payload = run["payload"]
        run_mode = run["decision_mode"] or report["configuration"]["decision_mode"]
        run_budget = run.get("context_budget_characters") or report["configuration"][
            "context_budget_characters"
        ]
        lines.extend(
            [
                f"## {run['suite']} ({run_mode}; {run_budget} context characters)",
                "",
            ]
        )
        if payload.get("datasets"):
            lines.extend(
                [
                    "| Dataset | Requests | Selection | P50 ms | P95 ms |",
                    "|---|---:|---:|---:|---:|",
                ]
            )
            for dataset in safe_results(payload):
                latency = dataset.get("decision_latency_ms", {})
                selection = dataset.get("tool_selection_accuracy", {})
                lines.append(
                    f"| {dataset.get('dataset')} | "
                    f"{dataset.get('completed_count')}/{dataset.get('sample_count')} "
                    f"({dataset.get('request_success_rate')}) | "
                    f"{selection.get('success')}/{selection.get('samples')} "
                    f"({selection.get('rate')}) | {latency.get('p50')} | {latency.get('p95')} |"
                )
                failures = [
                    case
                    for case in dataset.get("cases", [])
                    if not case.get("observed", {}).get("selected_correctly", False)
                ]
                if failures:
                    lines.append("")
                    lines.append("Case failures")
                    for case in failures:
                        observed = case.get("observed", {})
                        category = (
                            observed.get("failure_code")
                            or observed.get("error")
                            or observed.get("status")
                        )
                        lines.append(
                            f"- `{case.get('id')}` — `{category or 'wrong tool selection'}`"
                        )
        elif "recall_at_5" in payload:
            lines.extend(
                [
                    f"- Recall@5: `{payload.get('recall_at_5')}`",
                    f"- Hit@5: `{payload.get('hit_at_5')}`",
                    f"- MRR@5: `{payload.get('mrr_at_5')}`",
                    "- Negative queries empty: "
                    f"`{payload.get('negative_queries_empty')}/"
                    f"{payload.get('negative_queries_total')}`",
                    "- Citation correctness: `not measured by retrieval-only evaluation`",
                ]
            )
            failed = [
                case
                for case in payload.get("cases", [])
                if case.get("relevant_document_ids") and not case.get("hit_at_5")
            ]
            if failed:
                lines.extend(["", "Missed relevant cases"])
                lines.extend(f"- `{case.get('id')}`" for case in failed)
        else:
            lines.append(f"- Result: `{payload.get('status', 'BLOCKED')}`")
            if payload.get("error_category"):
                lines.append(f"- Error category: `{payload['error_category']}`")
        lines.extend(
            [
                "",
                f"- Exit code: `{run['exit_code']}`",
                f"- Evaluator runtime: `{run['elapsed_seconds']}` seconds",
                "",
            ]
        )
    lines.extend(
        [
            "## Measurement limits",
            "",
            "- First-case latency approximates cold start only when Ollama was reachable and the "
            "target model was not loaded before the run.",
            "- This report records host RAM and model availability. It does not infer Ollama peak "
            "memory from model size.",
            "- Agent decision evaluation does not perform Spring business writes. Use backend "
            "Testcontainers and the isolated E2E checklist for those gates.",
            "",
        ]
    )
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Run a reproducible OpsPilot Agent or RAG evaluation."
    )
    parser.add_argument("--suite", choices=["agent", "rag", "both"], required=True)
    parser.add_argument("--output-dir", type=Path, default=RESULTS)
    parser.add_argument(
        "--compare-decision-modes",
        action="store_true",
        help=(
            "Run both frozen Agent datasets once with native tools and with JSON Schema output."
        ),
    )
    parser.add_argument(
        "--context-budgets",
        type=int,
        nargs="+",
        choices=range(2_000, 16_001),
        help="Run the Agent datasets at each internal context budget (2,000–16,000 characters).",
    )
    args = parser.parse_args()
    if (args.compare_decision_modes or args.context_budgets) and args.suite != "agent":
        parser.error("decision-mode and context-budget comparisons require --suite agent")
    if args.context_budgets and len(args.context_budgets) > 5:
        parser.error("at most five context budgets may be compared in one run")

    before = ollama_state()
    runs = []
    suites = ["agent", "rag"] if args.suite == "both" else [args.suite]
    for suite in suites:
        script = AGENT_SCRIPT if suite == "agent" else RAG_SCRIPT
        modes = ["native_tools", "json_schema"] if args.compare_decision_modes else [None]
        budgets = args.context_budgets or [None]
        for mode in modes:
            for budget in budgets:
                payload, exit_code, elapsed = run_script(script, mode, budget)
                runs.append(
                    {
                        "suite": suite,
                        "decision_mode": mode,
                        "context_budget_characters": budget,
                        "payload": payload,
                        "exit_code": exit_code,
                        "elapsed_seconds": elapsed,
                    }
                )

    dataset_names = list(DATASETS) if args.suite in {"agent", "both"} else ["corpus.json"]
    report = {
        "schema_version": "opspilot-v5-evaluation/v1",
        "run_id": datetime.now(UTC).strftime("%Y%m%dT%H%M%S%fZ"),
        "created_at": datetime.now(UTC).isoformat(),
        "git_sha": git_sha(),
        "status": "COMPLETED" if runs and all(run["exit_code"] == 0 for run in runs) else "PARTIAL",
        "configuration": {
            "model": os.environ.get("AI_AGENT_MODEL", "qwen3:4b"),
            "quantization": os.environ.get("AI_AGENT_QUANTIZATION"),
            "decision_mode": os.environ.get("AI_AGENT_DECISION_MODE", "native_tools"),
            "context_budget_characters": int(os.environ.get("AI_AGENT_CONTEXT_BUDGET", "12000")),
            "temperature": 0,
            "num_predict": 512,
            "dataset_sha256": {
                name: sha256(DATASETS[name]) for name in dataset_names if DATASETS[name].exists()
            },
        },
        "runtime": {
            "python": platform.python_version(),
            "platform": platform.platform(),
            "host_memory_bytes": host_memory_bytes(),
            "execution_memory_limit_bytes": execution_memory_limit_bytes(),
            "ollama": before,
            "peak_ollama_memory": "NOT_MEASURED_BY_OLLAMA_API",
        },
        "runs": runs,
    }

    output_dir = args.output_dir.expanduser().resolve()
    output_dir.mkdir(parents=True, exist_ok=True)
    filename = f"v5-{args.suite}-{report['run_id']}-{(report['git_sha'] or 'unknown')[:8]}"
    (output_dir / f"{filename}.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    (output_dir / f"{filename}.md").write_text(render_markdown(report), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report["status"] == "COMPLETED" else 1


if __name__ == "__main__":
    raise SystemExit(main())
