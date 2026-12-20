# Forge’s AI engine

Forge’s AI is game-playing code built around heuristics, with optional search. It makes decisions through the same player-controller interface the rules engine uses to ask a human player for input. A four-player Commander simulation uses four controllers in one live game. Search inside an AI decision may create additional game copies.

## Follow a decision through the code

1. `SimulateMatch` loads each deck and creates a `RegisteredPlayer`. For Commander it uses `RegisteredPlayer.forCommander`, then attaches an AI lobby player. The lobby player represents the participant and carries the selected profile.
2. `LobbyPlayerAi` creates the live `Player` and attaches `PlayerControllerAi`. Think of `PlayerController` as the abstract base class for a strategy behind a common interface. It covers decisions such as mulligans, priority, attacking, and blocking.
3. `PlayerControllerAi` delegates many decisions to `AiController`. `AiController` evaluates plays and delegates combat to classes such as `AiAttackController` and `AiBlockController`.
4. For decisions specific to a spell effect, `SpellApiToAi` maps an `ApiType` to a `SpellAbilityAi` implementation. For example, `CounterAi` helps decide whether to spend a counterspell. The game module handles the rules and resolution of the selected play.

[Simulation entry point](../../../forge-gui-desktop/src/main/java/forge/view/SimulateMatch.java) · [AI lobby player](../../../forge-ai/src/main/java/forge/ai/LobbyPlayerAi.java) · [Player controller](../../../forge-ai/src/main/java/forge/ai/PlayerControllerAi.java) · [AI controller](../../../forge-ai/src/main/java/forge/ai/AiController.java) · [Effect-to-AI mapping](../../../forge-ai/src/main/java/forge/ai/SpellApiToAi.java)

## AI profiles and personas

The simulator’s `-a` option applies profiles in the same order as the decks. Profiles are `.ai` text files under `forge-gui/res/ai`. `AiProfileUtil` loads them at startup, looks up settings for the player’s active profile, and falls back to defaults in `AiProps` where appropriate. The bundled `Default`, `Cautious`, and `Reckless` profiles make convenient starting points. For example, `Reckless` enables `PLAY_AGGRO` and sets `CHANCE_TO_ATTACK_INTO_TRADE` to 100 for decisions that consult that setting.

With `-mc on`, the CLI enables the optional Flat Monte Carlo decision path. Where that path applies, `FlatMonteCarloPicker` scores candidate plays and can compare developing the board with passing. `FLAT_MC_CONSIDER_HOLDING` enables consideration of holding in applicable main-phase decisions. `FLAT_MC_HOLD_MANA_WEIGHT` scales the scoring bonus for leaving mana available for options such as counterspells, instant-speed removal, and flash creatures. Heuristic paths still handle decisions outside the search, so a profile setting can have a narrower effect than its name suggests.

[Profiles](../../../forge-gui/res/ai) · [Profile loader](../../../forge-ai/src/main/java/forge/ai/AiProfileUtil.java) · [Profile settings](../../../forge-ai/src/main/java/forge/ai/AiProps.java) · [Flat Monte Carlo picker](../../../forge-ai/src/main/java/forge/ai/simulation/FlatMonteCarloPicker.java)

## What this means for analytics

- Treat the deck, persona, and search mode as separate inputs. Record the profile selected for each seat and enough information to recover its settings. A profile name can refer to different settings across Forge versions.
- Keep all profiles fixed for a deck comparison. For persona comparisons, hold the lineup fixed and change one seat’s profile. Alongside outcomes, measure a behavior the profile is intended to affect, such as attacks into possible trades or unused mana with a castable instant in hand.
- Instrument the actual game created for the batch. AI rollouts score hypothetical plays, and their damage, draws, and wins would contaminate the batch if counted as played games.
- Start from the heuristic mode to establish throughput. Compare search modes in the same four-player lineup before deciding how many games to run. The repository’s `FlatMonteCarloCommanderTest` demonstrates Commander-specific AI behavior in a two-player fixture. A four-player batch is a separate validation case.

[Commander AI test](../../../forge-gui-desktop/src/test/java/forge/ai/FlatMonteCarloCommanderTest.java) · [Game history and events](game-state-and-history.md)
