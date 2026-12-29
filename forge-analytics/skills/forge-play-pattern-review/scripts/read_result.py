#!/usr/bin/env python3
"""Extract chronological context from a saved Forge analytics result."""

import argparse
import json
from pathlib import Path
import re


TURN_START = re.compile(r"^Start turn (\d+)\s+•")
LEGACY_TURN = re.compile(r"^Turn: Turn (\d+)\b")


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("result", type=Path, help="Forge analytics result JSON")
    parser.add_argument("--turn", type=int, help="First game turn to include")
    parser.add_argument("--through", type=int, help="Last game turn to include")
    parser.add_argument("--find", action="append", default=[], help="Case-insensitive literal search. Repeat for OR.")
    args = parser.parse_args()
    if args.through is not None and args.turn is None:
        parser.error("--through requires --turn")
    if args.turn is not None and (args.turn < 1 or args.through is not None and args.through < args.turn):
        parser.error("turn range must be positive and in ascending order")
    return parser, args


def main():
    parser, args = parse_args()
    try:
        result = json.loads(args.result.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, ValueError) as error:
        parser.error(str(error))
    if not isinstance(result, dict) or "schemaVersion" not in result:
        parser.error("expected a Forge analytics result object with schemaVersion")

    entries = result.get("gameLog") or []
    if not isinstance(entries, list) or any(not isinstance(entry, str) for entry in entries):
        parser.error("gameLog must contain text entries")
    has_snapshots = any(TURN_START.match(entry) for entry in entries)
    marker = TURN_START if has_snapshots else LEGACY_TURN
    has_turns = any(marker.match(entry) for entry in entries)

    print(f"Schema {result['schemaVersion']} | seed {result.get('seed', 'unknown')} | "
          f"search {result.get('aiSearchMode') or 'unrecorded'} | final turn {result.get('finalGameTurn', 'unknown')}")
    print(f"Forge {result.get('forgeVersion', 'unknown')} | {len(entries)} log entries")
    for seat in result.get("seats") or []:
        deck = seat.get("deck") or {}
        print(f"Seat {seat.get('seat', '?')} | {deck.get('name', 'unknown deck')} | "
              f"profile {seat.get('aiProfile', 'unknown')} | deck SHA-256 {deck.get('sha256', 'unrecorded')} | "
              f"profile SHA-256 {seat.get('aiProfileSha256', 'unrecorded')}")

    if not entries:
        print("This result has no game log.")
        return
    if args.turn is not None and not has_turns:
        parser.error("no recognized turn boundary markers. Use --find to search without a turn filter")
    if not args.find and args.turn is None:
        source = "snapshot boundaries" if has_snapshots else "legacy turn events" if has_turns else "unavailable"
        print(f"Turn indexing: {source}. Use --turn or --find to inspect entries.")
        return

    turn = None
    found = False
    terms = [term.casefold() for term in args.find]
    for index, entry in enumerate(entries, start=1):
        boundary = marker.match(entry)
        if boundary:
            turn = int(boundary[1])
        if args.turn is not None and (turn is None or not args.turn <= turn <= (args.through or args.turn)):
            continue
        if terms and not any(term in entry.casefold() for term in terms):
            continue
        found = True
        print(f"[entry {index}, turn {turn if turn is not None else 'unknown'}] {entry}")
    if not found:
        print("No matching entries.")


if __name__ == "__main__":
    main()
