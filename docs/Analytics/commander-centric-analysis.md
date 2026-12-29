# Commander-centric deck analysis

**Status** Proposed. Extends [ADR 004 — Evaluate play patterns before changing AI priorities](adr-004-play-pattern-diagnostics).

Commander decks often depend on a repeatable effect they can access from the command zone. A useful analysis should show how well the deck sets up that effect, whether the pilot uses it when available, what it produces, and how the deck plays when the commander is removed or too expensive to recast. Keep these measures alongside deck-agnostic turn activity so that a strong commander sequence and a weak fallback plan are both visible.

## Four measures

| Measure | Question | What to record |
| --- | --- | --- |
| **Setup** | Did the deck assemble what its commander needs? | Commander cast and resolution timing, commander uptime, and the resources the specific plan requires, such as a second attacker, a discard outlet, or cards in the graveyard. |
| **Opportunity** | Could the pilot use the play pattern at the relevant decision? | Legal targets and alternatives, payable costs, timing, and relevant constraints such as combat risk or reserved mana. Count distinct decisions so repeated priority passes do not inflate the denominator. |
| **Payoff** | What did the deck actually get, and how often could it repeat the sequence? | Actions taken, triggers generated and resolved, and their effects, such as creatures retained, tokens created, cards drawn, mana saved, damage dealt, or reanimation targets returned. Track repeats per pilot and per game. |
| **Resilience** | Can the deck advance after losing access to its commander? | Board development, damage, interaction, card flow, and quiet turns while the commander is absent. Track commander tax, time to recast or establish another threat, and game outcomes during the recovery window. |

Show counts and denominators together. For example, “2 of 6 verified opportunities taken” gives more information than “2 blitzes.” Report setup failures separately from declined opportunities. When a replay or probe cannot establish legality or payment at the decision, report **opportunity unknown**. A hand and mana snapshot can suggest where to look, but mana spent, changing targets, and intervening priority decisions can make that snapshot stale.

## What the investigations showed

| Commander or pattern | What to measure | Why it matters |
| --- | --- | --- |
| **Arthur, Marigold Knight** | Track legal Arthur-plus-partner attacks, Arthur triggers, and affordable blink opportunities for the temporary creature. Track whether the blink kept that creature in play. | The AI sent a lone attacker on a turn where Arthur could join against a lightly defended opponent. In another replay it blinked a different creature while Arthur’s temporary creature could have been kept. Both cases needed the exact combat or stack state. |
| **Green Goblin** | Track which face was cast, available discard outlets, and same-turn discard into a legal and affordable graveyard cast. Record the applied discount for flashback and mayhem as well as the cast itself. | The payment preview could miss the graveyard discount on Faithless Looting. The preference to cast the Goblin face first is a separate deck strategy choice. |
| **Betor** | Track when an additional point of life lost changes the reanimation options, including idle painful mana sources and the choice between two sources during payment. Record the resulting reanimation. | A pain land left untapped can be the right play when extra life loss buys nothing. The meaningful opportunity is a legal payment or activation that improves the payoff. |
| **Henzie** | Track eligible creatures, whether normal cast and blitz were both payable, the enter/attack, attack/die, or enter/die pair, and whether those triggers and the blitz draw resolved. | The AI previously forecast blitz without accounting for haste, and its timing and cast preferences missed some two-trigger lines. Across the same ten four-seat mirror seeds, the combined fixes raised observed blitzes from 8 to 67. Five of 40 pilots reached four or five blitzes, including four of the six pilots with Henzie continuously present for at least four of their own turns. The uptime group is small, and cast totals alone cannot establish how many opportunities were missed. |
| **Krenko, Mob Boss and The Ur-Dragon** | Start with reusable creature-type conditions. For Krenko, measure Goblin count, activation opportunities, tokens produced, and repeat activations. For The Ur-Dragon, measure Dragon casts, mana saved, and attack payoffs. | A creature-type plan should be expressible with the same conditions and event counters used for other commanders. |

These findings distinguish a **rules or payment evaluation defect** from a **legal play the AI undervalued**. A trigger can resolve correctly when an action is taken even if the AI rarely chooses the action that enables it. A third case is a **deck preference**, such as leading with Green Goblin. Keep the evidence and expected behavior in the analysis definition. Use the [AI patch ledger](ai-patches.md) for actual changes to Forge behavior and their regressions.

## Measure commander dependence

Compare activity in three windows per seat. Use the time before the first commander resolution, time with the relevant effect active, and time after losing the effect. Report denominators and rates per own turn, and record when the game ended before the pilot had a chance to recover. Define availability by the effect being measured. For example, an effect active from the command zone can remain available while the commander is off the battlefield.

