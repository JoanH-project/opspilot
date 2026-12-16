from scripts.run_evaluation import render_markdown


def test_evaluation_markdown_lists_case_failures_without_prompt_text():
    report = {
        "status": "PARTIAL",
        "run_id": "20261215T120000Z",
        "git_sha": "abc123",
        "configuration": {
            "model": "local-qwen",
            "decision_mode": "native_tools",
            "context_budget_characters": 12000,
            "quantization": None,
        },
        "runtime": {
            "ollama": {"reachable": True},
            "host_memory_bytes": 8_000_000_000,
        },
        "runs": [
            {
                "suite": "agent",
                "decision_mode": None,
                "exit_code": 1,
                "elapsed_seconds": 4.2,
                "payload": {
                    "datasets": [
                        {
                            "dataset": "agent_holdout.json",
                            "completed_count": 20,
                            "sample_count": 24,
                            "request_success_rate": 0.8333,
                            "tool_selection_accuracy": {
                                "success": 15,
                                "samples": 24,
                                "rate": 0.625,
                            },
                            "decision_latency_ms": {"p50": 100, "p95": 500},
                            "cases": [
                                {
                                    "id": "case-7",
                                    "expected": {"required_tools": ["query_tasks"]},
                                    "observed": {"failure_code": "OLLAMA_TIMEOUT"},
                                }
                            ],
                        }
                    ]
                },
            }
        ],
    }

    markdown = render_markdown(report)

    assert "agent_holdout.json" in markdown
    assert "case-7" in markdown
    assert "OLLAMA_TIMEOUT" in markdown
    assert "Reports contain case IDs and outcomes only" in markdown
    assert "Sensitive inputs and generated prose are omitted" in markdown
    assert "Runner status indicates execution completion" in markdown
    assert "System prompt contents" not in markdown
