from __future__ import annotations

from contextvars import ContextVar
from functools import lru_cache

from opentelemetry import propagate, trace
from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.instrumentation.httpx import HTTPXClientInstrumentor
from opentelemetry.sdk.resources import Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor
from opentelemetry.trace.propagation.tracecontext import TraceContextTextMapPropagator

request_id_context: ContextVar[str] = ContextVar("request_id", default="")


@lru_cache(maxsize=1)
def tracer_provider(endpoint: str | None) -> TracerProvider:
    provider = TracerProvider(resource=Resource.create({"service.name": "opspilot-ai-service"}))
    if endpoint:
        exporter = OTLPSpanExporter(endpoint=endpoint, timeout=2)
        provider.add_span_processor(
            BatchSpanProcessor(
                exporter,
                max_queue_size=256,
                max_export_batch_size=32,
                schedule_delay_millis=1000,
                export_timeout_millis=2000,
            )
        )
    trace.set_tracer_provider(provider)
    propagate.set_global_textmap(TraceContextTextMapPropagator())
    HTTPXClientInstrumentor().instrument(tracer_provider=provider)
    return provider


def instrument_app(app, endpoint: str | None) -> None:
    FastAPIInstrumentor.instrument_app(app, tracer_provider=tracer_provider(endpoint))
