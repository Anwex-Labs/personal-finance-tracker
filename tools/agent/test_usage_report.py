"""Tests for usage_report.py: per-PR token use read from Claude Code session transcripts."""
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import usage_report  # noqa: E402


def assistant(msg_id, context, model="claude-sonnet-5-5", day="2026-12-08", tools=(), output=10):
    """One assistant transcript line. Claude Code writes one line per content block, each repeating the
    message's id and usage, so tests write several lines for one message where it matters."""
    content = [{"type": "tool_use", "id": "t" + str(i), "name": name, "input": tool_input}
               for i, (name, tool_input) in enumerate(tools)]
    return {"type": "assistant", "timestamp": day + "T10:00:00Z",
            "message": {"id": msg_id, "model": model, "content": content,
                        "usage": {"input_tokens": 0, "cache_creation_input_tokens": 0,
                                  "cache_read_input_tokens": context, "output_tokens": output}}}


def user(text):
    return {"type": "user", "timestamp": "2026-12-08T09:59:00Z", "message": {"role": "user", "content": text}}


def bash(command):
    return ("Bash", {"command": command})


class UsageReportTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.projects = Path(self.tmp.name)
        self.project = self.projects / "-Users-x-personal-finance-tracker--claude-worktrees-e4d"
        self.project.mkdir()
        (self.projects / "-Users-x-other-repo").mkdir()

    def tearDown(self):
        self.tmp.cleanup()

    def session(self, name, lines, project=None, subagents=None):
        path = (project or self.project) / (name + ".jsonl")
        path.write_text("\n".join(json.dumps(line) for line in lines) + "\nnot json\n")
        for agent, agent_lines in (subagents or {}).items():
            folder = path.with_suffix("") / "subagents"
            folder.mkdir(parents=True, exist_ok=True)
            (folder / (agent + ".jsonl")).write_text("\n".join(json.dumps(line) for line in agent_lines) + "\n")

    def report(self, *args):
        out = io.StringIO()
        with redirect_stdout(out):
            code = usage_report.main(["--projects", str(self.projects), "--match", "personal-finance-tracker"]
                                     + list(args))
        return code, out.getvalue()

    def test_counts_each_message_once_and_splits_orchestrator_from_agents(self):
        self.session("s1", [
            user("<command-name>/orchestrate-pr</command-name>\n<command-args>E4d</command-args>"),
            assistant("m1", 150_000), assistant("m1", 150_000), assistant("m1", 150_000),
            assistant("m2", 100_000, tools=[bash("sleep 30; echo waited"), bash("sleep 2")]),
        ], subagents={"agent-a": [assistant("a1", 60_000), assistant("a1", 60_000, tools=[
                                      bash("tail -5 /tmp/pft-briefs/check-x-1.log")]),
                                  assistant("a2", 40_000, tools=[
                                      bash("python3 -I tools/agent/runner.py start /w t :app:test"),
                                      bash("python3 -I tools/agent/runner.py mutate /w m --file F")])]})
        code, out = self.report()
        self.assertEqual(0, code)
        row = next(line for line in out.splitlines() if line.startswith("E4d"))
        # The peaks are the first messages, not the last; the two polls are a 30 s sleep and a log tail.
        self.assertEqual(["E4d", "0.35M", "0.25M", "0.10M", "1", "2", "60k", "150k", "2", "2", "1", "sonnet-5-5"],
                         row.split())

    def test_sessions_without_an_orchestrate_pr_argument_are_other_and_content_is_never_printed(self):
        self.session("s2", [user("my salary is 123456, please plan"), assistant("m1", 50_000)])
        self.session("s3", [user("<command-args>E4d; rm -rf /</command-args>"), assistant("m1", 20_000)])
        code, out = self.report()
        self.assertEqual(0, code)
        self.assertIn("other", out)
        self.assertNotIn("salary", out)
        self.assertNotIn("123456", out)
        self.assertNotIn("rm -rf", out)

    def test_only_matching_projects_are_read(self):
        self.session("s4", [user("<command-args>X9</command-args>"), assistant("m1", 999_000)],
                     project=self.projects / "-Users-x-other-repo")
        _, out = self.report()
        self.assertNotIn("X9", out)

    def test_pr_filter_since_filter_days_and_models(self):
        self.session("s5", [user("<command-args>E4c</command-args>"),
                            assistant("m1", 200_000, model="claude-opus-4-8", day="2026-12-07")])
        self.session("s6", [user("<command-args>E4d</command-args>"),
                            assistant("m1", 100_000, day="2026-12-09")])
        _, out = self.report("--pr", "E4d")
        self.assertIn("E4d", out)
        self.assertNotIn("E4c", out)
        _, out = self.report("--since", "2026-12-08")
        self.assertNotIn("E4c", out)
        _, out = self.report()
        self.assertIn("2026-12-07  0.20M", out)
        self.assertIn("2026-12-09  0.10M", out)
        self.assertIn("opus-4-8  0.20M", out)
        self.assertIn("sonnet-5-5  0.10M", out)

    def test_a_missing_projects_folder_is_an_error_not_a_crash(self):
        out = io.StringIO()
        with redirect_stdout(out):
            code = usage_report.main(["--projects", str(self.projects / "nope")])
        self.assertEqual(2, code)
        self.assertIn("no transcripts", out.getvalue())


if __name__ == "__main__":
    unittest.main()
