# Forge Analytics

The CLI runs one headless four-AI Commander game and writes a versioned JSON result for the whole table. Give it the deck you want to study with `--target-deck` and the three opposing decks with `--opponent-deck`. All four seats use Forge's AI. See [ADR 003](../docs/Analytics/adr-003-single-game-analytics) for the implementation boundary and [ADR 002](../docs/Analytics/adr-002-batch-runner-poc) for the planned batch runner.

## Run from Forge desktop

Select **Analytics** in the Home sidebar between **Rogue Commander** and **Game Settings**. The Forge menu also opens this screen. Select a seat on the left, then use the Play Mode deck browser on the right to choose a saved Commander deck or a precon. Use **Browse** to load a separate deck file for the selected seat. Select the AI profiles, search mode and seed, then choose **Single game** and click **Run**. The optional name field lets you label a game or batch. Leave it empty to use the first deck, run type and timestamp. Forge writes results to the active profile’s `analytics` directory and requires a new name for each save. Forge stays usable while the game runs and shows the results on completion.

Use **Open results** to search saved games and batches by name. Select a row and click **Open** or double-click it. Use **Browse files** for a game JSON, batch folder or summary elsewhere. For an external batch, enter a name and click **Save batch** to copy its summary, replays and deck snapshots into your library. **Overview** displays a seat comparison and the origin of spells cast. Use **Stats**, **Turn activity** and **Game log** to inspect the game, sort turns and jump to an entry. **New run** returns to the setup form.

**Key Plays** on the game and batch overviews lists the selected seat’s winning turns and any turn with at least three cards drawn, three spells cast or ten damage dealt to players. Actions on opponents’ turns count. Overlapping milestones appear together, with wins first. Click a game and turn number to open that turn in **Turn activity**. **Watch play** opens the recording at the first qualifying moment or the beginning of a winning turn. Older recordings with only snapshots open at the saved turn boundary. New batches include these highlights in the summary. Older batches load them from their individual game files in the background.

**Watch replay** opens Forge’s match screen at the first recorded position. In **Turn activity**, select a row and click **Watch selected turn** to start playback at that turn. **View selected turn in log** jumps to the corresponding text entry. Click **Next step** to advance one group of game events, or **Close** to return to Analytics. New desktop runs save a Forge recording beside each JSON result, such as `game-03.json.frp`. Keep both files together to retain action-by-action playback. The recording follows the game's focus seat. The analytics seat selector changes the statistics view.

Older JSON results with turn snapshots support **Watch turns**. **Next turn** advances to the next saved turn boundary or final position. These snapshots contain the battlefield, hands, life totals, graveyards, command zones and floating mana. Library and exile counts are marked unknown. To try step-by-step playback, open the individual game and choose **Build replay**. Forge reruns that game with its saved seed, deck files and AI profiles. It saves a recording beside the JSON only if the game matches, then opens playback at the selected turn or the beginning. Games saved without recordings or turn snapshots can still be inspected in the results viewer.

Version 1 files have the stats only. Version 2 and later files include a game log. Version 3 records the chosen AI search mode. Version 4 adds structured turn activity, spell casts and nonland battlefield entries. Use **Turn activity** to sort a seat’s turns, see its peak activity and longest quiet stretches, and jump to a selected turn in the log. New runs include snapshots at each turn boundary and when the game ends. These show each seat’s battlefield, full hand, floating mana, and potential battlefield mana sources. Start-of-turn snapshots are taken before untap. Potential sources show their abilities and may still require activation costs or meet other restrictions.

Use **10 games with this lineup** to repeat the four selected seats, or **10 mirrors per selected deck** to run each selected deck and profile across all four seats. A mirror batch can use one to four deck selections. The seed is used for the first game and derives the same remaining seed panel for each lineup. Forge creates a folder with the batch name and saves copies of its input decks, the individual game JSON files, and a progressively updated `batch-summary.json`. The batch overview shows win rate, outcomes, highlights and a chart of each game. Select a bar to locate that game in **Games**. Double-click a row or use **Game details** to inspect it. Select **Watch replay** to open the match screen. Switch lineups and seats to compare results. Random-opponent batches show the target in the overview. Batch workers run in the background. A match that hits the standard engine deadline is retried once on the same seed with a six-minute game deadline. Failed games stay visible in the summary, and games with incomplete metrics are excluded from metric totals.

