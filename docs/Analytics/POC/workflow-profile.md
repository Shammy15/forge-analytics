# Where Commander simulation time goes

**Most elapsed gameplay time is inside AI priority decisions.** The main game thread spends part of that time waiting for candidate evaluation on a separate thread. State-based and continuous-effect checks also show up in CPU samples. The profile separates these costs so that time spent waiting for active AI work is counted only once.

## What was measured

This profile follows the [worker throughput benchmark](benchmark.md). It uses the same four precons and Forge’s `Default` heuristic AI, with seeds 123, 124, and 125 in one JVM. Those seeds cover the original POC game, a fast game, and the slowest completed game in the one-worker benchmark. Each game uses a fresh match. The analytics collector and Markdown game exports are disabled.

Temporary instrumentation measures wall time around `Match.startGame()` and around the AI callbacks for choosing a spell, ability, land play, or pass, declaring attackers or blockers, and applying the selected action. A thread CPU timer measures CPU time for the gameplay thread. Java Flight Recorder samples stack traces and records pauses and blocking events. The instrumentation delegates to Forge’s existing AI and rules implementation.

## Where the calls happen

Forge’s phase loop checks state-based effects, dispatches the priority event, and calls the current controller directly. A null result is a pass. With a play selected, Forge applies the action, updates state, and continues cycling priority. Once the remaining players pass, it resolves the stack or moves to the next phase. Those operations are synchronous in the headless run. Rules can also be evaluated inside a decision when the AI tests legality, makes targets, or figures out whether it can pay a cost. [Priority and phase loop](../../../forge-game/src/main/java/forge/game/phase/PhaseHandler.java) · [AI controller entry points](../../../forge-ai/src/main/java/forge/ai/PlayerControllerAi.java)

## Elapsed time by seed

| Seed | Total gameplay | Priority decisions | Attack + block choices | Apply chosen plays | Outside these callbacks | Priority calls returning pass |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 123 | 36.73 s | 26.00 s (71%) | 3.00 s | 0.77 s | 6.96 s | 2,638 / 2,764 |
| 124 | 10.50 s | 6.49 s (62%) | 0.59 s | 0.40 s | 3.01 s | 2,384 / 2,488 |
| 125 | 136.57 s | 102.60 s (75%) | 20.65 s | 1.79 s | 11.54 s | 6,508 / 6,874 |

“Outside these callbacks” is the remaining wall time. It includes rule checks, stack resolution, phase changes, setup inside the match, and other controller callbacks. The longest profiled game ran beyond the throughput benchmark’s 120-second per-game limit. The profiling harness allowed it to finish. That replay ended with seat 3 winning on turn 157. The earlier one-worker benchmark had seat 4 winning on turn 160. The cause of the difference is unverified, which limits direct timing comparisons between the two runs.

## What the main thread waited for

| Seed | Game-thread CPU time | Parked in the AI evaluation wait | Mulligan sleeps | JVM garbage collection pauses |
| ---: | ---: | ---: | ---: | ---: |
| 123 | 15.03 s | 20.60 s | 0.00 s | 0.34 s |
| 124 | 5.16 s | 3.31 s | 0.31 s | 0.22 s |
| 125 | 78.20 s | 51.29 s | 0.41 s | 1.87 s |

These columns and the callback table describe overlapping portions of the same elapsed time. JFR collected waits lasting at least 1 ms. Almost all recorded parking on the game thread was inside `AiController.chooseSpellAbilitiesToPlayFromList()`. It starts a new `Game AI Eval` thread for each candidate-list evaluation and blocks on `FutureTask.get()` under the AI’s deadline. While the game thread is parked, the evaluation can still be working on the other thread. The explicit sleeps came from the 100 ms delay in the mulligan routine. [Candidate evaluator](../../../forge-ai/src/main/java/forge/ai/AiController.java#L3527) · [Mulligan routine](../../../forge-game/src/main/java/forge/game/mulligan/AbstractMulligan.java#L42)

## Thread handoff versus evaluation work

A follow-up probe timed the evaluator directly using an instrumented copy of `AiController` in a temporary classpath. It measured the interval from immediately before `Thread.start()` to entry into the evaluator, then wall time and CPU time inside the evaluator. The game-thread wait is measured from after the thread starts until `FutureTask.get()` returns. The intervals overlap.

| Seed | Evaluator tasks | Total thread handoff | Evaluator wall time | Evaluator CPU time | Game-thread wait |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 123 | 2,535 | 0.270 s | 22.566 s | 21.513 s | 22.764 s |
| 124 | 2,313 | 0.172 s | 3.167 s | 2.977 s | 3.300 s |

In these two games, the evaluator spent about 94–95% of its measured wall time on CPU. The measured handoff cost was much smaller. It excludes constructing the `Thread` and `FutureTask` and should be read as dispatch latency. Seed 125 exceeded the follow-up probe’s 265-second process limit, so the table covers only the two completed probes. The earlier JFR recording still contains a completed seed 125 game.

## CPU work and passes

Main-thread stack samples repeatedly hit continuous-effect checks and card-property tests. `GameAction.checkStaticAbilities()` appeared on 549 of 1,166 samples in seed 123, 76 of 457 in seed 124, and 710 of 6,421 in seed 125. These counts are inclusive of callers and describe sampled stacks rather than exact CPU durations. Seed 125 also spent 20.65 seconds of elapsed time deciding attacks and blocks. [Static ability checks](../../../forge-game/src/main/java/forge/game/GameAction.java#L1146) · [Card property tests](../../../forge-game/src/main/java/forge/game/card/CardProperty.java)

A separate seed 123 probe split priority callbacks by their result. The 2,638 calls that returned a pass took 25.94 seconds of priority wall time. The 126 calls that selected an action took 1.17 seconds. Together they used 4.69 seconds of main-thread CPU. Passing can be expensive because the AI can evaluate candidate plays before rejecting them.

The evaluator-thread samples point to the candidate checks themselves. `canPlayAndPayFor()` appeared on 1,624 of 1,642 evaluator samples in seed 123, 267 of 284 in seed 124, and 3,890 of 4,054 in seed 125. The samples also include mana calculations, property and type checks, and replacement-effect lookups. The first optimization target is the repeated candidate evaluation that ends in a pass. Measure which legality, mana, and effect checks repeat across priority windows before changing the evaluator’s threading or rules behavior. [Candidate evaluation](../../../forge-ai/src/main/java/forge/ai/AiController.java#L3621) · [Mana evaluation](../../../forge-ai/src/main/java/forge/ai/ComputerUtilMana.java)
