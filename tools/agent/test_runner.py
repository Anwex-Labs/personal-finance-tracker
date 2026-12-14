"""Tests for runner.py: Gradle runs with the hang retry and a JUnit summary, detached start and wait,
mutation runs that always restore the file, and the check stamp the pre-push hook trusts.

Each test builds a throwaway git repository with a fake `gradlew` whose behaviour is chosen by files in
`$FAKE_DIR`, so no real Gradle runs. Python 3.9 compatible."""
import io
import os
import stat
import subprocess
import sys
import tempfile
import time
import unittest
from contextlib import redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import runner  # noqa: E402

FAKE_GRADLEW = r"""#!/bin/bash
# A fake Gradle wrapper. Behaviour files in $FAKE_DIR: hang-once, sleep, fail, nobuild, touch-tracked.
echo "$@" >> "$FAKE_DIR/calls"
n=$(( $(cat "$FAKE_DIR/count" 2>/dev/null || echo 0) + 1 )); echo $n > "$FAKE_DIR/count"
if [ -f "$FAKE_DIR/hang-once" ] && [ $n -eq 1 ]; then
  echo "BudgetFlowTest > deletes FAILED"; echo "    androidx.test.espresso.AppNotIdleException at Looper"; sleep 30; exit 1
fi
[ -f "$FAKE_DIR/sleep" ] && sleep "$(cat "$FAKE_DIR/sleep")"
[ -f "$FAKE_DIR/touch-tracked" ] && echo changed >> tracked.txt
if [ -f "$FAKE_DIR/nobuild" ]; then echo "e: Unresolved reference"; echo "BUILD FAILED"; exit 1; fi
out=app/build/test-results/testDebugUnitTest; mkdir -p "$out"
if grep -q MUTANT src/Rule.kt || [ -f "$FAKE_DIR/fail" ]; then
  cat > "$out/TEST-dev.pft.RuleTest.xml" <<'XML'
<testsuite name="dev.pft.RuleTest" tests="2" failures="1" errors="0" skipped="0">
<testcase classname="dev.pft.RuleTest" name="accepts a limit of 1"/>
<testcase classname="dev.pft.RuleTest" name="refuses a limit of 0"><failure message="expected: &lt;Refused&gt; but was: &lt;Accepted&gt;&#10;second line">org.opentest4j.AssertionFailedError: expected
	at dev.pft.RuleTest</failure></testcase>
</testsuite>
XML
  echo "BUILD FAILED"; exit 1
fi
cat > "$out/TEST-dev.pft.RuleTest.xml" <<'XML'
<testsuite name="dev.pft.RuleTest" tests="2" failures="0" errors="0" skipped="1">
<testcase classname="dev.pft.RuleTest" name="accepts a limit of 1"/>
<testcase classname="dev.pft.RuleTest" name="refuses a limit of 0"><skipped/></testcase>
</testsuite>
XML
echo "BUILD SUCCESSFUL"; exit 0
"""