Vivi Ornitier illustrates why payoff and resilience belong side by side. While Vivi is active, a chain of cheap spells can produce substantial damage and mana. After repeated removal, the same deck may still cast spells and draw cards while making little progress on damage, board development, or interaction. Show the card flow alongside those outcomes, record how much recasting would cost, and measure turns to recovery. Natural games show how often disruption occurs. A controlled replay with the same starting seed and a specified removal point can help isolate the effect of disruption. The games can diverge after that point, so record the intervention and compare recovery windows.

## Support multiple plans for the same commander

Commander coverage should contain a set of supported play patterns. A commander can be a repeatable engine, a one-time setup piece, a source of color identity for a deck whose plan runs independently, or some combination of those roles. Setup, opportunity, payoff, and resilience still apply, but their definitions and denominators depend on the plan.

| Commander | Example plans to evaluate independently |
| --- | --- |
| **Atraxa, Praetors' Voice** | Track progress toward the payoff for the counters the deck actually uses. A +1/+1 counter build, a poison build, and a planeswalker build can all value proliferate while measuring success against different outcomes. A mixed build can report several outcomes together. |
| **The Wandering Minstrel** | A build using the commander for land development can track earlier land use and what that mana enabled. A Town-focused build can also track Town setup and its payoff. A land-focused deck can measure its land synergies even when the commander rarely enters. |
| **Terra, Magical Adept** | An enchantment build can value a single entry trigger that finds an enchantment, then track how the deck uses it. A build can also use Terra primarily for access to all five colors. In that case, track how the deck executes its plan, and report commander casts or recasts as context. A build that actively uses Terra's other abilities can enable additional measures. |

Evaluate applicable patterns independently. A selected deck variant can state its intended plan. Otherwise, use inspectable signals from the deck list, such as supported counter types or Town density, to show likely matches. A single deck can match more than one pattern. If the evidence is ambiguous, show the supported measurements and mark plan fit as uncertain. Avoid picking a plan from the result after the game, since a missed opportunity could make the intended pattern look absent.

A plan that aims to resolve Terra's entry trigger once can meet its objective without another cast. A color-identity role has no repeat-use target. Report when a measure does not apply separately from when an applicable opportunity was verified and passed up. Investigate a patch only when a specific decision conflicts with a supported plan and the live state verifies the alternative.

## Measure finishers and removal pressure

A finisher can be most effective when it stays in the command zone until the deck has built a winning board. For this role, measure setup and readiness before casting. Record whether the commander is payable after tax, whether the required board and timing are in place, and how much the cast would change the outcome. Measure the conversion when the pilot takes that opportunity, such as how many opponents it defeats or how much damage it adds. Commander uptime and repeat casts are secondary for this role.

**Jetmir, Nexus of Revels** is a test case. Five or six creatures already on the battlefield can make a Jetmir player threatening before Jetmir resolves. Evaluate the projected combat both with and without a legal Jetmir cast. Account for Jetmir entering as a creature, the attack-ready creatures, blockers, combat restrictions, available mana, and commander tax. A high creature count is a signal to check the position. Immediate lethal should be reported only for the defenders the projected combat can actually defeat under the stated assumptions. Track whether opponents responded to the developing threat, for example by removing a key attacker before Jetmir was cast.

A commander with a reputation for winning or snowballing quickly can draw removal sooner or more often. Treat reputation as a reason to test a pattern, and measure the actual pressure. Track removal attempts and successful disruption per cast or exposure window, who spent the answer, how soon they acted, and how many times tax or lost setup delayed recovery. Include counterspells and removal of key support pieces as distinct forms of disruption. Report the time and resources spent responding alongside the threat prevented, using comparable board states and legal alternatives where available. A high removal count alone cannot establish that opponents overreacted.

Use both sides of the decision in batch tests. A pilot fixture can check whether Jetmir is held through a low-payoff window and cast when it enables a decisive attack. An opponent fixture can check whether the AI recognizes a credible command-zone threat and whether preemptive interaction improves the position. Include a similar board where Jetmir is unaffordable or combat is ineffective, and check whether removal is better saved for a different threat. Use mixed pods to compare pressure from opponents with different decks and resources. These roles can overlap. A finisher can also draw immediate removal, and a repeatable engine can be threatening from the command zone.

## Measure Voltron and commander damage

Voltron plans use a commander as the primary combat threat. Equipment is one way to build that threat, as in **Gilgamesh, Master-at-Arms** or **Balan, Wandering Knight**. **Uril, the Miststalker** is an Aura-based example. Other builds can rely on counters, temporary buffs, or the commander's own size. **Ghalta, Primal Hunger** can support a broader creature strategy while offering commander damage as a secondary win condition.

