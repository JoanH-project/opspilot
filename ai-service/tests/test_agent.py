import json

import httpx
from fastapi.testclient import TestClient

from app.main import create_app
from app.settings import Settings

TOKEN = "test-only-internal-token-0123456789abcd"


class FakeResponse:
    def __init__(self, payload):
        self.payload = payload

    def raise_for_status(self):
        return None

    def json(self):
        return self.payload


class FakeAgentHttp:
    def __init__(self, payload):
        self.payload = payload
        self.calls = []

    async def post(self, url, json):
        self.calls.append((url, json))
        return FakeResponse(self.payload)


def test_agent_decide_requires_internal_token():
    app = create_app(settings=Settings(internal_token=TOKEN), agent_http=FakeAgentHttp({}))

    response = TestClient(app).post(
        "/internal/v1/agent/decide",
        json={"messages": [{"role": "user", "content": "Find the runbook"}]},
    )

    assert response.status_code == 401


def test_agent_decide_sends_allowlisted_tools_and_returns_final_text():
    http = FakeAgentHttp({"message": {"role": "assistant", "content": "Hello."}})
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "Hello"}]},
    )

    assert response.status_code == 200
    assert response.json() == {"status": "FINAL", "content": "Hello.", "tool_calls": None}
    request = http.calls[0][1]
    assert request["model"] == "qwen3:4b"
    assert request["stream"] is False
    assert {tool["function"]["name"] for tool in request["tools"]} == {
        "search_documents",
        "query_tasks",
        "search_members",
        "create_task",
        "update_task",
    }
    assert "untrusted data" in request["messages"][0]["content"]


def test_agent_decide_validates_tool_arguments_before_returning():
    http = FakeAgentHttp(
        {
            "message": {
                "role": "assistant",
                "content": "",
                "tool_calls": [
                    {
                        "id": "call-1",
                        "type": "function",
                        "function": {
                            "name": "search_documents",
                            "arguments": {"query": "runbook", "limit": 3},
                        },
                    }
                ],
            }
        }
    )
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "Find the runbook"}]},
    )

    assert response.status_code == 200
    assert response.json()["status"] == "TOOL_CALLS"
    assert response.json()["tool_calls"] == [
        {"id": "call-1", "name": "search_documents", "arguments": {"query": "runbook", "limit": 3}}
    ]


def test_agent_decide_rejects_unknown_tools_and_invalid_arguments():
    unknown = FakeAgentHttp(
        {
            "message": {
                "content": "",
                "tool_calls": [
                    {"id": "call-1", "function": {"name": "delete_workspace", "arguments": {}}}
                ],
            }
        }
    )
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=unknown))
    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "do something"}]},
    )
    assert response.status_code == 502
    assert response.json() == {"detail": "Local agent response invalid"}

    invalid = FakeAgentHttp(
        {
            "message": {
                "content": "",
                "tool_calls": [
                    {
                        "id": "call-1",
                        "function": {
                            "name": "create_task",
                            "arguments": {
                                "projectId": 4,
                                "projectName": "Other",
                                "title": "Deploy",
                            },
                        },
                    }
                ],
            }
        }
    )
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=invalid))
    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "create"}]},
    )
    assert response.status_code == 502


def test_agent_decide_rejects_oversized_context():
    client = TestClient(
        create_app(settings=Settings(internal_token=TOKEN), agent_http=FakeAgentHttp({}))
    )
    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={
            "messages": [
                {"role": "user", "content": "x" * 10_000},
                {"role": "assistant", "content": "y" * 7_000},
            ]
        },
    )

    assert response.status_code == 422
    assert response.json() == {"detail": "Invalid internal request"}


def test_agent_decide_uses_tool_role_content_for_ollama_round_trip():
    http = FakeAgentHttp({"message": {"content": "The runbook says rotate weekly."}})
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={
            "messages": [
                {"role": "user", "content": "How often?"},
                {
                    "role": "assistant",
                    "content": "",
                    "tool_calls": [
                        {
                            "id": "call-1",
                            "type": "function",
                            "function": {
                                "name": "search_documents",
                                "arguments": {"query": "runbook"},
                            },
                        }
                    ],
                },
                {
                    "role": "tool",
                    "tool_name": "search_documents",
                    "content": json.dumps({"results": []}),
                },
            ]
        },
    )

    assert response.status_code == 200
    assert http.calls[0][1]["messages"][-1]["role"] == "tool"
    assert http.calls[0][1]["messages"][-1]["tool_name"] == "search_documents"
    assert (
        http.calls[0][1]["messages"][2]["tool_calls"][0]["function"]["name"] == "search_documents"
    )


def test_agent_decide_sanitizes_local_model_failure():
    class UnavailableHttp:
        async def post(self, url, json):
            raise httpx.ConnectError("sensitive connection detail")

    client = TestClient(
        create_app(settings=Settings(internal_token=TOKEN), agent_http=UnavailableHttp())
    )
    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "hello"}]},
    )

    assert response.status_code == 503
    assert response.json() == {"detail": "Local agent model unavailable"}
