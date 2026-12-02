"""Read-only post-restore comparison; SQL credentials stay inside MySQL container."""
import json
from pathlib import Path
import re
import subprocess
import sys

HERE = Path(__file__).resolve().parent


def query(sql):
    command = ["bash", str(HERE / "compose.sh"), "exec", "-T", "mysql", "sh", "-c", 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u court_app -N -B sports_court_booking']
    result = subprocess.run(command, input=sql, text=True, capture_output=True)
    if result.returncode:
        raise ValueError("Read-only restored database query failed (provider output hidden)")
    return result.stdout.strip()


def main(path):
    snapshot = json.loads(Path(path).read_text(encoding="utf-8-sig"))
    actual_version = query("SELECT VERSION();")
    if actual_version != snapshot["version"]:
        raise ValueError("Restored MySQL version differs from verified local source")
    expected = snapshot["tableCounts"]
    for table in expected:
        if not re.fullmatch(r"[a-z_][a-z0-9_]*", table):
            raise ValueError("Invalid snapshot table name")
    sql = " UNION ALL ".join("SELECT '" + table + "',COUNT(*) FROM `" + table + "`" for table in expected) + ";"
    actual = {line.split("\t")[0]: int(line.split("\t")[1]) for line in query(sql).splitlines()}
    if actual != expected:
        names = [name for name in expected if actual.get(name) != expected[name]]
        raise ValueError("Row-count mismatch: " + ",".join(names))
    money = query("SELECT COUNT(*),COALESCE(SUM(id),0),COALESCE(SUM(amount),0),COALESCE(SUM(deposit_amount),0) FROM bookings;")
    if money != snapshot["bookings"]:
        raise ValueError("Booking ID/amount/deposit sums differ")
    migrations = query("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank;")
    if migrations.splitlines() != snapshot["migrations"].splitlines():
        raise ValueError("Flyway versions/checksums/statuses differ")
    print("RESTORE_VERIFIED: MySQL=" + actual_version + "; all " + str(len(expected)) + " table counts match; booking IDs/amounts/deposits and all Flyway checksums match.")
    for table in ("accounts", "venues", "courts", "bookings", "court_images"):
        print(table + "=" + str(actual[table]))


if __name__ == "__main__":
    try:
        main(sys.argv[1])
    except (ValueError, KeyError, OSError):
        print("Restore comparison FAILED; keep app/proxy stopped and inspect the snapshot/database.", file=sys.stderr)
        sys.exit(1)
