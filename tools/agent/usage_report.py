"""Per-PR token use, read from Claude Code's local session transcripts (CLAUDE.md §8).

    python3 -I tools/agent/usage_report.py [--pr E4d] [--since 2026-12-08] [--match <repo name>]
                                           [--projects ~/.claude/projects]

One row per `/orchestrate-pr` session (labelled by its argument, e.g. `E4d`; any other session is
`other`), then totals per day and per model. Columns:

- **total**, **orch**, **agents**: tokens sent to the model (input plus cache writes plus cache reads), for
  the whole PR, the orchestrating session, and its sub-agents. This is what every call re-sends, so it is
  the number the usage budget cares about. Cached reads are cheaper but still count.
- **n**, **turns**, **agent peak**: how many sub-agents ran, their model calls, and the largest context any
  of them reached. **orch peak**: the same for the orchestrating session.
- **polls**: `sleep`/`tail log` waits (should be 0); **runner**, **mut**: `runner.py` and `runner.py mutate`
  calls; **model**: the model that carried most of the PR's tokens.

Claude Code writes one transcript line per content block, each repeating the message's usage, so a message
is counted once by its id. Only numbers, dates, model names and a validated PR id are printed: never
message text. Transcripts are read only. Python 3.9 standard library.
"""
import argparse
import collections
import json
import re
import subprocess
from pathlib import Path
from typing import Dict, List, Optional

LABEL = re.compile(r"<command-args>\s*([A-Za-z0-9._-]{1,20})\s*</command-args>")
"""A plain PR id only; anything else (spaces, punctuation, long text) makes the session `other`."""

POLL = re.compile(r"(?:^|[\s;&|(])sleep\s+(?:[5-9]|\d\d+)|tail\s[^|;&]*\.log")


class Usage:
    """Token use of one transcript file, each assistant message counted once."""

    def __init__(self) -> None:
        self.tokens = 0
        self.turns = 0
        self.peak = 0
        self.polls = 0
        self.runner = 0
        self.mutations = 0
        self.by_model: Dict[str, int] = collections.Counter()
        self.by_day: Dict[str, int] = collections.Counter()
        self.first_day = ""


def read_usage(path: Path) -> "tuple[Usage, Optional[str]]":
    """The usage in one transcript, and the `/orchestrate-pr` label of its first user message (if any)."""
    usage, label, seen_user, seen_ids = Usage(), None, False, set()
    for line in path.open(errors="replace"):
        try:
            entry = json.loads(line)
        except ValueError:
            continue
        if not isinstance(entry, dict):
            continue
        message = entry.get("message") if isinstance(entry.get("message"), dict) else {}
        if entry.get("type") == "user" and not seen_user:
            seen_user = True
            content = message.get("content")
            text = content if isinstance(content, str) else json.dumps(content)
            match = LABEL.search(text or "")
            label = match.group(1) if match else None
        if entry.get("type") != "assistant":
            continue
        for block in message.get("content") or []:
            if isinstance(block, dict) and block.get("type") == "tool_use":
                command = str((block.get("input") or {}).get("command", ""))
                usage.polls += 1 if POLL.search(command) else 0
                usage.runner += 1 if "runner.py" in command else 0
                usage.mutations += 1 if "runner.py mutate" in command else 0
        message_id = message.get("id")
        if message_id in seen_ids:
            continue
        if message_id:
            seen_ids.add(message_id)
        counts = message.get("usage") or {}
        sent = sum(int(counts.get(k) or 0) for k in
                   ("input_tokens", "cache_creation_input_tokens", "cache_read_input_tokens"))
        model = str(message.get("model") or "?").replace("claude-", "")
        day = str(entry.get("timestamp", ""))[:10]
        usage.tokens += sent
        usage.turns += 1
        usage.peak = max(usage.peak, sent)
        if model != "<synthetic>":
            usage.by_model[model] += sent
        usage.by_day[day] += sent
        usage.first_day = usage.first_day or day
    return usage, label


def default_match() -> str:
    """The main checkout's folder name, so worktrees of the same repository are included."""
    try:
        common = subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
                                capture_output=True, text=True, check=True).stdout.strip()
        return Path(common).parent.name
    except (subprocess.CalledProcessError, OSError):
        return Path.cwd().name


def _millions(tokens: int) -> str:
    return "{:.2f}M".format(tokens / 1e6)


def main(argv: List[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--projects", default=str(Path.home() / ".claude" / "projects"))
    parser.add_argument("--match", default=None, help="only project folders whose name contains this")
    parser.add_argument("--pr", default=None, help="only this /orchestrate-pr argument")
    parser.add_argument("--since", default="", help="only sessions that started on or after YYYY-MM-DD")
    args = parser.parse_args(argv)
    match = args.match or default_match()
    projects = Path(args.projects).expanduser()
    sessions = sorted(p for folder in (projects.iterdir() if projects.is_dir() else [])
                      if folder.is_dir() and match in folder.name for p in folder.glob("*.jsonl"))
    if not sessions:
        print("no transcripts for '{}' under {}".format(match, projects))
        return 2
    rows, days, models = [], collections.Counter(), collections.Counter()
    for session in sessions:
        orchestrator, label = read_usage(session)
        agents = [read_usage(p)[0] for p in sorted(session.with_suffix("").glob("subagents/*.jsonl"))]
        if orchestrator.first_day < args.since or (args.pr and label != args.pr):
            continue
        everything = [orchestrator] + agents
        for usage in everything:
            days.update(usage.by_day)
            models.update(usage.by_model)
        pr_models = collections.Counter()
        for usage in everything:
            pr_models.update(usage.by_model)
        rows.append((orchestrator.first_day, label or "other", [
            label or "other",
            _millions(sum(u.tokens for u in everything)),
            _millions(orchestrator.tokens),
            _millions(sum(u.tokens for u in agents)),
            str(len(agents)),
            str(sum(u.turns for u in agents)),
            "{}k".format(max([u.peak for u in agents] + [0]) // 1000),
            "{}k".format(orchestrator.peak // 1000),
            str(sum(u.polls for u in everything)),
            str(sum(u.runner for u in everything)),
            str(sum(u.mutations for u in everything)),
            pr_models.most_common(1)[0][0] if pr_models else "-",
        ]))
    header = ["pr", "total", "orch", "agents", "n", "turns", "agent peak", "orch peak", "polls", "runner", "mut",
              "model"]
    widths = [max(len(h), *(len(r[2][i]) for r in rows)) if rows else len(h) for i, h in enumerate(header)]
    print("  ".join(h.ljust(w) for h, w in zip(header, widths)))
    for _, _, cells in sorted(rows):
        print("  ".join(c.ljust(w) for c, w in zip(cells, widths)))
    print("\nper day:")
    for day in sorted(d for d in days if d):
        print("  {}  {}".format(day, _millions(days[day])))
    print("per model:")
    for model, tokens in models.most_common():
        print("  {}  {}".format(model, _millions(tokens)))
    return 0


if __name__ == "__main__":
    import sys

    sys.exit(main(sys.argv[1:]))
