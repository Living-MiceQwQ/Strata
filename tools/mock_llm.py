"""A tiny OpenAI-compatible chat endpoint for deterministic inner-brain tests.

Numen's built-in brain speaks the Chat Completions stream protocol. This server answers
every request with one short assistant message so a run can start and finish without a
real model or a real API key. It logs every request to stdout, which is how the
verification proves the inner brain was driving the companion.

Usage: python tools/mock_llm.py [port]
"""

from __future__ import annotations

import json
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_POST(self) -> None:  # noqa: N802 - BaseHTTPRequestHandler API
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length) if length else b""
        prompt = ""
        try:
            payload = json.loads(raw)
            messages = payload.get("messages", [])
            if messages:
                prompt = str(messages[-1].get("content", ""))[:160]
        except Exception:
            payload = {}

        print(f"[mock-llm] {self.path} stream={payload.get('stream')} last={prompt!r}", flush=True)

        completion = {
            "id": "chatcmpl-strata-mock",
            "object": "chat.completion.chunk",
            "created": int(time.time()),
            "model": payload.get("model", "mock"),
            "choices": [
                {
                    "index": 0,
                    "delta": {"role": "assistant", "content": "好的，我在这里。"},
                    "finish_reason": None,
                }
            ],
        }
        final = {
            "id": "chatcmpl-strata-mock",
            "object": "chat.completion.chunk",
            "created": int(time.time()),
            "model": payload.get("model", "mock"),
            "choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}],
            "usage": {"prompt_tokens": 10, "completion_tokens": 5, "total_tokens": 15},
        }

        if payload.get("stream"):
            body = (
                "data: " + json.dumps(completion, ensure_ascii=False) + "\n\n"
                "data: " + json.dumps(final, ensure_ascii=False) + "\n\n"
                "data: [DONE]\n\n"
            )
            content_type = "text/event-stream"
        else:
            body = json.dumps(
                {
                    "id": "chatcmpl-strata-mock",
                    "object": "chat.completion",
                    "created": int(time.time()),
                    "model": payload.get("model", "mock"),
                    "choices": [
                        {
                            "index": 0,
                            "message": {"role": "assistant", "content": "好的，我在这里。"},
                            "finish_reason": "stop",
                        }
                    ],
                    "usage": {"prompt_tokens": 10, "completion_tokens": 5, "total_tokens": 15},
                },
                ensure_ascii=False,
            )
            content_type = "application/json"

        encoded = body.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(encoded)))
        self.end_headers()
        self.wfile.write(encoded)

    def log_message(self, fmt: str, *args) -> None:
        sys.stderr.write("[mock-llm] " + fmt % args + "\n")


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8899
    print(f"[mock-llm] listening on http://127.0.0.1:{port}/v1", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
