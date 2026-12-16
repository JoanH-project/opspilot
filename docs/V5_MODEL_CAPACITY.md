# V5 Model Capacity Record

## Hardware and current runtime

The documented host is an Apple M1 MacBook Air with 8 GB unified memory. Docker Desktop Engine 29.7.2 reports a 4,106,604,544-byte VM, approximately 3.83 GiB. Its Docker API minimum is 1.40; local Testcontainers verification must use `mvn clean verify -Dapi.version=1.44`. CI retains its existing Ubuntu-compatible API configuration.

Read-only Docker statistics on 2026-12-15 showed the existing V3/V4 containers using approximately 2.7 GiB of the 3.83 GiB Docker VM. The largest service was `opspilot-v4-e2e-ai` at 1.014 GiB. Existing V3 Ollama used 31 MiB and reported no loaded model. The host's native `localhost:11434` endpoint was unavailable. No model was downloaded, loaded, or invoked for V5.

The current Docker VM/container snapshot was:

| Existing service | Observed memory |
|---|---:|
| V4 E2E AI Service | 1.014 GiB |
| V4 E2E Qdrant | 261.2 MiB |
| V4 E2E MySQL | 517.8 MiB of 850 MiB limit |
| V4 E2E Redis | 8.1 MiB |
| V4 Agent AI | 43.1 MiB |
| V3 backend | 455.2 MiB |
| V3 AI Service | 73.9 MiB |
| V3 Ollama, no model loaded | 31.0 MiB |
| V3 Redis | 2.8 MiB |
| V3 Qdrant | 128.7 MiB |
| V3 MySQL | 108.1 MiB |
| Existing local MySQL | 114.7 MiB |

This is a live usage sample, not a peak. It was collected without stopping, restarting, pruning, or changing any of these services or volumes.

## Preserved real-model findings

V5 preserves the V4 real-model reports and acceptance thresholds. The earlier local results were:

| Model / path | Original set | Generalization set | Assessment |
|---|---:|---:|---|
| Qwen2.5 1.5B via FastAPI | 15/24 correct; 18/24 HTTP success | 19/24 correct; 21/24 HTTP success | Misses both quality gates and request-success gate |
| Qwen3 1.7B Q4 | 18/24 correct | 15/24 correct | Misses both selection gates |
| Qwen3 1.7B Q8 | 6/13 observed correct; 394.44 s P95 | Not run | Stopped for latency/capacity |
| Qwen3 4B | Not rerun | Not run | Not accepted on this host |

The isolated V4 AI container was previously OOM-killed during inference. This establishes a capacity failure, not an accuracy result. Current container inspection shows no recent restart or OOM flag, but that does not overturn the recorded prior inference failure.

## V5 model runs

V5 did not run another 48-case model benchmark or compare native and JSON Schema modes against a real model. There is no currently loaded local model, the Docker VM is already using about 2.7 GiB, and the V4 AI container itself is already using about 1 GiB. Repeating inference would have poor value and could harm the already-running local stack. The new comparison harness is available for a later isolated runtime with measured headroom.

Therefore V5 has no new cold/warm latency, P50/P95, model RSS peak, or format-quality result. The unified evaluator can record model-load state and first/subsequent decision latency. Ollama's API does not report process peak RSS; capture it with a controlled OS/container sampler during a qualified run. Do not infer peak memory from the model tag or file size.

## Qualification environment recommendation

Use a no-cost local machine with at least 16 GB physical memory for the next qualification attempt, with at least 8 GB available to the model runtime after OS and application processes. Keep database/vector services in a separately measured budget. This is a test-environment recommendation, not proof that a specific model will pass. The candidate still needs the complete unchanged 48-case evaluation, both decision modes, process memory sampling, and the end-to-end authorization/confirmation security suite before any switch is enabled.

`APP_AGENT_ENABLED=false` remains the default. V3 Knowledge search and answer-model behavior remain independent. Do not pull or load the unqualified Qwen3 4B model on the current 8 GB machine.
