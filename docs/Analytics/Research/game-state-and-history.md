# Game state, match history, and analytics data

Forge keeps live state for each `Game`, a log for that game, and finished-game summaries on its `Match`. The headless simulation prints results to stdout. For analytics across runs, the project will need its own durable output.

## What each object retains

| Object | Lifetime and contents |
| --- | --- |
| `Game` | One game’s live state, including players, zones, stack, phase handler, and game log. `Match.createGame()` creates a new instance. `Game.setGameOver()` assigns its outcome and adds it to the parent match for a main game. |
| `Match` | Registered players, rules, a map of finished `GameOutcome` instances keyed by game ID, and a separate `lastOutcome` reference. `getOutcomes()` returns the values of a hash map, so use a batch game index for chronological order. `Match` also tracks previously played main decks for match behavior such as sideboarding. |
| `GameOutcome` | A game summary with the final turn, end reason, winner information, and per-player statistics. `PlayerStatistics` includes opening hand size, mulligans, turns played, extra turns, and a `PlayerOutcome`. These statistics do not include a time series of draws, damage, or player eliminations. |
| `GameLog` | In-memory, human-readable entries derived from gameplay. `getAllEntries()` returns insertion order and `getLogEntries()` returns newest first. Undo can truncate the log. |
| Snapshots | Forge has state-copy and restore paths for features such as undo and AI simulation. These are runtime mechanisms. The headless runner does not write a replay archive from them. |

[Game](../../../forge-game/src/main/java/forge/game/Game.java) · [Match](../../../forge-game/src/main/java/forge/game/Match.java) · [Outcome](../../../forge-game/src/main/java/forge/game/GameOutcome.java) · [Player statistics](../../../forge-game/src/main/java/forge/game/player/PlayerStatistics.java) · [Game log](../../../forge-game/src/main/java/forge/game/GameLog.java)

## Repeating games changes the context

The CLI’s `-n` loop creates a fresh `Game` each time using the same `Match`. `Match.startGame()` passes `lastOutcome` into `GameAction.startGame()`. In the ordinary starting-player selection path Forge picks a random player for the first game and, on later games, starts the decision with the first registered player who did not win the previous game. `clearGamesPlayed()` clears the outcome map and restores decks, but leaves `lastOutcome` set. For independent games, a fresh match and registrations per game are a candidate to evaluate. Record the actual starting seat and verify that the chosen seating policy behaves as intended.

The CLI also catches timeouts and exceptions around game execution and calls `setGameOver(Draw)` in `finally`. That call leaves an existing outcome alone and can end an otherwise unfinished game as a draw. Capture execution status separately so a rules draw, a timeout, and a run error each have their own meaning in aggregate results.

[CLI loop and outcome handling](../../../forge-gui-desktop/src/main/java/forge/view/SimulateMatch.java) · [Starting-player logic](../../../forge-game/src/main/java/forge/game/GameAction.java)

## Where to observe metrics

`Game.subscribeToEvents()` registers an object with the game’s Guava event bus. Methods annotated `@Subscribe` receive events as the game posts them. `GameEventForwarder` is a useful example of a subscriber. Its buffering is specific to GUI forwarding. For analytics, subscribe to the live game before it starts, copy the scalar values needed by the collector when an event occurs, and keep disk writes out of the gameplay callbacks.

| Metric | Candidate source and what to verify |
| --- | --- |
| Final result | Read `GameOutcome` and retain the runner’s execution status. `GameEventGameOutcome` packages a summary for consumers and includes formatted strings. |
| Turn | `GameEventTurnBegan` carries the turn owner and game turn number. Per-player turns played and the game turn number answer different questions. |
| Cards drawn | Follow the resolved draw path in `Player`, which updates draw counters and runs `TriggerType.Drawn` during play. A library-to-hand move alone also catches effects that put cards into hand. Verify opening hands, draw replacements, and attempts to draw from an empty library. Engine triggers implement card rules and require care when used to locate instrumentation points. |
| Damage dealt | `GameEventPlayerDamaged` carries the target, source, amount, and combat flag. Check that the selected instrumentation captures the source controller at the moment of damage. Verify prevented damage, life loss without damage, and damage from a stolen permanent. |
| Turn lost | Inspect where `Player` records a loss and where `Game` removes the player. Cover both individual elimination during play and losses recorded when the game ends. Record the active game turn number at that point. The final outcome alone cannot recover when an earlier elimination occurred. |

Rollback can make previously observed operations provisional. Forge has a `GameEventSnapshotRestored` signal. Before relying on increment-only counters, test how the simulated game uses undo and whether counters need to roll back with state. Scope the collector to the intended game so AI copies and subgames are included only if the metric’s definition calls for them.

[Subscriber example](../../../forge-gui/src/main/java/forge/gui/control/GameEventForwarder.java) · [Game event definitions](../../../forge-game/src/main/java/forge/game/event) · [Player draw, damage, and loss logic](../../../forge-game/src/main/java/forge/game/player/Player.java)

## Records the project needs

A small export can start with three levels. Record the run configuration and provenance once, one game record per attempt, and one seat record per game and seat. Use `(run ID, game index, seat index)` to join seat metrics without relying on display names. Game records can carry the seed, actual starting seat, completion status, and final turn. Seat records can carry the deck and profile references, outcome, and measurements. Keep raw event capture available as a diagnostic option if the project needs to audit metric definitions or reconstruct a specific incident.
