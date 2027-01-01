"""A pretend OpenAI-compatible server for the app journeys. Listens on this computer only and keeps nothing.

    python .maestro/fake_provider.py [port]

The last message decides the reply:
  "slow"   many words, one at a time, so a journey can stop or rotate in the middle
  "fail"   an HTTP 500
  pictures any message with pictures is answered after two seconds
  else     "Echo:" and the message, then how many pictures came with it
GET /count returns how many chat requests arrived, and for each message how often it was sent.
"""
import json
import sys
import threading
import time
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MODEL = "orbit-test-model"
SLOW_WORDS = 240
sent = Counter()
lock = threading.Lock()


def last_message(body):
    """The text of the last user message and the number of pictures in it."""
    for message in reversed(body.get("messages", [])):
        if message.get("role") != "user":
            continue
        content = message.get("content", "")
        if isinstance(content, str):
            return content, 0
        text = " ".join(part.get("text", "") for part in content if part.get("type") == "text")
        return text, sum(part.get("type") == "image_url" for part in content)
    return "", 0


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def send_json(self, value, status=200):
        data = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path = self.path.split("?")[0].rstrip("/")
        if path.endswith("/models"):
            self.send_json({"object": "list", "data": [{"id": MODEL, "object": "model", "owned_by": "test"}]})
        elif path == "/count":
            with lock:
                self.send_json({"total": sum(sent.values()), "messages": dict(sent)})
        else:
            self.send_json({"error": {"message": "Not found"}}, 404)

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        if not self.path.split("?")[0].endswith("/chat/completions"):
            self.send_json({"error": {"message": "Not found"}}, 404)
            return
        text, pictures = last_message(body)
        with lock:
            sent[text] += 1
        lowered = text.lower()
        if "fail" in lowered:
            self.send_json({"error": {"message": "The test server failed on purpose."}}, 500)
            return
        if pictures:
            time.sleep(2)
        if "slow" in lowered:
            words, pause = [f"word{n} " for n in range(1, SLOW_WORDS + 1)] + ["finished."], 0.25
        else:
            words, pause = ["Echo: ", text[:200], f" ({pictures} pictures)"], 0.02
        if not body.get("stream"):
            self.send_json({"id": "1", "object": "chat.completion", "model": MODEL, "choices": [
                {"index": 0, "message": {"role": "assistant", "content": "".join(words)}, "finish_reason": "stop"}]})
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        try:
            for word in words:
                self.event({"content": word}, None)
                time.sleep(pause)
            self.event({}, "stop")
            self.wfile.write(b"data: [DONE]\n\n")
        except OSError:
            pass  # The app stopped the reply.
        self.close_connection = True

    def event(self, delta, finish):
        chunk = {"id": "1", "object": "chat.completion.chunk", "model": MODEL,
                 "choices": [{"index": 0, "delta": delta, "finish_reason": finish}]}
        self.wfile.write(f"data: {json.dumps(chunk)}\n\n".encode())
        self.wfile.flush()

    def log_message(self, form, *args):
        print(form % args, flush=True)


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 18790
    print(f"Pretend provider on http://127.0.0.1:{port}/v1", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
