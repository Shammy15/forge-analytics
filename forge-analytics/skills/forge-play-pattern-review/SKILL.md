---
name: forge-play-pattern-review
description: Review how consistently a Forge Commander deck executes its strategy using a deck list, saved analytics JSON, a batch, or a reproducible game. Use for unfamiliar decks, strategy-specific statistics, missed plays, commander dependence, and AI regressions.
---

# Review Forge Commander play patterns

Start with what the deck is trying to accomplish. Measure the actions that advance that plan across all pilots, including games where the commander never entered. Then investigate how the commander contributed and where the AI missed a line.

## Form hypotheses from the deck

1. Use the user's stated goal when available. Otherwise inspect the main deck before interpreting the commander. Check the deck hash against the per-seat metadata and identify repeated effects, unique targets, and cards that connect them. Read the relevant scripts in `forge-gui/res/cardsfolder` to distinguish similar effects. If the list is missing, label the plan inferred from observed cards as tentative.
2. Identify setup, the action the deck wants to repeat, its payoff, and what it can do when disrupted. Name several cards supporting each proposed plan. Test whether those cards still point to the same goal with the commander removed. A commander may supply access, multiply a payoff, finish a game, or provide colors. Keep credible secondary plans visible.
3. Choose a measurable action and a failure condition for each supported plan **before** checking commander triggers. Ask what a game with zero executions looks like. Treat an inferred opening or face preference as a hypothesis until confirmed. When the user asks about a particular play, also check the actual timing, costs, and restrictions.

## Measure the deck across the sample

Use [strategy examples](references/strategies.md) to select indicators that fit the list. Run this from the skill directory on one replay or a batch folder. The default is the focus seat. Use `--deck` with an exact name or hash to include every matching pilot, especially in mirrors. Add `--seat` to narrow the selection. Use repeated `--watch` flags for the deck's enablers and payoffs.

```sh
python3 scripts/strategy.py "$batch" --deck "Fire Lord Zuko" --watch "Party Thrasher" --watch "Wild Wasteland"
python3 scripts/strategy.py "$result" --seat 4 --watch "Dread Return"
```

The script groups deck revisions and reports each pilot, including zero-action games. `Exile` and `Graveyard` count casts by origin. `directReturns` is a lower bound from explicit graveyard-to-battlefield resolutions matched to unique entries. The watch list gives turns in hand at own-turn starts and observed actions. Read the event records for other strategies. A missing field means coverage is unavailable.

Lead with the deck's action, its distribution and timing. Report zero, one and repeated executions per pilot, the median, first use and turns with activity. Distinguish bursts from sustained use. Compare short and long games, and separate pilots who never saw an enabler from those who held, played or lost one. Keep failed games out of the denominator and report exclusions. Check profiles, search modes and matchups before combining results.

Trace a zero-action game and a successful game through setup, access, execution and payoff. Check whether the deck kept executing after removal. Turn-start commander presence is context only. Verify mid-turn changes before attributing a play to the commander. In a mirror, count pilot-games and tables separately.

## Inspect decisions

Use `scripts/read_result.py` relative to this file to get the seed, seats, and turn span, find relevant entries, or extract the full context around a turn.

```sh
python3 scripts/read_result.py "$result"
python3 scripts/read_result.py "$result" --find "Betor, Ancestor's Voice" --find "Talisman"
python3 scripts/read_result.py "$result" --turn 25 --through 27
```

The extractor preserves the log's order and snapshots. Use structured actions where available and the prose log to investigate individual decisions. Mirror wins measure within-table outcomes. Read [Forge Analytics](../../README.md) for schema coverage and for running a game when the user supplies a deck and wants a replay. Save the Forge revision, seed, seat, profile, search mode, and deck hash when comparing runs.

For each promising decision, reconstruct the state at the actual priority window. Turn boundaries are context. A resource visible in an end-of-turn snapshot may have entered after the decision. Check zones, targets, timing, controller, available mana and colors, other costs, and relevant restrictions. Evaluate whether the alternative still works if the opponent responds or blocks. If the saved log cannot establish a prerequisite, say what is missing. A replay or fixed-board fixture can verify it with Forge's own rules and payment checks.

Count opportunities only when you can establish the prerequisites for each occurrence inspected. State the coverage and the number of verified opportunities alongside successful execution. For example, eight casts from the graveyard measure observed use. Evaluating how often a cast was missed requires knowing when it was legal, affordable, and served the deck's plan. Matched seeds help reproduce openings. Compare the actual decision state when earlier behavior or another seat's choices changed.

## Report the evidence

Summarize the deck's plan, how frequently it executed, where it stalled, and its dependence on the commander. For each suspected decision error, give the game, turn and phase if known, seat, action taken, plausible alternative, evidence for legality and payoff, and any unresolved tradeoff. Use these labels:

- **Rules or execution mismatch** when Forge's handling differs from the card's rules. If the engine handles it correctly but the AI declined, trace the AI decision instead.
- **Verified AI opportunity** when the alternative was legal, affordable, and materially advanced an identified objective. Describe the plausible downside, including what the alternative consumes.
- **Strategy preference** when the better choice depends on the user's plan, such as preferring one face of a modal commander.
- **Unverified** when timing, costs, targets, hidden information, or the deck's intended plan remain uncertain.

For a behavior worth fixing, propose one fixed-board reproduction and a negative case where the behavior should give way. Favor a reusable mechanism when the evidence supports one. Use the [AI patch ledger](../../../docs/Analytics/ai-patches.md) for prior examples and [ADR 004](../../../docs/Analytics/adr-004-play-pattern-diagnostics) for the design boundary. Apply gameplay changes when requested.
