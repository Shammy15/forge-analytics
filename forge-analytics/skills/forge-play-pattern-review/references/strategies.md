# Select indicators from the deck list

For each plan, identify what sets it up, the action that converts setup into progress, and the result that makes the action worth taking. Use these examples only where the cards support the plan. For a different mechanic, define the equivalent action and check a sample against the log before counting it across games.

| Plan | Measure execution | Check conversion and failure |
| --- | --- | --- |
| Play from exile | Count spells with `casts.origin = Exile` across all sources. Track first use, distinct turns and repeat casts. | Distinguish permission to play from merely exiling cards. Trace granted access, deadline, mana, land drops and what actually got played. Report lands separately when their origin is known. |
| Reanimate | Match an explicit return from graveyard to battlefield with the same card ID and turn in `battlefieldEntries`. Check the target's type, controller and value. | Look for a suitable target in the graveyard, an available return effect and a legal window. Separate creature reanimation from land recursion, graveyard casts, returns to hand and token copies. |
| Sacrifice and death payoffs | Trace paid sacrifice costs or resolved sacrifice effects to exits and death triggers. | Check fodder, outlets, and resulting cards, damage or mana. A graveyard destination alone cannot identify a sacrifice. |
| Creature types and go-wide | Count entries and attacks of the relevant type, using card scripts or snapshot types matched by ID. Track board size before payoffs. | Compare critical mass, attacks, damage and recovery after a wipe. Include tokens only when they advance the plan. |
| Voltron | Track investment in the same attacker, connections and commander combat damage per opponent. | Check protection, evasion, lost investments and progress toward 21 against each opponent. Keep ordinary damage separate. |
| Spells and storm | Count relevant casts, consecutive spells per turn, and turns reaching a payoff threshold. | Check whether mana, card access or a payoff was missing. Separate copies from casts and distinguish cheap setup from the finishing spell. |
| Blink or temporary creatures | Match a battlefield exit to exile and a return by card ID. Check the effect and timing in the log. | Look for a second entry payoff or a creature saved from delayed removal. Separate blink from ordinary recasting. |
| Counters or proliferate | Track counter changes on relevant objects and the payoff those counters enabled. | Check who gained counters, whether proliferate had useful targets, and whether growth converted to damage or another win condition. Boundary totals can hide counters spent within a turn. |

## Two examples of how the same statistic can mislead

**Exile access.** A list with Wrenn's Resolve, Party Thrasher, Wild Wasteland and Prosper has multiple routes to exile plays. Count those plays even when the commander is unavailable. For an empty game, check if a source was drawn, whether it resolved, and whether its permission expired unused. A commander trigger that also counts permanents entering from exile can include a land or a second event from the same spell. Use it to study payoff after measuring the deck's actions.

**Graveyard access.** A self-mill list can have a full graveyard and zero reanimations. Distinguish the cards that filled it from the cards that returned. Dread Return cast with flashback is a graveyard cast. Its target entering is a separate return. A list using the graveyard mainly for flashback or lands needs a different primary measure. The script's `directReturns` omits ambiguous, bulk, and differently worded returns. Verify those cases in the log before calling a game empty.

## Evidence limits

Use `--watch` for cards that enable or reward the plan. A card at several own-turn starts may be the same copy. A trigger resolution can include a declined optional cost. An entry may result from a spell, an ability or a replacement effect. Inspect the surrounding log and record unknowns. For older exports, missing event arrays or snapshots limit what can be measured. Never interpret missing data as zero executions.
