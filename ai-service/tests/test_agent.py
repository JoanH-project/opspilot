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
    assert "you cannot confirm or execute a write" in request["messages"][0]["content"]
    assert "Current date:" in request["messages"][0]["content"]
    assert request["options"]["temperature"] == 0
    tools = {tool["function"]["name"]: tool["function"]["parameters"] for tool in request["tools"]}
    assert "projectId" not in tools["create_task"]["properties"]
    assert {"dueDateFrom", "dueDateTo"} <= tools["query_tasks"]["properties"].keys()
    assert "query" not in tools["search_members"]["required"]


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
    assert response.headers["X-Opspilot-Error-Code"] == "MALFORMED_TOOL_DECISION"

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
    assert response.headers["X-Opspilot-Error-Code"] == "INVALID_TOOL_ARGUMENTS"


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
    assistant_call = http.calls[0][1]["messages"][2]["tool_calls"][0]
    assert assistant_call == {
        "type": "function",
        "function": {"name": "search_documents", "arguments": {"query": "runbook"}},
    }
    assert "id" not in assistant_call


def test_agent_decide_parses_json_arguments_and_multiple_native_calls():
    http = FakeAgentHttp(
        {
            "message": {
                "content": "",
                "tool_calls": [
                    {
                        "id": "call-documents",
                        "type": "function",
                        "function": {
                            "name": "search_documents",
                            "arguments": '{"query":"restore runbook"}',
                        },
                    },
                    {
                        "type": "function",
                        "function": {
                            "name": "query_tasks",
                            "arguments": {"status": "IN_PROGRESS", "limit": 5},
                        },
                    },
                ],
            }
        }
    )
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "Check the runbook and current work"}]},
    )

    assert response.status_code == 200
    calls = response.json()["tool_calls"]
    assert [call["name"] for call in calls] == ["search_documents", "query_tasks"]
    assert calls[0]["arguments"] == {"query": "restore runbook"}
    assert calls[1]["arguments"] == {"status": "IN_PROGRESS", "limit": 5}
    assert calls[0]["id"] == "call-documents"
    assert calls[1]["id"].startswith("call_")


def test_agent_decide_supports_member_listing_and_inclusive_due_date_ranges():
    http = FakeAgentHttp(
        {
            "message": {
                "content": "",
                "tool_calls": [
                    {"function": {"name": "search_members", "arguments": {}}},
                    {
                        "function": {
                            "name": "query_tasks",
                            "arguments": {
                                "dueDateFrom": "2026-12-14",
                                "dueDateTo": "2026-12-20",
                            },
                        }
                    },
                ],
            }
        }
    )
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "List members and next week's due work"}]},
    )

    assert response.status_code == 200
    calls = response.json()["tool_calls"]
    assert calls[0]["arguments"] == {}
    assert calls[1]["arguments"] == {"dueDateFrom": "2026-12-14", "dueDateTo": "2026-12-20"}


def test_agent_decide_rejects_conflicting_or_out_of_order_date_bounds():
    http = FakeAgentHttp({
        "message": {
            "content": "",
            "tool_calls": [{
                "function": {
                    "name": "query_tasks",
                    "arguments": {"dueDateFrom": "2026-12-21", "dueDateTo": "2026-12-20"},
                }
            }],
        }
    })
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={"messages": [{"role": "user", "content": "Find next week's due work"}]},
    )

    assert response.status_code == 502


def test_agent_decide_validates_arguments_in_untrusted_tool_history():
    client = TestClient(
        create_app(settings=Settings(internal_token=TOKEN), agent_http=FakeAgentHttp({}))
    )

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={
            "messages": [
                {"role": "user", "content": "Search documents"},
                {
                    "role": "assistant",
                    "content": "",
                    "tool_calls": [{
                        "id": "call-1",
                        "type": "function",
                        "function": {
                            "name": "query_tasks",
                            "arguments": {"projectId": 4},
                        },
                    }],
                },
                {"role": "tool", "tool_name": "query_tasks", "content": "{}"},
            ]
        },
    )

    assert response.status_code == 422


def test_agent_decide_rejects_null_arguments_and_malformed_tool_call_shape():
    http = FakeAgentHttp({})
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))
    for tool_calls in (
        [{"id": "call-null", "function": {"name": "query_tasks", "arguments": None}}],
        [{"type": "shell", "function": {"name": "query_tasks", "arguments": {}}}],
        "not-a-list",
    ):
        # Replace the fake model payload between cases without using an LLM stub as an
        # application substitute: this only tests the Ollama wire protocol parser.
        http.payload = {"message": {"content": "", "tool_calls": tool_calls}}
        response = client.post(
            "/internal/v1/agent/decide",
            headers={"X-Opspilot-Service-Token": TOKEN},
            json={"messages": [{"role": "user", "content": "Check tasks"}]},
        )
        assert response.status_code == 502


def test_agent_decide_accepts_missing_null_and_empty_tool_calls_as_final():
    http = FakeAgentHttp({"message": {"content": "There are no matching tasks."}})
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))
    for tool_calls in (None, []):
        http.payload = {
            "message": {"content": "There are no matching tasks.", "tool_calls": tool_calls}
        }
        response = client.post(
            "/internal/v1/agent/decide",
            headers={"X-Opspilot-Service-Token": TOKEN},
            json={"messages": [{"role": "user", "content": "Check tasks"}]},
        )
        assert response.status_code == 200
        assert response.json()["status"] == "FINAL"
        assert response.json()["tool_calls"] is None


def test_agent_decide_rejects_unmatched_tool_results_before_calling_ollama():
    http = FakeAgentHttp({"message": {"content": ""}})
    client = TestClient(create_app(settings=Settings(internal_token=TOKEN), agent_http=http))

    response = client.post(
        "/internal/v1/agent/decide",
        headers={"X-Opspilot-Service-Token": TOKEN},
        json={
            "messages": [
                {"role": "user", "content": "Summarize this"},
                {"role": "tool", "tool_name": "search_documents", "content": "{}"},
            ]
        },
    )

    assert response.status_code == 422
    assert response.headers["X-Opspilot-Error-Code"] == "INVALID_INTERNAL_REQUEST"
    assert not http.calls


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
