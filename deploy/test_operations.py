"""Exercise backup/restore failure paths using fake Docker; never contacts a daemon."""
import gzip
import io
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
BASH = os.environ.get("BASH_VALIDATOR") or shutil.which("bash")

FAKE_DOCKER = r'''#!/usr/bin/env bash
printf '%s\n' "$*" >> "$FAKE_LOG"
case "$*" in
  volume\ inspect*) [[ ${FAKE_MODE:-} == exists ]]; exit ;;
  *"ps --status running -q mysql") echo db; exit 0 ;;
  *"ps --status running -q app"|*"ps --status running -q caddy")
    [[ ${FAKE_MODE:-} == off ]] || echo running; exit 0 ;;
  *"ps --status running -q") [[ ${FAKE_MODE:-} != running ]] || echo running; exit 0 ;;
  *mysqldump*) [[ ${FAKE_MODE:-} != dump-fail ]] || exit 7; echo 'CREATE TABLE original(id BIGINT);'; exit 0 ;;
  *"information_schema.tables"*) if [[ ${FAKE_MODE:-} == nontransactional ]]; then echo 1; else echo 0; fi; exit 0 ;;
  *"SELECT MAX"*) printf '21\n11\t120000\n'; exit 0 ;;
  *"images -q app") echo sha256:offline-test; exit 0 ;;
  *"tools pack "*) cat "$FAKE_ARCHIVE"; exit 0 ;;
  *"tools verify "*|*"tools unpack "*|*"tools init "*) exit 0 ;;
  *"exec -T mysql"*) cat > "$FAKE_IMPORTED"; exit 0 ;;
esac
exit 0
'''


@unittest.skipUnless(BASH, "Bash is required")
class Operations(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.deploy = self.root / "deploy"
        self.deploy.mkdir()
        for name in ("backup.sh", "backup-online.sh", "restore.sh", "common.sh", "compose.sh"):
            shutil.copyfile(HERE / name, self.deploy / name)
        (self.deploy / ".env").write_text("# Fake config, no credentials\n")
        self.bin = self.root / "bin"
        self.bin.mkdir()
        for name, content in (("docker", FAKE_DOCKER), ("flock", "#!/usr/bin/env bash\nexit 0\n")):
            path = self.bin / name
            path.write_text(content, newline="\n") if os.sys.version_info >= (3, 10) else path.write_text(content)
            os.chmod(path, 0o755)
        archive = self.root / "fixture.tar.gz"
        with tarfile.open(archive, "w:gz") as output:
            data = b"image original"
            member = tarfile.TarInfo("original.png")
            member.size = len(data)
            output.addfile(member, io.BytesIO(data))
        self.log = self.root / "operations.log"
        self.env = dict(os.environ, FAKE_LOG=str(self.log), FAKE_ARCHIVE=str(archive), FAKE_IMPORTED=str(self.root / "imported.sql"), BACKUP_ROOT=str(self.root / "backups"))
        self.env["PATH"] = str(self.bin) + os.pathsep + self.env["PATH"]

    def run_script(self, name, *args, mode=""):
        env = dict(self.env, FAKE_MODE=mode)
        return subprocess.run([BASH, str(self.deploy / name), *map(str, args)], env=env, capture_output=True, text=True)

    def test_backup_failure_keeps_incomplete_marker_and_restarts_only_original_services(self):
        result = self.run_script("backup.sh", mode="dump-fail")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(list((self.root / "backups").rglob("COMPLETE.txt")))
        self.assertIn("start app caddy", self.log.read_text())

    def test_online_backup_never_stops_services_and_verifies_snapshot(self):
        result = self.run_script("backup-online.sh")
        self.assertEqual(result.returncode, 0, result.stderr)
        marker = next((self.root / "backups").rglob("COMPLETE.txt"))
        self.assertIn(b"CREATE TABLE original", gzip.decompress((marker.parent / "database.sql.gz").read_bytes()))
        self.assertIn("--single-transaction", self.log.read_text())
        self.assertNotIn(" stop ", self.log.read_text())
        self.assertNotIn(" start ", self.log.read_text())

    def test_online_failure_never_marks_complete_or_stops_services(self):
        for mode in ("dump-fail", "nontransactional"):
            result = self.run_script("backup-online.sh", mode=mode)
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(list((self.root / "backups").rglob("COMPLETE.txt")))
            self.assertNotIn(" stop ", self.log.read_text())

    def test_backup_success_has_all_files_and_never_starts_an_already_stopped_app(self):
        result = self.run_script("backup.sh", mode="off")
        self.assertEqual(result.returncode, 0, result.stderr)
        marker = next((self.root / "backups").rglob("COMPLETE.txt"))
        for name in ("SHA256SUMS", "database.sql.gz", "uploads.tar.gz", "caddy-data.tar.gz", "caddy-config.tar.gz"):
            self.assertTrue((marker.parent / name).stat().st_size > 0)
        self.assertIn(b"CREATE TABLE original", gzip.decompress((marker.parent / "database.sql.gz").read_bytes()))
        self.assertNotIn(" start ", self.log.read_text())

    def test_leave_stopped_does_not_restart_during_release_maintenance(self):
        result = self.run_script("backup.sh", "--leave-stopped")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("stop app caddy", self.log.read_text())
        self.assertNotIn(" start ", self.log.read_text())

    def test_restore_refuses_running_stack_or_existing_dataset(self):
        for mode in ("running", "exists"):
            self.log.write_text("")
            result = self.run_script("restore.sh", self.root, "newdataset", mode=mode)
            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn("up -d", self.log.read_text())
            self.assertFalse((self.root / "imported.sql").exists())

    def test_restore_imports_into_empty_new_dataset_without_deletion_or_app_start(self):
        original = b"CREATE TABLE original(id BIGINT);\n"
        (self.root / "database.sql.gz").write_bytes(gzip.compress(original))
        (self.root / "uploads.tar.gz").write_bytes((self.root / "fixture.tar.gz").read_bytes())
        result = self.run_script("restore.sh", self.root, "newdataset")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual((self.root / "imported.sql").read_bytes(), original)
        log = self.log.read_text()
        self.assertNotIn("volume rm", log)
        self.assertNotIn("down", log)
        self.assertNotIn("start app", log)


if __name__ == "__main__":
    unittest.main(verbosity=2)
