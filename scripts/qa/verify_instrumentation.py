"""Validate one raw AndroidJUnitRunner invocation, including method identity."""
import os
from pathlib import Path
import re
import sys


def result(requested, text, returncode=0):
    if returncode or re.search(r"INSTRUMENTATION_(?:FAILED|ABORTED)|Process (?:crashed|died)|shortMsg=|FAILURES!!!", text, re.I):
        return "abnormal exit"
    counts = re.findall(r"^OK \((\d+) tests?\)\s*$", text, re.M)
    if counts == ["0"]:
        return "zero tests"
    if len(counts) > 1 or (counts and int(counts[0]) > 1):
        return "duplicate tests"
    if counts != ["1"] or re.findall(r"^INSTRUMENTATION_CODE: (-?\d+)\s*$", text, re.M) != ["-1"]:
        return "missing or invalid final result"
    events = []
    current = {}
    for line in text.splitlines():
        field = re.fullmatch(r"INSTRUMENTATION_STATUS: (class|test)=(.*)", line)
        if field:
            current[field[1]] = field[2]
        if line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            code = line.split(": ")[1].strip()
            if code in ("-3", "-4"):
                return "skipped or assumption failed"
            if code not in ("1", "0"):
                return "instrumentation failure"
            if not all(key in current for key in ("class", "test")):
                return "missing method"
            if current["class"] + "#" + current["test"] != requested:
                return "wrong method"
            events.append(code)
            current = {}
    if len(events) > 2:
        return "duplicate tests"
    return "pass" if events == ["1", "0"] else "missing method"


if __name__ == "__main__":
    name, log, status = sys.argv[1:]
    outcome = result(name, Path(log).read_text(encoding="utf-8", errors="replace"), int(status))
    message = f"- `{name}` — {outcome}"
    print(message)
    for path in (Path(log).parent / "results.md", os.environ.get("GITHUB_STEP_SUMMARY")):
        if path:
            with open(path, "a", encoding="utf-8") as output:
                print(message, file=output)
    sys.exit(0 if outcome == "pass" else 1)
