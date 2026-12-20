# Forge Analytics

The CLI runs one headless four-AI Commander game and writes a versioned JSON result for the whole table. Choose the seat whose deck you want to study with the `focus-seat` argument. See [ADR 003](../docs/Analytics/adr-003-single-game-analytics) for the implementation boundary and [ADR 002](../docs/Analytics/adr-002-batch-runner-poc) for the planned batch runner.

## Build and run

From the repository root with a Java 17 or newer JDK and Maven:

```sh
mvn -pl forge-analytics -am -DskipTests package

lineup=forge-gui/res/quest/commanderprecons
profile_home=$(mktemp -d)
java -Duser.home="$profile_home" \
  -jar forge-analytics/target/forge-analytics-2.0.17-SNAPSHOT-jar-with-dependencies.jar \
  forge-gui 123 2 "$profile_home/game-123.json" \
  "$lineup/Heavenly Inferno [COM] [2011].dck" \
  "$lineup/Devour for Power [COM] [2011].dck" \
  "$lineup/Political Puppets [COM] [2011].dck" \
  "$lineup/Counterpunch [COM] [2011].dck"
```

The example uses the checkout's matching `forge-gui` resources and an isolated profile on macOS and Linux. On Windows, Forge resolves its profile through `APPDATA` and `LOCALAPPDATA`. Use the jar name for your build version. The output path needs an existing parent directory and a new filename. The 120-second game limit exits with code 124 on timeout. Successful completion writes one JSON document.

The deck arguments are in seat order. Append four profile names in the same order to configure the AI, for example `Default Reckless Default Default`. The default is `Default` for every seat. Unknown profiles and decks that fail Forge's Commander conformance checks are rejected before the game starts.

## Read the result

The result includes the seed, focus seat, starting seat, winner or draw, game end reason, final game turn, and elapsed match time. Each seat has its deck file and content hash, AI profile and profile file hash, outcome, damage dealt to other players, damage taken, cards drawn, land plays, and turn counters.

- `lossGameTurn` comes from the first observation of a loss on the shared turn timeline. A loss first seen as the next turn starts is attributed to the preceding turn. A draw can have a null winner even when some seats have individual loss reasons.
- `completedOwnTurns` includes turns that reached the next turn while the seat was still alive. The landless and empty-hand counters use that denominator. A turn without a land play can include either an unavailable land or a land the AI chose to hold.
- A `null` counter accompanied by `incompleteMetricsReasons` means the collector lacks a reliable total. A game restart or a snapshot restore can invalidate the observed history. The game outcome remains useful in those cases.

The Forge version string comes from the runtime build. For comparisons, retain the matching checkout revision and resources with your input deck files. Use the [POC](../docs/Analytics/POC/README.md) for a detailed Markdown report on a specific seed.

## Run the focused tests

```sh
mvn -pl forge-analytics -am -Dtest=ForgeGameMetricsTest -Dsurefire.failIfNoSpecifiedTests=false test
```
