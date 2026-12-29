# Forge AI patches

Keep local AI changes as small commits on top of the imported Forge revision. Separate AI changes from analytics UI, logging, and packaging changes. Give each patch a regression that exercises the decision through Forge, with a fixed board state when the decision depends on combat or the stack.

Record the upstream Git revision and matching resources for each upgrade. When importing a new Forge version, start from that revision, check whether upstream already handles each case, and replay the local AI patch commits that are still needed. Run the patch regressions and the saved Commander lineup against the new build. Update this ledger when a patch is changed, superseded upstream, or retired. For comparisons across versions, retain the exact build revision, profile files, and search mode alongside the results.

## Sacrifice a creature to protect more valuable creatures

- **Reproduction** — `commander-result2.json`, seed `-7888888888`, turn 25. Tapped Selfless Spirit can be sacrificed before combat damage to save Arthur from the 5-power Armored Scrapgorger he is blocking with Beza.
- **Prior behavior** — Forge recognized the protection, then rejected its sacrifice cost because the source was safe.
- **Change** — The self-sacrifice check for a team-wide indestructible ability compares the evaluated value of the other creatures it can save with the value of the source. Existing checks for sacrifice punishment and dangerous combat sacrifices still apply.
- **Regression** — `ForgeCommanderTest.sacrificesSelflessSpiritToSaveArthurFromLethalCombatDamage` exercises the priority decision in both analytics search modes and checks that the cost is declined when the blockers are safe.

## Blink a creature before Arthur returns it to hand

- **Reproduction** — Arthur mirror sweep game 1, seed `7956106463949329350`, turn 28. Cloudshift and white mana were available before Combustible Gearhulk returned to hand. Forge blinked Fblthp after combat instead.
- **Change** — Arthur’s contextual combat policy can respond to the return trigger and prioritize its actual remembered creature. Waiting for the trigger lets the creature finish combat when it can. The normal targeting and payment checks still apply.
- **Regression** — `ForgeCommanderTest.blinksGearhulkInResponseToArthursEndOfCombatReturn` checks that the AI waits during combat and selects Gearhulk with Cloudshift when the return is on the stack.

## Consider Arthur and a partner as an attack

- **Reproduction** — `commander-result2.json`, seed `-7888888888`, turn 22. Forge sent Selfless Spirit alone when Arthur could attack a different, lightly defended seat and trigger.
- **Change** — Arthur’s contextual combat policy considers adding Arthur and a partner to the existing attack. It credits the trigger, discounts likely creature losses, and holds back when adding the attackers would leave it without a blocker against a potentially lethal next swing. Forge’s normal attack constraints still apply.
- **Regression** — `ForgeCommanderTest.attacksWithArthurWhenSpiritAlreadyAttacksAndASecondDefenderIsOpen` checks that Arthur can join an attack against a different defender.

## Preview graveyard costs using the proposed cast

- **Reproduction** — Faithless Looting’s flashback costs `{R}` while Green Goblin is in play. The AI’s preflight could miss the reduction before the spell was on the stack.
- **Change** — Shared mana evaluation temporarily supplies the graveyard spell’s cast context while checking reductions and restores it afterward. This applies without a commander preference.
- **Regression** — `ForgeCommanderTest.previewsTheGraveyardDiscountWithoutACommanderPreference`.

## Follow a discard with a free mayhem cast

- **Reproduction** — Green Goblin mirror game 3, seed `-1747480548560096298`, turn 13 left two Signets in hand after tapping out, with Psychic Frog available as a discard outlet. On turn 17 the AI spent two Treasures on a Signet after discarding to Big Score.
- **Change** — During its main phase the AI can use an unrestricted one-card discard ability to set up a free, untargeted mayhem permanent. The same check can favor a recoverable card when the AI already needs to discard one. The preview uses a copied game with the same legality and cost checks.
- **Regression** — `ForgeCommanderTest.usesAnOutletAndPrefersAFreeMayhemDiscard`.

## Forecast blitz creatures with haste during precombat selection

- **Reproduction** — After one command-zone cast of Henzie, Solemn Simulacrum costs four mana normally and three with blitz. With three mana available, the normal cast is unaffordable and the AI previously passed despite the legal precombat blitz.
- **Change** — The precombat forecast evaluates a copy that can attack immediately, matching the haste blitz grants. It also accounts for the creature already being due to leave at the end step. This applies to printed and granted blitz.
- **Mode choice** — The AI prefers blitz for creatures with both self-entry and self-death triggers in either main phase. Before combat, it also prefers blitz for creatures with a self-attack trigger paired with either of those triggers when the creature is expected to attack. Blitz supplies the card draw when the creature dies. The normal cast remains available for the usual legality and payment checks.
- **Regression** — `ForgeCommanderTest.choosesDiscountedBlitzWhenTheNormalCastIsUnaffordable` pays for Henzie and then uses the AI-selected blitz with three mana. Additional tests exercise both affordable cast modes with Roxanne before combat, Balor before combat, and Solemn Simulacrum after combat.

## Use idle mana sources for life-loss payoffs

