"""Compare live /triage responses and structured MCP logs with the evaluation cases."""

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
from statistics import median
import sys
from time import monotonic, sleep
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4


def post_ticket(url, ticket):
    request = Request(url, data=json.dumps(ticket).encode("utf-8"),
                      headers={"Content-Type": "application/json"}, method="POST")
    started = monotonic()
    try:
        try:
            response = urlopen(request, timeout=55)
        except HTTPError as error:
            response = error
        with response:
            status = response.status
            trace_header = response.headers.get("X-Trace-Id")
            body = json.load(response)
        if not isinstance(body, dict):
            raise ValueError("Expected a JSON object in the response")
        return status, trace_header, body, round((monotonic() - started) * 1000)
    except (OSError, ValueError) as error:
        raise RuntimeError(f"Could not read the triage response: {error}") from error


def trace_events(log, trace_id):
    deadline = monotonic() + 3
    calls = []
    while monotonic() < deadline:
        start = log.tell()
        line = log.readline()
        if not line.endswith("\n"):
            log.seek(start)
            sleep(0.05)
            continue
        try:
            entry = json.loads(line)
        except ValueError:
            continue
        if not isinstance(entry, dict) or entry.get("traceId") != trace_id:
            continue
        if entry.get("event") == "mcp_tool_call":
            calls.append(entry)
        elif entry.get("event") == "triage_completed":
            return calls, entry
    return calls, None


def run_case(case, ticket_id, url, log):
    expected = case["expected"]
    result = {"id": case["id"], "expected": expected, "errors": []}
    errors = result["errors"]
    started = monotonic()
    try:
        status, trace_header, body, duration = post_ticket(
            url, {"ticketId": ticket_id, "message": case["message"]})
    except RuntimeError as error:
        result["durationMs"] = round((monotonic() - started) * 1000)
        errors.append(str(error))
        return result

    actual = {field: body.get(field) for field in ("orderId", "category", "nextAction")}
    result.update(httpStatus=status, traceId=trace_header, durationMs=duration, actual=actual)
    if status != 200:
        errors.append(f"Expected HTTP 200, got {status} ({body.get('code')})")
    if body.get("ticketId") != ticket_id:
        errors.append("Response ticketId does not match the request")
    if not trace_header or body.get("traceId") != trace_header:
        errors.append("Response traceId does not match X-Trace-Id")

    calls, completed = trace_events(log, trace_header) if trace_header else ([], None)
    actual["toolCalls"] = [call.get("tool") for call in calls]
    for field, value in expected.items():
        if (field != "toolCalls" and field not in body) or actual.get(field) != value:
            errors.append(f"{field}: expected {value!r}, got {actual.get(field)!r}")
    if any(call.get("ticketId") != ticket_id or call.get("result") not in ("SUCCESS", "NOT_FOUND")
           for call in calls):
        errors.append("An MCP call failed or was logged under a different ticketId")
    if completed is None:
        errors.append("No triage_completed event for this traceId")
    elif (completed.get("toolCalls"), completed.get("status"), completed.get("category"),
          completed.get("ticketId")) != (len(calls), status, actual["category"], ticket_id):
        errors.append("triage_completed disagrees with the response or MCP call log")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api-url", default="http://127.0.0.1:8080/triage")
    parser.add_argument("--log-file", type=Path, required=True, help="Live triage-api structured console log.")
    parser.add_argument("--model", default="qwen3:4b", help="Ollama tag configured on triage-api.")
    parser.add_argument("--report", type=Path, help="Write the results as JSON, including failures.")
    args = parser.parse_args()

    here = Path(__file__).resolve().parent
    cases = json.loads((here / "tickets.json").read_text(encoding="utf-8"))
    clock = json.loads((here.parent / "docs/triage/scenarios.json").read_text(encoding="utf-8"))["clock"]
    started_at = datetime.now(timezone.utc).isoformat(timespec="seconds")
    print(f"Model: {args.model}. Required fixture clock: {clock['instant']} ({clock['zoneId']}).", flush=True)
    run_id = uuid4().hex[:8]
    results = []
    try:
        with args.log_file.open(encoding="utf-8") as log:
            log.seek(0, 2)
            for case in cases:
                result = run_case(case, f"EVAL-{run_id}-{case['id']}", args.api_url, log)
                results.append(result)
                outcome = "FAIL" if result["errors"] else "PASS"
                print(f"{outcome} {case['id']}: {result['durationMs']} ms", flush=True)
                for error in result["errors"]:
                    print(f"  {error}", flush=True)
    except OSError as error:
        parser.exit(2, f"Could not read the structured log: {error}\n")

    passed = sum(not result["errors"] for result in results)
    durations = [result["durationMs"] for result in results]
    summary = {"total": len(results), "passed": passed, "failed": len(results) - passed,
               "medianMs": median(durations), "maxMs": max(durations)}
    print(f"{passed}/{summary['total']} passed. Median {summary['medianMs']:g} ms, max {summary['maxMs']} ms.")
    if args.report:
        report = {"startedAt": started_at, "model": args.model, "fixtureClock": clock,
                  "summary": summary, "cases": results}
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return 1 if summary["failed"] else 0


if __name__ == "__main__":
    sys.exit(main())
