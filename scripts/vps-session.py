"""Interactive password SSH session, controlled by private local job files.

No network listener, password file, remote agent or persistent SSH key is created.
Run in the user's own visible terminal; credentials never enter job/result files.
"""
import argparse
import base64
import getpass
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / ".local/vps-tools/ssh-libs"))
import paramiko


def main():
    args = argparse.ArgumentParser()
    args.add_argument("--host", required=True)
    args.add_argument("--port", type=int, default=22)
    args.add_argument("--user", default="root")
    opts = args.parse_args()
    folder = ROOT / ".local/vps-session"
    folder.mkdir(parents=True, exist_ok=True)
    jobs = folder / "jobs"
    jobs.mkdir(exist_ok=True)
    results = folder / "results"
    results.mkdir(exist_ok=True)
    redactions = []

    def safe(text):
        for secret in sorted(redactions, key=len, reverse=True):
            if secret:
                text = text.replace(secret, "[REDACTED]")
        return text

    def write(path, obj):
        partial = path.with_suffix(".tmp")
        partial.write_text(json.dumps(obj, ensure_ascii=True), encoding="utf-8")
        os.replace(partial, path)

    class VerifyHost(paramiko.MissingHostKeyPolicy):
        def missing_host_key(self, client, hostname, key):
            fingerprint = "SHA256:" + base64.b64encode(hashlib.sha256(key.asbytes()).digest()).decode().rstrip("=")
            write(folder / "state.json", {"status": "host_verification", "host": hostname, "fingerprint": fingerprint})
            print("SSH host:", hostname, "\nFingerprint:", fingerprint)
            print("Compare with your VPS console/provider before accepting this first connection.")
            if input("Trust this host key? Type yes: ").strip() != "yes":
                raise paramiko.SSHException("Host key not accepted")
            client.get_host_keys().add(hostname, key.get_name(), key)
            client.save_host_keys(str(folder / "known_hosts"))

    ssh = paramiko.SSHClient()
    if (folder / "known_hosts").exists():
        ssh.load_host_keys(str(folder / "known_hosts"))
    ssh.set_missing_host_key_policy(VerifyHost())
    print("San Nha deployment SSH. Password input is hidden; never paste it into chat.")
    write(folder / "state.json", {"status": "waiting_password", "host": opts.host})
    try:
        for attempt in range(3):
            password = getpass.getpass("SSH password for " + opts.user + "@" + opts.host + ": ")
            redactions.append(password)
            try:
                ssh.connect(opts.host, port=opts.port, username=opts.user, password=password, look_for_keys=False, allow_agent=False, timeout=20, auth_timeout=30, banner_timeout=30)
                break
            except paramiko.AuthenticationException:
                if attempt == 2:
                    raise
                print("Password rejected by VPS. Enter it again in this window only.")
        password = None
        ssh.get_transport().set_keepalive(20)
        write(folder / "state.json", {"status": "connected", "host": opts.host, "user": opts.user})
        print("Connected. Session will continue in the background; this terminal may be closed.", flush=True)
        # A user closing/selecting the password terminal must not kill or pause deployment.
        if os.name == "nt":
            import ctypes
            ctypes.windll.kernel32.FreeConsole()
            sys.stdout = open(os.devnull, "w")
            sys.stderr = open(os.devnull, "w")
        while ssh.get_transport().is_active():
            for path in sorted(jobs.glob("*.json")):
                result_path = results / path.name
                if result_path.exists():
                    continue
                try:
                    task = json.loads(path.read_text(encoding="utf-8-sig"))
                except (OSError, ValueError):
                    continue  # An atomic producer may still be finishing a file.
                write(result_path, {"status": "running"})
                try:
                    action = task["action"]
                    if action == "exec":
                        channel = ssh.get_transport().open_session()
                        channel.exec_command(task["command"])
                        output, errors = bytearray(), bytearray()
                        start = time.monotonic()
                        while True:
                            if channel.recv_ready():
                                output.extend(channel.recv(65536))
                            if channel.recv_stderr_ready():
                                errors.extend(channel.recv_stderr(65536))
                            if channel.exit_status_ready() and not channel.recv_ready() and not channel.recv_stderr_ready():
                                break
                            if time.monotonic() - start > task.get("timeout", 600):
                                channel.close()
                                raise TimeoutError("Remote command timed out")
                            time.sleep(.03)
                        result = {"status": "complete", "exit_code": channel.recv_exit_status(), "stdout": safe(output.decode("utf-8", "replace"))[-120000:], "stderr": safe(errors.decode("utf-8", "replace"))[-30000:]}
                        channel.close()
                    elif action == "put":
                        with ssh.open_sftp() as sftp:
                            sftp.put(task["local"], task["remote"])
                            sftp.chmod(task["remote"], 0o600)
                        result = {"status": "complete", "uploaded_bytes": Path(task["local"]).stat().st_size}
                    elif action == "get":
                        target = Path(task["local"]).resolve()
                        private_root = (folder / "downloads").resolve()
                        if private_root not in target.parents:
                            raise ValueError("Downloads must stay within the private deployment folder")
                        target.parent.mkdir(parents=True, exist_ok=True)
                        partial = target.with_suffix(target.suffix + ".partial")
                        with ssh.open_sftp() as sftp:
                            sftp.get(task["remote"], str(partial))
                        os.replace(partial, target)
                        result = {"status": "complete", "downloaded_bytes": target.stat().st_size}
                    elif action == "configure_from_dpapi":
                        ps = ". '" + str(ROOT / "scripts/local-settings.ps1").replace("'", "''") + "'; $c=Read-LocalConfig; try{$c|ConvertTo-Json -Compress}finally{$c.Clear()}"
                        # Private subprocess pipe only; decoded secrets are never printed or saved locally.
                        proc = subprocess.run(["powershell", "-NoProfile", "-Command", ps], capture_output=True, text=True, encoding="utf-8")
                        if proc.returncode:
                            raise ValueError("DPAPI configuration could not be read")
                        config = json.loads(proc.stdout.lstrip("\ufeff"))
                        required = ("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET", "SPRING_MAIL_PASSWORD", "GEMINI_API_KEY", "GEMINI_MODEL")
                        missing = [key for key in required if not config.get(key)]
                        if missing:
                            raise ValueError("Missing private settings: " + ",".join(missing))
                        for key, value in config.items():
                            if any(part in key for part in ("PASSWORD", "SECRET", "API_KEY", "CLIENT_ID")):
                                redactions.append(str(value))
                        values = {"APP_IMAGE": task["image"], "DATA_SET": task["dataset"], "SITE_HOST": "sannha.site", "WWW_HOST": "www.sannha.site", "ACME_EMAIL": "nhut0868103349@gmail.com", "DB_PASSWORD": secrets.token_hex(32), "MYSQL_ROOT_PASSWORD": secrets.token_hex(32), "SPRING_MAIL_HOST": "smtp.gmail.com", "SPRING_MAIL_PORT": "587", "SPRING_MAIL_USERNAME": "nhut0868103349@gmail.com", "SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH": "true", "SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE": "true"}
                        values.update({key: config[key] for key in required})
                        redactions.extend((values["DB_PASSWORD"], values["MYSQL_ROOT_PASSWORD"]))
                        if any("\n" in value or "\r" in value or "'" in value or "\\" in value for value in values.values()):
                            raise ValueError("Private value requires manual dotenv quoting; nothing written")
                        content = "".join(key + "='" + value + "'\n" for key, value in values.items())
                        with ssh.open_sftp() as sftp:
                            try:
                                sftp.stat(task["remote"])
                            except FileNotFoundError:
                                pass
                            else:
                                raise ValueError("Remote environment already exists; refusing overwrite")
                            with sftp.open(task["remote"], "wx") as remote:
                                sftp.chmod(task["remote"], 0o600)
                                remote.write(content.encode("utf-8"))
                        config.clear()
                        values.clear()
                        content = None
                        result = {"status": "complete", "private_environment_written": True, "values_hidden": True}
                    elif action == "close":
                        write(result_path, {"status": "complete"})
                        return
                    else:
                        raise ValueError("Unknown job action")
                    write(result_path, result)
                    print("Job", path.stem, "finished; private values hidden.")
                except Exception as error:
                    write(result_path, {"status": "error", "class": type(error).__name__, "message": safe(str(error))})
            time.sleep(.5)
    except Exception as error:
        write(folder / "state.json", {"status": "error", "class": type(error).__name__})
        print("SSH session failed:", type(error).__name__, ". No password was printed.")
    finally:
        ssh.close()
        redactions.clear()
        try:
            state = json.loads((folder / "state.json").read_text())
            if state.get("status") == "connected":
                write(folder / "state.json", {"status": "closed", "host": opts.host})
        except (OSError, ValueError):
            pass


if __name__ == "__main__":
    main()
