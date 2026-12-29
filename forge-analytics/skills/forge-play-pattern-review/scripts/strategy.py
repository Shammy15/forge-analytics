#!/usr/bin/env python3
"""Summarize deck actions across replay files, retaining zero-action pilots."""

import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import re
from statistics import median

# Only count explicit, single-card returns with a matching battlefield entry.
TURN = re.compile(r"^Start turn (\d+)\s+•")
RETURN = re.compile(
    r"^Resolve Stack: .*?\breturn .+? \((\d+)\) from (?:the|your|a) graveyard to the battlefield\.",
    re.IGNORECASE,
)


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def games(path, skipped):
    if path.is_dir():
        path = path / "batch-summary.json"
    data = read(path)
    if "schemaVersion" in data:
        yield {"game": 1}, data
        return
    if "batchSchemaVersion" not in data:
        raise ValueError("expected a replay or batch-summary.json")
    for game in data["games"]:
        label = f"{game['lineup']}/{game['game']}"
        if game.get("error") or not game.get("replay") or game.get("incompleteMetrics"):
            skipped.append(label)
            continue
        result = read(path.parent / game["replay"])
        if result["seed"] != game["seed"]:
            raise ValueError(f"{label} replay seed differs from batch")
        yield game, result


def direct_returns(result, entries, casts):
    """A lower bound. Exclude same-turn casts and ambiguous repeated entries."""
    if not result.get("gameLog") or "battlefieldEntries" not in result:
        return None
    turn = None
    resolved = Counter()
    for line in result["gameLog"]:
        marker = TURN.match(line)
        if marker:
            turn = int(marker[1])
        match = RETURN.match(line)
        if match and turn is not None:
            resolved[turn, int(match[1])] += 1
    if turn is None:
        return None
    cast_keys = {(c["gameTurn"], c["cardId"]) for c in casts}
    keys = Counter((e["gameTurn"], e["cardId"]) for e in entries)
    returns = []
    for entry in entries:
        key = entry["gameTurn"], entry["cardId"]
        if not entry["token"] and key not in cast_keys and keys[key] == resolved[key] == 1:
            returns.append(entry)
    return returns


def starting_states(result, seat):
    return {t["gameTurn"]: next(s for s in t["seats"] if s["seat"] == seat)
            for t in result.get("turnStates", []) if t["boundary"] == "START"}


def summarize(result, seat, watched):
    number = seat["seat"]
    casts = [c for c in result["casts"] if c["seat"] == number]
    entries = [e for e in result.get("battlefieldEntries", []) if e["seat"] == number]
    starts = starting_states(result, number)
    own = {t["gameTurn"]: i for i, t in enumerate(
        (t for t in result.get("turnActivity", []) if t["activeSeat"] == number), 1)}
    row = {"seat": number, "won": seat["won"], "ownTurns": seat.get("ownTurns"),
           "profile": seat.get("aiProfile"), "search": result.get("aiSearchMode"),
           "spells": len(casts), "origins": dict(Counter(c["origin"] for c in casts))}
    for zone in ("Exile", "Graveyard"):
        actions = [c for c in casts if c["origin"] == zone]
        row[zone] = [[c["gameTurn"], c["card"]] for c in actions]
        if own:
            row[zone + "FirstOwnTurn"] = next((own[c["gameTurn"]] for c in actions if c["gameTurn"] in own), None)
    returns = direct_returns(result, entries, result["casts"])
    row["directReturns"] = None if returns is None else [[e["gameTurn"], e["card"]] for e in returns]
    if starts:
        present = {turn for turn, state in starts.items()
                   if any(p["card"]["commander"] and p["card"]["ownerSeat"] == number
                          and not p["phasedOut"] for p in state["battlefield"])}
        row["exileByCommanderAtStart"] = dict(Counter(
            "present" if turn in present else "absent" if turn in starts else "unknown"
            for turn, _ in row["Exile"]))
        if own:
            row["ownStartsWithGraveyard"] = sum(bool(starts[t]["graveyard"]) for t in own if t in starts)
    if watched:
        row["watch"] = {}
        for name in watched:
            events = {}
            for key in ("casts", "battlefieldEntries", "triggerResolutions", "battlefieldExits"):
                if key in result:
                    events[key] = [e["gameTurn"] for e in result[key] if e["seat"] == number
                                   and e["card"].casefold() == name.casefold() and not e.get("fizzled")]
            ids = {e["cardId"] for e in entries if e["card"].casefold() == name.casefold()}
            if "attacks" in result and "battlefieldEntries" in result:
                events["attacks"] = [a["gameTurn"] for a in result["attacks"]
                                     if a["seat"] == number and a["cardId"] in ids]
            if starts:
                events["handAtOwnStart"] = [t for t in own if t in starts and any(
                    c["name"].casefold() == name.casefold() for c in starts[t]["hand"])]
            if any(events.values()):
                row["watch"][name] = events
    return row


def aggregate(rows):
    totals = {"games": len({r["game"] for r in rows}), "pilots": len(rows), "wins": sum(r["won"] for r in rows),
              "spells": sum(r["spells"] for r in rows)}
    for action in ("Exile", "Graveyard", "directReturns"):
        observed = [r for r in rows if r[action] is not None]
        counts = [len(r[action]) for r in observed]
        if not counts:
            continue
        totals[action] = {"coveredPilots": len(counts), "total": sum(counts),
                          "zeroPilots": counts.count(0), "singleActionPilots": counts.count(1), "median": median(counts),
                          "repeatPilots": sum(n >= 2 for n in counts),
                          "activeTurns": sum(len({t for t, _ in r[action]}) for r in observed)}
    if any("exileByCommanderAtStart" in r for r in rows):
        context = Counter()
        for row in rows:
            context.update(row.get("exileByCommanderAtStart", {"unknown": len(row["Exile"])}))
        totals["exileByCommanderAtStart"] = dict(context)
    return totals


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("path", type=Path, help="replay, batch directory or batch-summary.json")
    parser.add_argument("--deck", help="exact deck name or SHA-256, including all matching seats")
    parser.add_argument("--seat", type=int, help="seat number, defaults to focus seat unless --deck is used")
    parser.add_argument("--watch", action="append", default=[], help="exact card name, repeat for other cards")
    args = parser.parse_args()
    groups = defaultdict(list)
    skipped = []
    try:
        for game, result in games(args.path, skipped):
            label = f"{game.get('lineup', 1)}/{game['game']}"
            if result.get("incompleteMetricsReasons") or "casts" not in result:
                skipped.append(label)
                continue
            for seat in result["seats"]:
                deck = seat["deck"]
                if args.deck and args.deck.casefold() not in (deck["name"].casefold(), deck["sha256"]):
                    continue
                target = args.seat
                if target is None and not args.deck:
                    target = result["focusSeat"]
                if target is not None and seat["seat"] != target:
                    continue
                row = summarize(result, seat, args.watch)
                row.update(game=label, seed=result["seed"])
                groups[deck["name"], deck["sha256"]].append(row)
    except (OSError, ValueError, KeyError) as error:
        parser.error(str(error))
    if not groups:
        parser.error("no matching complete replay seats with cast data")
    output = [{"deck": name, "sha256": digest, "summary": aggregate(rows), "pilots": rows}
              for (name, digest), rows in groups.items()]
    print(json.dumps({"skippedGames": skipped, "decks": output}, indent=2))


if __name__ == "__main__":
    main()
