"""Portable backup validation and safe archive I/O, no credential handling."""
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import sys
import tarfile
import zipfile

LIMIT = 20 * 1024**3


def digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def verify(folder):
    folder = Path(folder)
    if not (folder / "COMPLETE.txt").is_file():
        raise ValueError("Backup has no completion marker")
    if (folder / "SHA256SUMS").is_file():
        entries = {}
        for line in (folder / "SHA256SUMS").read_text().splitlines():
            checksum, name = line.split(maxsplit=1)
            name = name.lstrip("*")
            if Path(name).name != name or name in entries:
                raise ValueError("Invalid checksum filename")
            entries[name] = checksum
        if not {"database.sql.gz", "uploads.tar.gz", "caddy-data.tar.gz", "caddy-config.tar.gz"} <= entries.keys():
            raise ValueError("Backup checksum set is incomplete")
    else:
        manifest = json.loads((folder / "manifest.json").read_text(encoding="utf-8-sig"))
        if not manifest.get("flywayIncluded") or not manifest.get("requiresEmptyRestoreTarget"):
            raise ValueError("Unsupported local export")
        entries = {"database.sql": manifest["sqlSha256"]}
        if manifest.get("uploadsSha256"):
            entries["uploads.zip"] = manifest["uploadsSha256"]
        elif manifest.get("filesystemReferences", 0):
            raise ValueError("Filesystem images are missing")
    for name, checksum in entries.items():
        file = folder / name
        if file.is_symlink() or not file.is_file() or file.stat().st_size == 0 or digest(file).lower() != checksum.lower():
            raise ValueError("Backup integrity check failed")


def safe_name(name):
    if "\\" in name or "\x00" in name or ":" in name:
        raise ValueError("Unsafe archive path")
    path = PurePosixPath(name)
    if path.is_absolute() or ".." in path.parts:
        raise ValueError("Archive path escapes destination")
    return path


def members(source):
    if str(source).endswith(".zip"):
        with zipfile.ZipFile(source) as archive:
            for member in archive.infolist():
                mode = member.external_attr >> 16
                if mode & 0o170000 not in (0, 0o040000, 0o100000):
                    raise ValueError("Archive links/special files are not supported")
                # .NET Framework ZipFile can store Windows separators. Canonicalize
                # only ZIP names before the same absolute/drive/.. safety checks.
                name = member.filename.replace("\\", "/")
                directory = member.is_dir() or name.endswith("/") or bool(member.external_attr & 0x10)
                yield name, directory, member.file_size, lambda m=member: archive.open(m)
    else:
        with tarfile.open(source, "r|gz") as archive:
            for member in archive:
                if not (member.isdir() or member.isfile()):
                    raise ValueError("Archive links/special files are not supported")
                yield member.name, member.isdir(), member.size, lambda m=member: archive.extractfile(m)


def unpack(source, destination, uid=10001):
    destination = Path(destination)
    destination.mkdir(parents=True, exist_ok=True)
    if destination.is_symlink() or any(destination.iterdir()):
        raise ValueError("Restore destination must be empty")
    # Validate the entire archive before writing a single file.
    total = 0
    names = set()
    for name, is_dir, size, _ in members(source):
        normalized = str(safe_name(name))
        if normalized in names or len(names) >= 100000:
            raise ValueError("Duplicate paths or too many archive entries")
        names.add(normalized)
        total += size
        if total > LIMIT:
            raise ValueError("Archive exceeds disk safety limit")
    for name, is_dir, _, opener in members(source):
        path = destination.joinpath(*safe_name(name).parts)
        path.parent.mkdir(parents=True, exist_ok=True)
        if is_dir:
            path.mkdir(exist_ok=True)
        else:
            with opener() as source_file, open(path, "xb") as output:
                while chunk := source_file.read(1024 * 1024):
                    output.write(chunk)
    for path in [destination, *destination.rglob("*")]:
        os.chmod(path, 0o750 if path.is_dir() else 0o640)
        if hasattr(os, "chown"):
            os.chown(path, uid, uid)


def pack(folder):
    root = Path(folder)
    with tarfile.open(fileobj=sys.stdout.buffer, mode="w|gz") as archive:
        for path in root.rglob("*"):
            if path.is_symlink() or not (path.is_file() or path.is_dir()):
                raise ValueError("Cannot back up links/special files")
            archive.add(path, arcname=path.relative_to(root).as_posix(), recursive=False)


def verify_extracted(source, destination):
    count = 0
    for name, is_dir, size, opener in members(source):
        path = Path(destination).joinpath(*safe_name(name).parts)
        if is_dir:
            continue
        if path.is_symlink() or not path.is_file() or path.stat().st_size != size:
            raise ValueError("Restored file missing or size mismatch")
        expected = hashlib.sha256()
        with opener() as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                expected.update(chunk)
        if expected.hexdigest() != digest(path):
            raise ValueError("Restored image bytes differ from archive")
        count += 1
    print("Original archive bytes verified against restored volume; files=" + str(count))


def main():
    if sys.argv[1] == "pack":
        pack(sys.argv[2])
    elif sys.argv[1] == "verify":
        verify(sys.argv[2])
        print("Backup checksums and completion marker verified.")
    elif sys.argv[1] == "unpack":
        unpack(sys.argv[2], sys.argv[3], int(sys.argv[4]) if len(sys.argv) > 4 else 10001)
    elif sys.argv[1] == "init":
        folder = Path(sys.argv[2])
        folder.mkdir(parents=True, exist_ok=True)
        if folder.is_symlink() or any(folder.iterdir()):
            raise ValueError("Initialization requires an empty directory")
        os.chmod(folder, 0o750)
        if hasattr(os, "chown"):
            os.chown(folder, 10001, 10001)
    elif sys.argv[1] == "verify-extracted":
        verify_extracted(sys.argv[2], sys.argv[3])
    else:
        raise ValueError("Unknown archive command")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, KeyError, tarfile.TarError, zipfile.BadZipFile):
        print("Archive operation failed; no valid completion should be assumed. Check archive/permissions/disk space.", file=sys.stderr)
        sys.exit(1)
