# Getting started in the Forge repository

Start with the existing `sim` command and follow one four-player Commander game from deck loading to `GameOutcome`. The runner already does the setup that a first analytics prototype needs. The project task is to observe games, export consistent measurements, and control what varies between runs.

## Repository map for a C# developer

| Module | Where it fits |
| --- | --- |
| `forge-core` | Shared data and utilities such as cards, deck lists, and randomness. |
| `forge-game` | The rules engine and live domain model. Start with `Match`, `Game`, `GameAction`, and `PhaseHandler` to follow game setup, phases, and priority. |
| `forge-ai` | Player controllers and decision logic, including optional search and the per-ability AI. |
| `forge-gui` | Shared application setup and resources used by the clients. The command-line simulator still uses `FModel` initialization for resources and preferences. |
| `forge-gui-desktop` | Desktop entry point, headless `sim` runner, and integration test fixtures worth reusing for analytics. |

The root `pom.xml` is the closest equivalent to a solution-level build configuration. Each module has its own POM with dependencies and build configuration, similar to a `.csproj`. Source and tests live under `src/main/java` and `src/test/java`. `TestNG` supplies the desktop test lifecycle and assertions. Java `record` types in the event package are useful to read as named data carriers. Their component references can still point to mutable objects, so snapshot the values an export needs during the callback.

[Root Maven configuration](../../../pom.xml) · [Desktop Maven configuration](../../../forge-gui-desktop/pom.xml) · [Desktop entry point](../../../forge-gui-desktop/src/main/java/forge/view/Main.java) · [Phase handler](../../../forge-game/src/main/java/forge/game/phase/PhaseHandler.java)

## Run and inspect one game

The Maven build targets Java 17, and the repository’s test workflow uses Java 17 and 21. Check `java -version` and `mvn -version` so you know which JDK Maven is using. With a Forge desktop distribution and its resources in place, run the command below. Replace the paths and filenames with four actual Forge `.dck` files in the same directory.

```sh
java -jar forge.jar sim -f Commander -D /absolute/path/to/decks \
  -d deck-a.dck deck-b.dck deck-c.dck deck-d.dck \
  -a Default Default Default Default -n 1 -s 123 -mc off
```

Leave quiet mode off for the first run to see log output. `-q` reduces what the CLI prints. If debugging from an IDE, set a breakpoint in `SimulateMatch.simulateSingleMatch`, then follow `Match.startGame`, `PhaseHandler`, and `Game.setGameOver`. For a controlled rules scenario, the desktop `BaseGameSimulationTest` fixture shows how to run a scripted game and assert its winner and final turn. The sample command is based on the CLI source and was not executed for these notes.

[CLI examples](../../AI.md) · [CLI implementation](../../../forge-gui-desktop/src/main/java/forge/view/SimulateMatch.java) · [Test workflow](../../../.github/workflows/test-build.yaml) · [Game simulation test fixture](../../../forge-gui-desktop/src/test/java/forge/gamesimulationtests/BaseGameSimulationTest.java)

## Questions to settle in the first prototype

1. **Do the counts match a known sequence?** Start with one game’s outcome and one seat’s draw or damage count. Use a controlled fixture to check what happens when a draw is replaced, damage is prevented, or a player is eliminated before the game ends.
2. **Can a single game be repeated independently?** The CLI seeds `MyRandom` once for the run. `MyRandom` uses an inheritable thread-local source. An analytics runner can assign and record a seed per game inside its worker, then check whether fixed inputs reproduce the chosen metrics. Record engine version, card data, AI profiles, and search settings. Search budgets and timeouts are additional sources of variation to test.
3. **What happens when a game times out?** `TimeLimitedCodeBlock` requests thread interruption through `Future.cancel(true)`. Cancellation depends on the game code responding to interruption. Check that timed-out workers stop before reusing their state, and record their status independently of the in-game outcome.
4. **Where does runtime go?** Measure a sequential batch with the heuristic AI first. The CLI creates an executor for each timed game, and `Match.startGame()` calls `System.gc()` after a game. Measure the costs of startup, gameplay, and export separately before deciding whether to run games concurrently or in separate processes.
5. **Is the comparison balanced?** Record seating and actual starting player. Rotate or balance positions when comparing deck revisions, and account for games in which a player is eliminated early. Report sample sizes and timeout counts alongside win rates so long or difficult matchups remain visible.

[Random source](../../../forge-core/src/main/java/forge/util/MyRandom.java) · [Timeout helper](../../../forge-gui-desktop/src/main/java/forge/view/TimeLimitedCodeBlock.java) · [Match lifecycle](../../../forge-game/src/main/java/forge/game/Match.java)

## Related notes

- [AI engine and personas](ai-engine.md)
- [Card data and deck files](card-data.md)
- [Game state and history](game-state-and-history.md)
- [ADR 001](../adr-001-analytics-design)
