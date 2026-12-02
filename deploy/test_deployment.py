"""Offline tests: private archive formats, credential checks and mocked operations.

Optional COMPOSE_VALIDATOR points to an official standalone Compose executable.
Optional BASH_VALIDATOR selects Bash (Git Bash on Windows). No real Docker is used.
"""
import copy
import gzip
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest
import zipfile

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("checker", HERE / "check-config.py")
checker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checker)
spec = importlib.util.spec_from_file_location("archives", HERE / "archive.py")
archives = importlib.util.module_from_spec(spec)
spec.loader.exec_module(archives)


class Archives(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.addCleanup(self.temp.cleanup)

    def bundle(self):
        (self.root / "database.sql").write_bytes(b"CREATE TABLE original(id BIGINT);\n")
        with zipfile.ZipFile(self.root / "uploads.zip", "w") as output:
            output.writestr("courts/42/original.png", b"\x89PNG\x00\xfforiginal")
        (self.root / "manifest.json").write_text(json.dumps({"flywayIncluded": True, "requiresEmptyRestoreTarget": True, "sqlSha256": archives.digest(self.root / "database.sql"), "uploadsSha256": archives.digest(self.root / "uploads.zip")}))
        (self.root / "COMPLETE.txt").write_text("complete")

    def test_local_export_preserves_original_bytes(self):
        self.bundle()
        archives.verify(self.root)
        archives.unpack(self.root / "uploads.zip", self.root / "restored", os.getuid() if hasattr(os, "getuid") else 10001)
        self.assertEqual((self.root / "restored/courts/42/original.png").read_bytes(), b"\x89PNG\x00\xfforiginal")
        archives.verify_extracted(self.root / "uploads.zip", self.root / "restored")
        (self.root / "restored/courts/42/original.png").write_bytes(b"bad")
        with self.assertRaises(ValueError):
            archives.verify_extracted(self.root / "uploads.zip", self.root / "restored")

    def test_corrupt_sql_is_rejected(self):
        self.bundle()
        (self.root / "database.sql").write_bytes(b"corrupted")
        with self.assertRaises(ValueError):
            archives.verify(self.root)

    def test_missing_completion_marker_is_rejected(self):
        self.bundle()
        (self.root / "COMPLETE.txt").unlink()
        with self.assertRaises(ValueError):
            archives.verify(self.root)

    def test_legacy_blob_only_export_needs_no_fake_image(self):
        self.bundle()
        manifest = json.loads((self.root / "manifest.json").read_text())
        manifest["uploadsSha256"] = None
        manifest["filesystemReferences"] = 0
        (self.root / "manifest.json").write_text(json.dumps(manifest))
        (self.root / "uploads.zip").unlink()
        archives.verify(self.root)

    def test_archive_cannot_escape_or_write_before_validation(self):
        for bad in ("../escape", "/absolute", "a/../../escape", "C:/escape", "a\\..\\escape"):
            with self.subTest(name=bad):
                source = self.root / "unsafe.zip"
                with zipfile.ZipFile(source, "w") as output:
                    output.writestr("first.txt", "must not be written")
                    output.writestr(bad, "bad")
                dest = self.root / "destination"
                with self.assertRaises(ValueError):
                    archives.unpack(source, dest)
                self.assertEqual(list(dest.iterdir()), [])

    def test_links_and_duplicate_entries_are_rejected(self):
        source = self.root / "unsafe.tar.gz"
        with tarfile.open(source, "w:gz") as output:
            link = tarfile.TarInfo("link")
            link.type = tarfile.SYMTYPE
            link.linkname = "/etc/passwd"
            output.addfile(link)
        with self.assertRaises(ValueError):
            archives.unpack(source, self.root / "links")
        with tarfile.open(source, "w:gz") as output:
            output.addfile(tarfile.TarInfo("duplicate"))
            output.addfile(tarfile.TarInfo("duplicate"))
        with self.assertRaises(ValueError):
            archives.unpack(source, self.root / "duplicates")

    def test_restore_never_overwrites_existing_data(self):
        self.bundle()
        dest = self.root / "existing"
        dest.mkdir()
        (dest / "keep").write_text("original")
        with self.assertRaises(ValueError):
            archives.unpack(self.root / "uploads.zip", dest)
        self.assertEqual((dest / "keep").read_text(), "original")

    def test_legacy_windows_zip_separators_preserve_files_and_reject_traversal(self):
        source = self.root / "windows.zip"
        with zipfile.ZipFile(source, "w") as output:
            output.writestr("courts/42/original.png", b"original bytes")
        # Patch both ZIP header filename occurrences to reproduce .NET's raw ZIP.
        source.write_bytes(source.read_bytes().replace(b"courts/42/original.png", b"courts\\42\\original.png"))
        dest = self.root / "windows-restored"
        archives.unpack(source, dest, os.getuid() if hasattr(os, "getuid") else 10001)
        self.assertEqual((dest / "courts/42/original.png").read_bytes(), b"original bytes")
        archives.verify_extracted(source, dest)

    def test_pack_stream_and_native_bundle_checksums(self):
        source = self.root / "images"
        source.mkdir()
        (source / "original").write_bytes(b"binary\x00\xff")
        packed = subprocess.run([os.sys.executable, str(HERE / "archive.py"), "pack", str(source)], capture_output=True, check=True).stdout
        for name in ("uploads.tar.gz", "caddy-data.tar.gz", "caddy-config.tar.gz"):
            (self.root / name).write_bytes(packed)
        (self.root / "database.sql.gz").write_bytes(gzip.compress(b"original sql"))
        names = ("database.sql.gz", "uploads.tar.gz", "caddy-data.tar.gz", "caddy-config.tar.gz")
        (self.root / "SHA256SUMS").write_text("\n".join(archives.digest(self.root / name) + "  " + name for name in names))
        (self.root / "COMPLETE.txt").write_text("complete")
        archives.verify(self.root)
        archives.unpack(self.root / "uploads.tar.gz", self.root / "restored", os.getuid() if hasattr(os, "getuid") else 10001)
        self.assertEqual((self.root / "restored/original").read_bytes(), b"binary\x00\xff")


class ComposeConfiguration(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        executable = os.environ.get("COMPOSE_VALIDATOR")
        if not executable:
            raise unittest.SkipTest("Set COMPOSE_VALIDATOR to validate actual Compose model")
        env = dict(os.environ)
        env.update({"APP_IMAGE": "sannha:offline-validation", "DATA_SET": "offlinecheck", "SITE_HOST": "sannha.site", "WWW_HOST": "www.sannha.site", "ACME_EMAIL": "offline@example.com", "DB_PASSWORD": "test-only-app-" + "a" * 32, "MYSQL_ROOT_PASSWORD": "test-only-root-" + "b" * 32, "GOOGLE_CLIENT_ID": "test-only.apps.googleusercontent.com", "GOOGLE_CLIENT_SECRET": "test-only-google", "GEMINI_API_KEY": "test-only-gemini", "GEMINI_MODEL": "gemini-test-only", "SPRING_MAIL_PASSWORD": "test-only-mail", "SPRING_MAIL_HOST": "smtp.gmail.com", "SPRING_MAIL_PORT": "587", "SPRING_MAIL_USERNAME": "nhut0868103349@gmail.com"})
        reply = subprocess.run([executable, "--env-file", str(HERE / ".env.example"), "-f", str(HERE / "compose.yaml"), "--profile", "ops", "config", "--format", "json"], env=env, capture_output=True, text=True)
        if reply.returncode:
            raise AssertionError("Official Compose validation failed (output hidden)")
        cls.config = json.loads(reply.stdout)

    def test_actual_production_compose_model(self):
        checker.check(self.config)
        self.assertEqual(self.config["services"]["mysql"]["image"], "mysql:26.10.0")
        self.assertEqual(self.config["services"]["app"]["environment"]["SPRING_PROFILES_ACTIVE"], "prod,mysql,hosting")

    def test_missing_credentials_are_named_without_values(self):
        config = copy.deepcopy(self.config)
        config["services"]["app"]["environment"]["GOOGLE_CLIENT_SECRET"] = ""
        with self.assertRaisesRegex(ValueError, "GOOGLE_CLIENT_SECRET"):
            checker.check(config)

    def test_public_database_port_and_demo_are_rejected(self):
        for service, key, value in (("mysql", "ports", [{"target": 3306, "published": "3306"}]), ("app", "environment", {**self.config["services"]["app"]["environment"], "APP_DEMO_SEED": "true"})):
            config = copy.deepcopy(self.config)
            config["services"][service][key] = value
            with self.assertRaises(ValueError):
                checker.check(config)

    def test_volumes_and_restart_and_memory_are_explicit(self):
        for name in ("app", "mysql", "caddy"):
            self.assertEqual(self.config["services"][name]["restart"], "unless-stopped")
            self.assertGreater(int(self.config["services"][name]["mem_limit"]), 0)
        self.assertEqual(self.config["volumes"]["caddy_data"]["name"], "sannha_caddy_data")
        self.assertEqual(self.config["services"]["tools"]["logging"]["driver"], "none")


class DocumentedCommands(unittest.TestCase):
    def test_documented_password_setup_writes_privately_without_printing_and_preserves_existing(self):
        document = (HERE.parent / "docs/DEPLOY.md").read_text(encoding="utf-8")
        code = document.split("python3 - <<'PY'", 1)[1].split("\nPY\n", 1)[0]
        with tempfile.TemporaryDirectory() as folder:
            deploy = Path(folder) / "deploy"
            deploy.mkdir()
            config = deploy / ".env"
            config.write_text("# private config\nDB_PASSWORD=\nMYSQL_ROOT_PASSWORD=\n")
            reply = subprocess.run([os.sys.executable, "-c", code], cwd=folder, capture_output=True, text=True)
            self.assertEqual(reply.returncode, 0, reply.stderr)
            self.assertEqual(reply.stdout, "")
            first = config.read_bytes()
            self.assertNotIn(b"DB_PASSWORD=\n", first)
            self.assertNotIn(b"MYSQL_ROOT_PASSWORD=\n", first)
            reply = subprocess.run([os.sys.executable, "-c", code], cwd=folder, capture_output=True, text=True)
            self.assertNotEqual(reply.returncode, 0)
            self.assertEqual(config.read_bytes(), first)

    def test_restore_comparison_accepts_windows_line_endings_but_checks_values(self):
        from unittest.mock import patch
        from contextlib import redirect_stdout
        spec = importlib.util.spec_from_file_location("restored", HERE / "verify-restored.py")
        restored = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(restored)
        counts = {name: 1 for name in ("accounts", "venues", "courts", "bookings", "court_images")}
        fixture = {"version": "26.10.0", "tableCounts": counts, "bookings": "1\t1\t1000\t500", "migrations": "1\t123\t1\r\n2\t456\t1"}
        replies = ["26.10.0", "\n".join(name + "\t1" for name in counts), fixture["bookings"], "1\t123\t1\n2\t456\t1"]
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "snapshot.json"
            path.write_text(json.dumps(fixture))
            with patch.object(restored, "query", side_effect=replies), redirect_stdout(io.StringIO()):
                restored.main(path)
            replies[-1] = "1\t999\t1\n2\t456\t1"
            with patch.object(restored, "query", side_effect=replies), self.assertRaises(ValueError):
                restored.main(path)


if __name__ == "__main__":
    unittest.main(verbosity=2)