Choose **40 games vs random saved decks** to test one target against a changing pod. Select the target deck and profile in seat 1. Each game draws three distinct valid lists from the saved Commander folder, including subfolders, with Default AI. A list can appear again in another game. The target, duplicate lists and matching copies of bundled Commander precons are excluded by commander and main-deck card counts. At least three eligible opponents are required. With the same saved library and seed, Forge draws the same opponents. The saved files retain each actual matchup and seed for replay.

Batch summary version 3 includes the matchup for each game and per-seat commander trigger counts by execution key or trigger type. In random-opponent mode, lineup totals and commander windows cover the target only. The summary records the target's wins, damage, first commander entry in own turns, and resolved commander triggers for each game. The individual replays still cover every seat.

Version 5 exports structured battlefield exits, commander flags on entries, declared attacks, damage to players, trigger resolutions and mana production. Spell casts include the amount paid using token-sourced mana. Declared attacks exclude creatures put onto the battlefield attacking. Player combat damage still counts those creatures when they hit a player. Mana produced and mana paid for spells are separate counts. The batch measures recorded actions. Commander-specific payoff definitions and unchosen legal or affordable plays require additional analysis.

Version 6 adds structured turn-boundary and game-end state for all seats. Each snapshot includes battlefield objects and their status, hands, graveyards, command zones, floating mana, potential mana abilities, and Forge's commander combat damage totals per defending player. A start snapshot also identifies the preceding completed turn when applicable, so it can serve as that turn's end state. Events include phase, and trigger resolutions identify the script's description and execution key when available.

Batch summary version 2 counts alternative casts by mode and groups completed own turns by commander presence. A zone change or different commander IDs across boundaries counts as a transition. Presence on both boundaries is an observation, since effects and control can change within a turn. Potential mana abilities describe visible sources after basic tap filters. They are insufficient to prove an action is legal or affordable. Windows exclude partial turns and seats eliminated by the end boundary.

## Build and run

Run the example from the repository root with a Java 17 or newer JDK and Maven. Arthur Marigold Knight is the target against Eshki, Green Goblin, and Teval.

```sh
mvn -pl forge-analytics -am -DskipTests package

lineup="$HOME/Library/Application Support/Forge/decks/commander"
profile_home=$(mktemp -d)
java -Duser.home="$profile_home" \
  -jar forge-analytics/target/forge-analytics-2.0.17-SNAPSHOT-jar-with-dependencies.jar \
  --assets forge-gui --seed 123 --output "$profile_home/arthur-123.json" \
  --target-deck "$lineup/Arthur Marigold Knight.dck" \
  --opponent-deck "$lineup/Eshki.dck" \
  --opponent-deck "$lineup/Green Goblin.dck" \
  --opponent-deck "$lineup/Teval.dck"
```

On macOS, `lineup` points to Forge's default saved Commander deck folder. Adjust it if your decks are stored elsewhere. The example uses the checkout's matching `forge-gui` resources and an isolated profile on macOS and Linux. On Windows, Forge resolves its profile through `APPDATA` and `LOCALAPPDATA`. Use the jar name for your build version. The output path needs an existing parent directory and a new filename. The 120-second game limit exits with code 124 on timeout. Successful completion writes one JSON document.

The target defaults to seat 1. Use `--target-seat` to place it in a different seat. The opponents fill the remaining seats in command-line order. Use `--target-profile Reckless` to change the target's AI, and repeat `--opponent-profile` three times to change opponent profiles in their supplied order. Every seat defaults to `Default`. Unknown profiles and decks that fail Forge's Commander conformance checks are rejected before the game starts.

