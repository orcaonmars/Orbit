"""Check the debug monitor's isolated log stream. No user payload is printed."""
import sys
from pathlib import Path


def check(lines):
    ready = False
    for line in lines:
        message = line.strip()
        if message.startswith("leak:"):
            raise ValueError("Debug device run reported a VM leak")
        if message == "ready":
            ready = True
    if not ready:
        raise ValueError("Debug VM monitor did not report readiness")


if __name__ == "__main__":
    with Path(sys.argv[1]).open(encoding="utf-8", errors="replace") as source:
        check(source)
