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
- **Change** — A blink can respond to Arthur’s own return trigger and prioritize its actual remembered creature. Waiting for the trigger lets the creature finish combat when it can. The normal targeting and payment checks still apply.
- **Regression** — `ForgeCommanderTest.blinksGearhulkInResponseToArthursEndOfCombatReturn` checks that the AI waits during combat and selects Gearhulk with Cloudshift when the return is on the stack.

## Consider Arthur and a partner as an attack

- **Reproduction** — `commander-result2.json`, seed `-7888888888`, turn 22. Forge sent Selfless Spirit alone when Arthur could attack a different, lightly defended seat and trigger.
- **Change** — The attacker AI considers adding Arthur and a partner to its existing attack. It credits the trigger, discounts likely creature losses, and holds back when adding the attackers would leave it without a blocker against a potentially lethal next swing. Forge’s normal attack constraints still apply.
- **Regression** — `ForgeCommanderTest.attacksWithArthurWhenSpiritAlreadyAttacksAndASecondDefenderIsOpen` checks that Arthur can join an attack against a different defender.