Use `--ai-search heuristic` to retain the original analytics behavior. Use `--ai-search flat-monte-carlo` to enable Forge’s desktop search configuration, subject to each seat’s profile and the search eligibility for each decision. The mode applies to the whole game. Search uses time budgets and can take longer than heuristic play. To inspect decisions from the CLI, pass `-Dflatmc.veto=true` to Java before `-jar` and capture stderr.

## Supply your own decks

Pass local file paths for each deck. Forge's bundled precons are ordinary `.dck` files, and your own files can live in any directory.

- **Forge deck file**. Open Forge's **Commander Deck Editor**, choose **Import Deck**, paste the list, and save it. Use **Save Deck As** to put a `.dck` file in a folder you choose. You can also pass an existing saved `.dck` directly. By default on macOS, Commander decks are under `~/Library/Application Support/Forge/decks/commander`. Forge's profile settings can change that location. Use an absolute path to the `.dck` if you run analytics with an isolated profile as shown above. [Forge deck editor](../forge-gui-desktop/src/main/java/forge/screens/deckeditor/controllers/CCurrentDeck.java) · [Forge data paths](../forge-gui/src/main/java/forge/localinstance/properties/ForgeProfileProperties.java)
- **Plain text deck list**. Pass a local UTF-8 `.txt` with an explicit `Commander` section and a `Deck` or `Main` section. Use lines such as `1 Isamaru, Hound of Konda` under `Commander` and `99 Plains` under `Deck`. The CLI uses Forge's deck recognizer and reports unrecognized entries so you can correct the source list. [Forge deck recognizer](../forge-core/src/main/java/forge/deck/DeckRecognizer.java)

## Read the result

The result includes the seed, focus seat, starting seat, winner or draw, game end reason, final game turn, and elapsed match time. Each seat has its deck file and content hash, AI profile and profile file hash, outcome, damage dealt to other players, damage taken, cards drawn, land plays, and turn counters.

- `lossGameTurn` comes from the first observation of a loss on the shared turn timeline. A loss first seen as the next turn starts is attributed to the preceding turn. A draw can have a null winner even when some seats have individual loss reasons.
- `completedOwnTurns` includes turns that reached the next turn while the seat was still alive. The landless and empty-hand counters use that denominator. A turn without a land play can include either an unavailable land or a land the AI chose to hold.
- A `null` counter accompanied by `incompleteMetricsReasons` means the collector lacks a reliable total. A game restart or a snapshot restore can invalidate the observed history. The game outcome remains useful in those cases.

Turn activity includes actions on every player's turn. The final row may cover a partial turn. Quiet stretches count completed own turns for seats still in the game at the boundary. Draws exclude cards moved to hand without drawing. Entries and exits exclude lands, and token entries are included in the entry count. Interaction counts non-fizzled actions targeting an opposing permanent or spell. It does not count untargeted sweepers or measure whether the target was successfully removed. Snapshot restores or restarts suppress the structured activity when the observed history is unreliable.

The Forge version string comes from the runtime build. For comparisons, retain the matching checkout revision and resources with your input deck files. Use the [POC](../docs/Analytics/POC/README.md) for a detailed Markdown report on a specific seed.

## Run the focused tests

```sh
mvn -pl forge-analytics -am -Dtest=GameArgumentsTest,ForgeCommanderTest -Dsurefire.failIfNoSpecifiedTests=false test
```

For local changes to Forge’s decision-making and their upgrade regressions, see the [AI patch ledger](../docs/Analytics/ai-patches.md).

The focused suite includes fixed-board regressions for Arthur's group attack and end-of-combat blink. See the [AI patch ledger](../docs/Analytics/ai-patches.md) for the original replay scenarios.

### Modal commander face preference

Set `MODAL_COMMANDER_FACE_PREFERENCE=front` or `MODAL_COMMANDER_FACE_PREFERENCE=back` in a custom `forge-gui/res/ai/*.ai` profile and select that profile for the seat. The default, `none`, uses normal AI selection. Forge prioritizes the specified spell face from the command zone and waits for it when it is unaffordable. During that wait, the AI can play lands, ramp, and make other plays. The setting applies on recasts. A setting that points to a land face leaves normal play in effect.
