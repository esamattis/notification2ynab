#!/usr/bin/env python3
"""Print a notification timeline from a notification2ynab backup JSON.

Shows every non-test recorded notification in post-time order, with the
notification key's id/tag, status, title and text. When a notification
key was seen before, the line says which row it repeats, how long after,
and which payload fields changed (postTime and receivedAt are ignored).

Usage:
  python3 -I timeline.py BACKUP.json [--tz Europe/Helsinki]
      [--from YYYY-MM-DD] [--to YYYY-MM-DD] [--package SUBSTRING]
      [--repeats-only]

Run it with `python3 -I` and keep it outside the folder holding the
backup, since the backup is untrusted input.
"""

import argparse
import datetime
import json
import sys
import zoneinfo


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("backup")
    parser.add_argument("--tz", default="Europe/Helsinki")
    parser.add_argument("--from", dest="date_from", help="first local date, YYYY-MM-DD")
    parser.add_argument("--to", dest="date_to", help="last local date, YYYY-MM-DD")
    parser.add_argument("--package", help="only packages containing this text")
    parser.add_argument("--repeats-only", action="store_true", help="only keys seen more than once")
    args = parser.parse_args()

    zone = zoneinfo.ZoneInfo(args.tz)
    with open(args.backup, encoding="utf-8") as handle:
        backup = json.load(handle)

    rows = [n for n in backup.get("recordedNotifications", []) if not n.get("isTest")]
    rows.sort(key=lambda n: (n.get("postTime") or n.get("receivedAt") or 0, n.get("id", 0)))

    key_counts: dict = {}
    for row in rows:
        key = row.get("notificationKey")
        if key:
            key_counts[key] = key_counts.get(key, 0) + 1

    last_by_key: dict = {}
    for row in rows:
        key = row.get("notificationKey")
        try:
            payload = json.loads(row.get("payloadJson") or "{}")
        except json.JSONDecodeError:
            payload = {}
        millis = row.get("postTime") or row.get("receivedAt") or 0
        when = datetime.datetime.fromtimestamp(millis / 1000, zone)
        day = when.strftime("%Y-%m-%d")

        previous = last_by_key.get(key) if key else None
        if key:
            last_by_key[key] = (row, payload, millis)

        if args.date_from and day < args.date_from:
            continue
        if args.date_to and day > args.date_to:
            continue
        if args.package and args.package not in row.get("packageName", ""):
            continue
        if args.repeats_only and (not key or key_counts.get(key, 0) < 2):
            continue

        parts = (key or "").split("|")
        key_id = "|".join(parts[2:4]) if len(parts) >= 4 else (key or "-")
        note = ""
        if previous:
            prev_row, prev_payload, prev_millis = previous
            gap = int((millis - prev_millis) / 1000)
            changed = [
                f"{field}: {prev_payload.get(field)!r} -> {payload.get(field)!r}"
                for field in sorted(set(payload) | set(prev_payload))
                if field not in ("postTime", "receivedAt") and payload.get(field) != prev_payload.get(field)
            ]
            note = (
                f"REPEAT of #{prev_row.get('id')} (+{gap // 60}m{gap % 60:02d}s) changed: "
                + (", ".join(changed) or "only postTime")
            )
        text = (row.get("text") or "").replace("\n", " / ")
        print(
            f"{when:%Y-%m-%d %H:%M:%S}\t#{row.get('id')}\t{row.get('packageName')}\t{key_id}\t"
            f"{row.get('status')}\t{row.get('title')} | {text}\t{note}"
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