class RepoTestCase(unittest.TestCase):
    """A throwaway repository with a fake gradlew, and a private log directory."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        base = Path(self.tmp.name)
        self.repo = base / "repo"
        self.fake = base / "fake"
        self.logs = base / "logs"
        for d in (self.repo / "src", self.fake, self.logs):
            d.mkdir(parents=True)
        gradlew = self.repo / "gradlew"
        gradlew.write_text(FAKE_GRADLEW)
        gradlew.chmod(gradlew.stat().st_mode | stat.S_IEXEC)
        (self.repo / "tracked.txt").write_text("one\n")
        self.rule = self.repo / "src" / "Rule.kt"
        self.rule.write_text("fun allowed(limit: Long) = limit >= 1\n")
        (self.repo / ".gitignore").write_text("build/\n")
        self.env = {
            "FAKE_DIR": str(self.fake),
            "PFT_LOG_DIR": str(self.logs),
            "PFT_POLL_SECONDS": "0.05",
            "PFT_HANG_PAUSE_SECONDS": "0",
            "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.invalid",
            "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.invalid",
        }
        # A git hook in a linked worktree (the pre-push hook) exports GIT_DIR and friends, which would point
        # every `git -C <throwaway repo>` here at the real repository (it once staged this test's files into
        # the real index). It also exports PRE_COMMIT_TO_REF (on a push to an existing branch), which `prepush`
        # reads: left set, it names a commit the throwaway repository lacks and StampTest runs real Gradle.
        # Clear them all for the test, and put them back afterwards.
        self.saved_git_env = {k: v for k, v in os.environ.items() if k.startswith(("GIT_", "PRE_COMMIT_"))}
        for key in self.saved_git_env:
            del os.environ[key]
        self.saved_env = {k: os.environ.get(k) for k in self.env}
        self.saved_cwd = os.getcwd()
        os.environ.update(self.env)
        self.git("init", "-q")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "init")

    def tearDown(self):
        os.chdir(self.saved_cwd)
        for key, value in self.saved_env.items():
            if value is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = value
        os.environ.update(self.saved_git_env)
        self.tmp.cleanup()

    def git(self, *args):
        return subprocess.run(["git", "-C", str(self.repo)] + list(args), check=True,
                              capture_output=True, text=True).stdout.strip()

    def behave(self, *names, **values):
        for name in names:
            (self.fake / name).write_text("1")
        for name, value in values.items():
            (self.fake / name).write_text(str(value))

    def gradle_calls(self):
        calls = self.fake / "calls"
        return calls.read_text().splitlines() if calls.exists() else []

    def cli(self, *args):
        out = io.StringIO()
        with redirect_stdout(out):
            code = runner.main(list(args))
        return code, out.getvalue()


class RunTest(RepoTestCase):
    def test_a_passing_run_prints_counts_from_the_junit_xml_and_writes_the_done_file(self):
        code, out = self.cli("run", str(self.repo), "t1", ":app:testDebugUnitTest")
        self.assertEqual(0, code)
        self.assertIn("tests 2, failed 0, errors 0, skipped 1", out)
        done = (self.logs / "t1.done").read_text()
        self.assertTrue(done.startswith("exit=0\n"), done)
        self.assertIn("tests 2, failed 0", done)

    def test_a_failing_run_names_each_failing_test_with_its_first_message_line(self):
        self.behave("fail")
        code, out = self.cli("run", str(self.repo), "t2", ":app:testDebugUnitTest")
        self.assertEqual(1, code)
        self.assertIn("tests 2, failed 1", out)
        self.assertIn("FAILED dev.pft.RuleTest > refuses a limit of 0: expected: <Refused> but was: <Accepted>", out)
        self.assertNotIn("second line", out)

    def test_results_left_from_an_earlier_run_are_not_counted(self):
        self.cli("run", str(self.repo), "t3a", ":app:testDebugUnitTest")
        self.behave("nobuild")
        code, out = self.cli("run", str(self.repo), "t3b", ":app:testDebugUnitTest")
        self.assertEqual(1, code)
        self.assertIn("no test results newer than this run", out)
        self.assertNotIn("tests 2", out)

    def test_a_hang_is_killed_and_rerun(self):
        self.behave("hang-once")
        started = time.time()
        code, out = self.cli("run", str(self.repo), "t4", ":app:testDebugUnitTest")
        self.assertEqual(0, code)
        self.assertLess(time.time() - started, 20, "the hung attempt was waited out instead of killed")
        self.assertIn("=== t4 attempt 1 HANG", out)
        self.assertIn("=== t4 attempt 2 exit=0", out)
        self.assertEqual(2, len(self.gradle_calls()))


class StampTest(RepoTestCase):
    def stamps(self):
        d = self.logs / "check-passed"
        return sorted(p.name for p in d.iterdir()) if d.exists() else []

    def test_a_passing_full_check_stamps_the_working_tree_and_prepush_then_skips_gradle(self):
        self.rule.write_text("fun allowed(limit: Long) = limit > 0\n")  # uncommitted, as before the commit split
        code, _ = self.cli("run", str(self.repo), "check-s1", "check", "--no-build-cache")
        self.assertEqual(0, code)
        self.assertEqual(1, len(self.stamps()))
        self.git("commit", "-q", "-am", "change")
        self.assertEqual([self.git("rev-parse", "HEAD^{tree}")], self.stamps())
        calls_before = len(self.gradle_calls())
        os.chdir(self.repo)
        code, out = self.cli("prepush")
        self.assertEqual(0, code)
        self.assertIn("already passed", out)
        self.assertEqual(calls_before, len(self.gradle_calls()))

    def test_no_stamp_for_a_failed_or_filtered_check_or_a_tree_that_changed_during_the_run(self):
        self.behave("fail")
        self.cli("run", str(self.repo), "check-s2", "check")
        (self.fake / "fail").unlink()
        self.cli("run", str(self.repo), "check-s3", "check", "-x", "detekt")
        self.cli("run", str(self.repo), "t-s4", ":app:testDebugUnitTest")
        self.behave("touch-tracked")
        self.cli("run", str(self.repo), "check-s5", "check")
        self.assertEqual([], self.stamps())

    def test_the_stamp_hashes_the_named_worktree_even_with_an_inherited_git_dir(self):
        other = Path(self.tmp.name) / "other"
        other.mkdir()
        subprocess.run(["git", "-C", str(other), "init", "-q"], check=True, capture_output=True)
        os.environ["GIT_DIR"] = str(other / ".git")
        try:
            code, _ = self.cli("run", str(self.repo), "check-s6", "check")
        finally:
            del os.environ["GIT_DIR"]
        self.assertEqual(0, code)
        self.assertEqual([self.git("rev-parse", "HEAD^{tree}")], self.stamps())
        self.assertFalse((other / ".git" / "index").exists(), "the other repository's index was written")

    def test_prepush_runs_check_when_the_pushed_tree_has_no_stamp(self):
        os.chdir(self.repo)
        self.behave("fail")
        code, _ = self.cli("prepush")
        self.assertEqual(1, code)
        self.assertEqual(["check"], self.gradle_calls())


class StartWaitTest(RepoTestCase):
    def test_start_waits_for_a_quick_run_and_prints_its_summary(self):
        code, out = self.cli("start", str(self.repo), "w1", "--wait", "30", ":app:testDebugUnitTest")
        self.assertEqual(0, code)
        self.assertIn("exit=0", out)
        self.assertIn("tests 2, failed 0", out)

    def test_a_run_longer_than_the_wait_keeps_going_and_wait_picks_it_up(self):
        self.behave(sleep=2)
        code, out = self.cli("start", str(self.repo), "w2", "--wait", "0.3", ":app:testDebugUnitTest")
        self.assertEqual(124, code)
        self.assertIn("still running", out)
        self.assertIn("runner.py wait w2", out)
        code, out = self.cli("wait", "w2", "--seconds", "30")
        self.assertEqual(0, code)
        self.assertIn("tests 2, failed 0", out)

    def test_wait_for_an_unknown_tag_says_so(self):
        code, out = self.cli("wait", "nope", "--seconds", "0.1")
        self.assertEqual(2, code)
        self.assertIn("no run tagged nope", out)


class MutateTest(RepoTestCase):
    def mutate(self, tag, find, replace, *extra):
        return self.cli("mutate", str(self.repo), tag, "--file", "src/Rule.kt", "--find", find,
                        "--replace", replace, "--wait", "30", *extra, "--", ":app:testDebugUnitTest")

    def test_a_killed_mutant_reports_the_failing_assertion_and_the_file_is_restored(self):
        original = self.rule.read_bytes()
        code, out = self.mutate("m1", ">= 1", "> 1 /* MUTANT */")
        self.assertEqual(0, code)
        self.assertIn("KILLED", out)
        self.assertIn("refuses a limit of 0: expected: <Refused>", out)
        self.assertEqual(original, self.rule.read_bytes())

    def test_a_surviving_mutant_is_reported_and_the_file_is_restored(self):
        original = self.rule.read_bytes()
        code, out = self.mutate("m2", ">= 1", "> 0")
        self.assertEqual(1, code)
        self.assertIn("SURVIVED", out)
        self.assertEqual(original, self.rule.read_bytes())

    def test_a_mutant_that_does_not_build_is_not_evidence(self):
        self.behave("nobuild")
        original = self.rule.read_bytes()
        code, out = self.mutate("m3", ">= 1", "> 1 /* MUTANT */")
        self.assertEqual(3, code)
        self.assertIn("NO TESTS RAN", out)
        self.assertEqual(original, self.rule.read_bytes())

    def test_find_text_must_occur_exactly_once_and_nothing_runs_otherwise(self):
        for find in ("absent", "l"):
            code, out = self.mutate("m4", find, "x")
            self.assertEqual(2, code, find)
            self.assertIn("make --find unique", out)
        self.assertEqual([], self.gradle_calls())

    def test_refuses_a_file_outside_the_worktree(self):
        code, out = self.cli("mutate", str(self.repo), "m5", "--file", "../fake/x", "--find", "a",
                             "--replace", "b", "--", ":app:testDebugUnitTest")
        self.assertEqual(2, code)
        self.assertIn("inside the worktree", out)


if __name__ == "__main__":
    unittest.main()