Track commander combat damage **from each individual commander to each defending player**. A player loses after taking at least 21 combat damage from the same commander over the game. Use the commander’s persistent identity across zone changes and recasts. Regular combat damage from other creatures and noncombat damage from the commander have their own measures.

| Measure | Commander-damage signals |
| --- | --- |
| **Setup** | Commander ready to attack, relevant enhancements available or active, and access to evasion or protection. Track only the setup the deck’s plan uses. |
| **Opportunity** | Legal attacks by defender, remaining commander damage to 21, and feasible ways to increase damage or protect the attacker. Check blockers, evasion, and double strike when projecting damage. Record whether an alternate defender offered lethal or a materially faster clock. |
| **Payoff** | Actual commander combat damage by defender, eliminations through commander damage, and attacks needed to reach 21. Record when an enhancement, evasion, or protection made the attack connect. |
| **Resilience** | Enhancements lost or retained after disruption, playable backup threats, and time and mana to rebuild. Track retained Equipment and lost Auras or counters where applicable. Keep prior commander damage totals through the disruption. |

Measure a primary Voltron plan by how consistently the deck builds and converts its commander-damage threat. For a secondary plan, report meaningful commander-damage windows alongside the deck’s primary payoff. A Ghalta pilot can advance its broader creature plan and still be expected to recognize an available commander-damage elimination. A game with no credible path to 21 for a given opponent does not count as a missed window.

Distinguish **lethal on the visible board** from **lethal that depends on blockers or responses going a certain way**. Fixed-board tests should cover selecting a defender already near 21, using an Aura or Equipment when it changes the combat outcome, and comparing a secondary commander-damage line with the deck's primary plan. Include cases where the apparent lethal line fails against a legal block. Mixed-pod batches should vary the kinds of disruption relevant to each build.

## Build commander coverage in batches

Commander coverage is maintained as part of the tester. Each development batch selects commanders in advance, defines their expected play patterns, runs representative deck lists, and investigates discrepancies before publishing the definitions. Players then get the reviewed measures automatically when they run a covered commander. The full batch workflow is a development and regression tool. The desktop tester can keep its single-game workflow and use the same definitions to interpret saved JSON.

Start with Henzie, Krenko, and Vivi. Henzie exercises affordable casting alternatives and multiple follow-up triggers. Krenko tests whether a creature-type engine can be expressed with shared conditions. Vivi tests how a deck recovers after losing its commander. For later batches, use commander popularity to prioritize coverage and select across mechanics so the same work can expose gaps in shared logic. Include contrasting builds where the commander supports materially different plans. Verify that the same commander can satisfy one build’s objective without being scored against another build’s objective.

1. **Define the pattern.** Give each commander a versioned definition with setup predicates, opportunity denominators, payoff events, and resilience measures. Use shared conditions for creature types, casting modes, attack groups, zone changes, and trigger resolution. Allow reviewed variants for decks built around different effects.
2. **Run and label the evidence.** Run saved seeds in mirrors to isolate pilot behavior, then use mixed pods for representative disruption. Use existing structured casts, battlefield entries, turn activity, and replay logs for observed outcomes. Add read-only decision telemetry where the denominator requires Forge’s live legality and payment checks. Record the Forge revision, deck list, seed, AI profile, search mode, and analysis version.
3. **Reproduce discrepancies.** Turn the most informative misses into fixed-board tests. Include a case where the expected action is legal and valuable and a case where it should be declined. Classify the issue using the same boundary as ADR 004. Rules or payment defects belong in the shared engine, legal actions that Forge undervalues belong in shared AI logic where the pattern generalizes, and play-style choices belong in explicit preferences.
4. **Review and retest patches.** Make Forge changes as ordinary reviewed code patches with a regression and a ledger entry. Rerun the original seeds and affected mechanic tests. Use mixed pods to check that a change helps outside the original lineup. Keep the definitions independent of the implementation so the same batch can verify an upstream Forge upgrade and identify patches that upstream already covers.
5. **Ship the reviewed coverage.** Publish the versioned definitions and their available measures together. The desktop reader shows the four measures and links to supporting decisions or turns. For an uncovered commander, show the deck-agnostic report and mark commander-specific analysis as unavailable. Older JSON can show any measures its recorded data supports.

The tester evaluates games against shipped definitions and presents the evidence. The development workflow owns adding coverage, interpreting discrepancies, and deciding whether to patch Forge. Reports are reproducible from the definition, Forge revision, and game data. Running or opening a game uses the installed engine and requires no LLM agent.