- **Reproduction** — Betor mirror game 6, seed `7107166967536349964`, turn 31. Seat 2 left Murmuring Bosk untapped with zero life lost and Ruin-Lurker Bat in its graveyard.
- **Change** — The AI recognizes an end-step creature reanimation limit based on life lost this turn and activated +1/+1 counter amounts based on life lost, including the greater of life gained or lost. It can use an otherwise idle painful mana ability to improve the outcome, while accounting for legal targets, available sources, and immediate survival.
- **Payment** — On the pilot's main phase, the last mana requirement can be paid with a painful source if that payment improves the reanimation options or the counter ability being paid for. The normal order applies when life loss adds no value.
- **Regression** — `ForgeCommanderTest.paysLifeWithIdleManaSourcesToRaiseTheEndStepReanimationLimit`, `ForgeCommanderTest.paysLifeForAnActivatedCounterPayoffOnlyWhenItWillImprove`, and `ForgeCommanderTest.paysForGreenWithBrushlandOnlyIfTheDamageImprovesReanimation`.

## Prefer a spell face on a modal commander

- **Context** — Green Goblin mirror game 3, seed `-1747480548560096298`, turn 13 showed why a player may want the back face sooner. The former Goblin-specific sequencing rules were replaced by an opt-in preference that works with any modal double-faced commander.
- **Setting** — `MODAL_COMMANDER_FACE_PREFERENCE=front` or `back` in the applicable AI profile. The default is `none`. The pilot waits for the specified spell face and can take other actions while waiting. It prioritizes a payable preferred face over a competing mana-token spell.
- **Regression** — `ForgeCommanderTest.modalCommanderFacePreferenceWorksForDifferentCommanders`.
- **Design boundary** — [ADR 004](adr-004-play-pattern-diagnostics) separates shared behavior from preferences.

## Recognize group attacks and temporary creatures from trigger structure

- **Change** — Attack refinement reads a host-relative attacker count (Arthur) or an attack-wide count (Chivalric Alliance). It proposes attacks that unlock supported untargeted draws or effects that put a creature onto the battlefield attacking. The proposal uses Forge’s legality checks and becomes the starting attack for combat search.
- **Change** — The blink policy also recognizes mandatory delayed sacrifices that remember a battlefield creature, including Sneak Attack. It waits for the delayed trigger and checks that the remembered object is still the same legal, owned creature.
- **Regression** — `ForgeCommanderTest` verifies an Alliance attack and that blinking a creature in response to Sneak Attack’s delayed sacrifice leaves it on the battlefield.

## Prioritize repeatable exile access and evaluate its discard cost

- **Reproduction** — In Zuko batch `commander-batch-47e69961`, game 7 turn 17 and game 26 turn 31, a legal Party Thrasher discard was declined. Across the 13 games with no exile spell, the AI discarded on only one of ten such resolutions. In game 15, Wild Wasteland stayed in hand for all ten own-turn starts.
- **Change** — `ExilePlayAi` recognizes the scripted two-card exile effect and its play permission. An upkeep source gets a higher casting priority and can be played in the first main phase when the pilot has a payoff for exile spells. For a triggered one-card discard, the AI can consider trading an unaffordable spell or redundant mana rock for the selection. The fallback protects repeatable upkeep access and exile payoffs. The same selection logic is used when checking and paying the cost. The AI uses the current hand and mana estimate without inspecting the top of the library.
- **Regression** — `ForgeCommanderTest.prioritizesUpkeepExileAccessWithAnExilePayoff` checks a four-mana choice between Wild Wasteland and Cait Sith before combat. `ForgeCommanderTest.discardsAnUncastableSpellForExileAccessButKeepsTheOnlyLand` verifies the discard and exile effects and a case where the AI should keep the land and removal spell.

## Use exile permissions before spending mana on hand spells

- **Reproduction** — In Zuko batch `commander-batch-47e69961`, Commune with Lava appeared in hand in games 7, 8, 11, 14 and 20. The heuristic candidate filter excluded the spell because of its deck hint. In game 15 turn 26 the pilot spent its mana before Cait Sith revealed Boros Signet.
- **Change** — Give spells with exile access a priority bonus and allow exile permanents in the first main phase. Prefer the exile land on ties in the ordinary land selection. Allow variable-size exile draws with a matching play permission through the heuristic filter so the existing Dig AI can check timing and X. Ordinary legality and payment checks still apply. The bonus applies across permission durations.
- **Regression** — `ForgeCommanderTest.spendsExilePermissionBeforeEquivalentHandPlays` resolves Wrenn's Resolve, plays the exiled Mountain and chooses the exiled Boros Signet over a hand spell. An unrelated exiled Sol Ring remains inaccessible. `ForgeCommanderTest.castsVariableExileDrawBeforeOwnTurn` casts Commune with Lava for X equal to two at the preceding end step.

## Plan combat for exile access

- **Reproduction** — In Zuko batch `commander-batch-47e69961`, game 15 turn 26, Swiftfoot Boots consumed the last two-mana window before Cait Sith revealed Boros Signet. In game 33 turn 17, Bloodsoaked Insight cost seven before an attack that dealt six damage. Across eight Commander Liara Portyr triggers the pilot attacked only one opponent each time.
- **Change** — `ExileCombatAi` recognizes scripted combat exile permissions. Before combat, defer optional equipment if it would leave less than two mana for a beginning-of-combat or self-attack trigger, or less than one for a discounted play from a defender-count trigger. Equipment can still enable a summoning-sick attacker. Defer an exile draw with a remaining opponent-life-loss discount when an attack is predicted. For effects counting attacked players, redirect existing attackers when the original defender remains attacked, the attack is nonlethal, and the split preserves attack requirements and avoids additional taxes. Keep unblocked attackers on open lanes and check legal blocks before redirecting a blockable attacker.
- **Regression** — `ForgeCommanderTest` covers the two- and three-mana equipment choices, haste, the postcombat cost of Bloodsoaked Insight, and legal splits across three opponents with and without blockers, and a lethal-attack control.
