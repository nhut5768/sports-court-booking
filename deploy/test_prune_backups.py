"""prune-backups.sh keeps the newest complete ci-* and nightly backups and never touches anything else."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import unittest

HERE = Path(__file__).resolve().parent
BASH = os.environ.get("BASH_VALIDATOR") or shutil.which("bash")


class PruneBackupsTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root, ignore_errors=True)
        now = time.time()

        def backup(name, age_hours, complete=True, nested=False):
            folder = self.root / name
            inner = folder / "20261201T000000Z.abc123" if nested else folder
            inner.mkdir(parents=True)
            (inner / "database.sql.gz").write_bytes(b"x")
            if complete:
                (inner / "COMPLETE.txt").write_text("ok")
            stamp = now - age_hours * 3600
            os.utime(inner, (stamp, stamp))
            os.utime(folder, (stamp, stamp))

        # ci-<commit>: backup.sh writes a timestamped folder inside; names are not in date order.
        for i, sha in enumerate(["f00d", "a1", "9e", "07", "cc", "b2", "d4", "e5"]):
            backup("ci-" + sha, age_hours=i, nested=True)
        backup("ci-broken", age_hours=100, complete=False, nested=True)
        for day in range(1, 19):
            backup(f"202611{day:02d}T201500Z.x{day:02d}", age_hours=(19 - day) * 24)
        backup("20261120T201500Z.fail", age_hours=500, complete=False)
        for name in ("pre-reviews-chat-20261130", "pre-sport-images-20261202"):
            backup(name, age_hours=900)
        (self.root / "notes").mkdir()

    def run_script(self, *args, **env):
        return subprocess.run([BASH, str(HERE / "prune-backups.sh"), *args], capture_output=True, text=True,
                              env=dict(os.environ, BACKUP_ROOT=str(self.root), **env))

    def names(self):
        return sorted(p.name for p in self.root.iterdir())

    def test_keeps_the_newest_complete_backups_of_each_kind_and_nothing_else_is_touched(self):
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stderr)
        left = self.names()
        self.assertEqual([n for n in left if n.startswith("ci-")], sorted(["ci-f00d", "ci-a1", "ci-9e", "ci-07", "ci-cc", "ci-broken"]))
        daily = [n for n in left if n.startswith("2026")]
        self.assertEqual(len([n for n in daily if not n.endswith(".fail")]), 14)
        self.assertNotIn("20261101T201500Z.x01", left)
        self.assertIn("20261118T201500Z.x18", left)
        self.assertIn("20261120T201500Z.fail", left)
        self.assertIn("pre-reviews-chat-20261130", left)
        self.assertIn("pre-sport-images-20261202", left)
        self.assertIn("notes", left)
        self.assertEqual(result.stdout.count("deleted "), 3 + 4)

    def test_dry_run_lists_but_deletes_nothing(self):
        before = self.names()
        result = self.run_script("--dry-run")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.names(), before)
        self.assertEqual(result.stdout.count("would delete "), 7)

    def test_custom_counts_and_bad_values(self):
        self.assertEqual(self.run_script(KEEP_CI="2", KEEP_DAILY="20").returncode, 0)
        self.assertEqual(len([n for n in self.names() if n.startswith("ci-") and n != "ci-broken"]), 2)
        self.assertEqual(len([n for n in self.names() if n.startswith("2026") and not n.endswith(".fail")]), 18)
        for bad in ("0", "-1", "x", "1.5"):
            self.assertNotEqual(self.run_script(KEEP_CI=bad).returncode, 0, bad)
        self.assertNotEqual(self.run_script("--force").returncode, 0)

    def test_missing_root_is_fine(self):
        shutil.rmtree(self.root)
        self.assertEqual(self.run_script().returncode, 0)


if __name__ == "__main__":
    unittest.main()
