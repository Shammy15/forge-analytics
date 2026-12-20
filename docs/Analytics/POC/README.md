# One-game Commander analytics POC

`CommanderStats.java` runs one headless four-player Commander game using Forge’s built-in heuristic AI and the `Default` profile for every seat. It uses four bundled Commander precons by default, prints a tab-separated seat summary, and exports a Markdown game log. The game runs in its own process with a 120-second gameplay timeout. A timeout exits with status 124.

## Run it

From the repository root, use a Java 17 or newer JDK and a Forge desktop jar built from this checkout with dependencies bundled. Set `FORGE_JAR` to that jar’s path. `forge-gui` is the directory containing the checkout’s `res` assets. The example creates an isolated Forge profile on macOS or Linux.

```sh
forge_poc_home=$(mktemp -d)
java -Djava.awt.headless=true -Duser.home="$forge_poc_home" \
  -cp "$FORGE_JAR" docs/Analytics/POC/CommanderStats.java forge-gui 123
```

To supply your own lineup, append four `.dck` paths after `123`, in seat order. Quote paths containing spaces. Each deck needs a `[Commander]` section. The script checks that each deck loads and has a commander. It leaves full deck legality checks to Forge’s deck tools.

For a minimal example of the engine integration, run `CommanderGame.java` in place of `CommanderStats.java` with just `forge-gui 123` as arguments. It initializes Forge, registers the four default AI seats, calls `Match.startGame()`, and prints the result. This example runs directly on the calling thread. The statistics runner is the entry point with a timeout and a report export.

The [throughput benchmark](benchmark.md) compares repeated games with one, two, and four worker processes.

## Read the results

- The game summary reports the seed, first active seat, total turns across the table, Forge’s end reason, and how many turns the winning seat took when there is a winner.
- The console and exported report show elapsed simulation time and Forge setup time separately. Simulation time measures the call that runs the match, including mulligans, gameplay, and in-game telemetry. Setup covers resource loading, deck registration, and game creation. These timings exclude Markdown export.
- `own_turns` counts a seat’s own turns. `extra_turns` shows how many of those Forge marked as extra. Regular turns rotate among the remaining players when a seat is eliminated. `loss_game_turn` identifies where the loss was first observed on the shared game timeline. The seat summary also includes win/loss/draw, cards drawn during play, damage dealt to other players, damage taken, and mulligans.
- Draw totals use Forge’s per-turn draw counters at cleanup plus the final partial turn. This needs further validation for unusual turn sequences, game restarts, and undo. The loss turn is sampled when game events arrive. Exact loss timing would benefit from a dedicated engine event if this becomes a production metric.
- Damage is credited to the source’s controller at the time of the event. Damage taken includes self-damage. Direct life loss is separate from damage in Forge.

The POC lives entirely in this directory. It writes the summary to stdout and uses Forge’s existing resources and game events. For the next round of measurement, the [game state and history notes](../Research/game-state-and-history.md) identify the engine paths and edge cases to validate.

## Read the game log

Each completed run prints the path to its `game-log-seed-*.md` file in `docs/Analytics/POC`. Each turn shows its active seat, all four hands at the start and end, hand movements during the turn, and the actions Forge recorded. The setup section includes mulligans. Action entries cover plays such as casting spells, choosing targets, and declaring attackers or blockers when Forge logs them. Expand **Full Forge log** for the native entries, including mana and phase details.

- **Life and cards** shows starting and ending life, cards drawn that turn, and counts for the hand, library, graveyard, exile, and command zone. Command objects include Forge’s rules markers as well as cards. The action list also shows Forge’s life changes as they happen. Eliminated seats retain their last life total in the report.
- **Battlefield** shows each seat’s land count, creature names with current power, and the names of other nonland permanents at both boundaries. A land that is also a creature appears in the creature list and counts as a land. The snapshots follow current control and omit phased-out permanents. A dash marks zone or battlefield data for an eliminated seat or an unavailable snapshot.
- **Hands** lists the actual cards at both boundaries and records movements into or out of hand separately.

The hand snapshots expose private cards for postgame analysis. Hand movements describe zone changes, so a card entering a hand can be a draw, a return, or another effect. The export captures recorded choices and their results. Routine priority passes, candidate moves the AI rejected, and its internal reasoning are outside the trace.

Use the report header and turn headings for the table-wide turn count. Forge’s native outcome message uses a separate display count that halves the table-wide count and rounds up. Run the example above to generate a fresh seed 123 report.

## Verified sample

Using the checkout’s compiled Forge classes and cached Maven dependencies, seed `123` produced a completed game. Counterpunch started. Devour for Power won after taking 18 turns of its own, at game turn 65 across the table. A second run reproduced these results and confirmed zero extra turns for every seat.

| Seat | Deck | Result | Own turns | Draws | Damage dealt | Damage taken | Loss game turn |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |
| 1 | Heavenly Inferno | Loss | 14 | 15 | 43 | 53 | 55 |
| 2 | Devour for Power | Win | 18 | 31 | 140 | 64 | — |
| 3 | Political Puppets | Loss | 17 | 25 | 26 | 44 | 65 |
| 4 | Counterpunch | Loss | 16 | 19 | 0 | 48 | 61 |

The sample verifies that a complete game yields all four seat rows. It leaves metric accuracy in edge cases and repeatability across runs open for controlled tests.

## Default deck lists

These are the four Forge deck files used in the verified sample, in seat order.

<details>
<summary>Seat 1 — Heavenly Inferno (100 cards)</summary>

[Forge deck file](../../../forge-gui/res/quest/commanderprecons/Heavenly%20Inferno%20%5BCOM%5D%20%5B2011%5D.dck)

```text
[metadata]
Name=Heavenly Inferno [COM] [2011]
Set=COM
[Commander]
1 Kaalia of the Vast|COM
[Main]
1 Akoum Refuge|COM
1 Akroma's Vengeance|COM
1 Akroma, Angel of Fury|COM
1 Angel of Despair|COM
1 Angelic Arbiter|COM
1 Anger|COM
1 Archangel of Strife|COM
1 Armillary Sphere|COM
1 Avatar of Slaughter|COM
1 Barren Moor|COM
1 Basandra, Battle Seraph|COM
1 Bathe in Light|COM
1 Bladewing the Risen|COM
1 Bojuka Bog|COM
1 Boros Garrison|COM
1 Boros Guildmage|COM
1 Boros Signet|COM
1 Cleansing Beam|COM
1 Comet Storm|COM
1 Command Tower|COM
1 Congregate|COM
1 Darksteel Ingot|COM
1 Death by Dragons|COM
1 Diabolic Tutor|COM
1 Dragon Whelp|COM
1 Dread Cacodemon|COM
1 Duergar Hedge-Mage|COM
1 Earthquake|COM
1 Evincar's Justice|COM
1 Evolving Wilds|COM
1 Fallen Angel|COM
1 Forgotten Cave|COM
1 Furnace Whelp|COM
1 Gwyllion Hedge-Mage|COM
1 Lightkeeper of Emeria|COM
1 Lightning Greaves|COM
1 Malfegor|COM
1 Mana-Charged Dragon|COM
1 Master Warcraft|COM
1 Molten Slagheap|COM
1 Mortify|COM
1 Mother of Runes|COM
2 Mountain|COM|1
2 Mountain|COM|2
2 Mountain|COM|3
2 Mountain|COM|4
1 Oni of Wild Places|COM
1 Orim's Thunder|COM
1 Oros, the Avenger|COM
1 Orzhov Basilica|COM
1 Orzhov Guildmage|COM
1 Orzhov Signet|COM
1 Path to Exile|COM
2 Plains|COM|1
2 Plains|COM|2
2 Plains|COM|3
2 Plains|COM|4
1 Pyrohemia|COM
1 Rakdos Carnarium|COM
1 Rakdos Signet|COM
1 Razorjaw Oni|COM
1 Reiver Demon|COM
1 Return to Dust|COM
1 Righteous Cause|COM
1 Rupture Spire|COM
1 Secluded Steppe|COM
1 Serra Angel|COM
1 Shattered Angel|COM
1 Sol Ring|COM
1 Soul Snare|COM
1 Stranglehold|COM
1 Sulfurous Blast|COM
2 Swamp|COM|1
2 Swamp|COM|2
2 Swamp|COM|3
2 Swamp|COM|4
1 Syphon Flesh|COM
1 Syphon Mind|COM
1 Tariel, Reckoner of Souls|COM
1 Terminate|COM
1 Vivid Meadow|COM
1 Voice of All|COM
1 Vow of Duty|COM
1 Vow of Lightning|COM
1 Vow of Malice|COM
1 Wrecking Ball|COM
1 Zoetic Cavern|COM
[Sideboard]
```

</details>

<details>
<summary>Seat 2 — Devour for Power (100 cards)</summary>

[Forge deck file](../../../forge-gui/res/quest/commanderprecons/Devour%20for%20Power%20%5BCOM%5D%20%5B2011%5D.dck)

```text
[metadata]
Name=Devour for Power [COM] [2011]
Set=COM
[Commander]
1 The Mimeoplasm|COM
[Main]
1 Acidic Slime|COM
1 Artisan of Kozilek|COM
1 Avatar of Woe|COM
1 Barren Moor|COM
1 Brawn|COM
1 Buried Alive|COM
1 Butcher of Malakir|COM
1 Command Tower|COM
1 Cultivate|COM
1 Damia, Sage of Stone|COM
1 Dark Hatchling|COM
1 Desecrator Hag|COM
1 Dimir Aqueduct|COM
1 Dimir Signet|COM
1 Dreadship Reef|COM
1 Dreamborn Muse|COM
1 Eternal Witness|COM
1 Extractor Demon|COM
1 Fact or Fiction|COM
1 Fleshbag Marauder|COM
2 Forest|COM|1
2 Forest|COM|2
2 Forest|COM|3
2 Forest|COM|4
1 Golgari Rot Farm|COM
1 Golgari Signet|COM
1 Grave Pact|COM
1 Gravedigger|COM
2 Island|COM|1
2 Island|COM|2
2 Island|COM|3
2 Island|COM|4
1 Jwar Isle Refuge|COM
1 Lhurgoyf|COM
1 Lightning Greaves|COM
1 Living Death|COM
1 Lonely Sandbar|COM
1 Memory Erosion|COM
1 Minds Aglow|COM
1 Mortivore|COM
1 Mulldrifter|COM
1 Nezumi Graverobber|COM
1 Oblivion Stone|COM
1 Patron of the Nezumi|COM
1 Relic Crush|COM
1 Riddlekeeper|COM
1 Rise from the Grave|COM
1 Rupture Spire|COM
1 Scythe Specter|COM
1 Sewer Nemesis|COM
1 Shared Trauma|COM
1 Sign in Blood|COM
1 Simic Growth Chamber|COM
1 Simic Signet|COM
1 Skullbriar, the Walking Grave|COM
1 Slipstream Eel|COM
1 Sol Ring|COM
1 Solemn Simulacrum|COM
1 Spell Crumple|COM
1 Stitch Together|COM
1 Svogthos, the Restless Tomb|COM
3 Swamp|COM|1
3 Swamp|COM|2
3 Swamp|COM|3
2 Swamp|COM|4
1 Syphon Flesh|COM
1 Syphon Mind|COM
1 Szadek, Lord of Secrets|COM
1 Temple of the False God|COM
1 Terramorphic Expanse|COM
1 Tranquil Thicket|COM
1 Tribute to the Wild|COM
1 Triskelavus|COM
1 Troll Ascetic|COM
1 Unnerve|COM
1 Vorosh, the Hunter|COM
1 Vow of Flight|COM
1 Vow of Malice|COM
1 Vow of Wildness|COM
1 Vulturous Zombie|COM
1 Windfall|COM
1 Wonder|COM
1 Wrexial, the Risen Deep|COM
1 Yavimaya Elder|COM
[Sideboard]
```

</details>

<details>
<summary>Seat 3 — Political Puppets (100 cards)</summary>

[Forge deck file](../../../forge-gui/res/quest/commanderprecons/Political%20Puppets%20%5BCOM%5D%20%5B2011%5D.dck)

```text
[metadata]
Name=Political Puppets [COM] [2011]
Set=COM
[Commander]
1 Zedruu the Greathearted|COM
[Main]
1 Arbiter of Knollridge|COM
1 Armillary Sphere|COM
1 Austere Command|COM
1 Azorius Chancery|COM
1 Azorius Guildmage|COM
1 Boros Garrison|COM
1 Brainstorm|COM
1 Breath of Darigaaz|COM
1 Brion Stoutarm|COM
1 Champion's Helm|COM
1 Chaos Warp|COM
1 Chromeshell Crab|COM
1 Command Tower|COM
1 Court Hussar|COM
1 Crescendo of War|COM
1 Darksteel Ingot|COM
1 Death by Dragons|COM
1 Dominus of Fealty|COM
1 Dreamstone Hedron|COM
1 Evolving Wilds|COM
1 False Prophet|COM
1 Fellwar Stone|COM
1 Flametongue Kavu|COM
1 Flusterstorm|COM
1 Fog Bank|COM
1 Ghostly Prison|COM
1 Goblin Cadets|COM
1 Gomazoa|COM
1 Guard Gomazoa|COM
1 Howling Mine|COM
1 Insurrection|COM
3 Island|COM|1
3 Island|COM|2
3 Island|COM|3
3 Island|COM|4
1 Izzet Boilerworks|COM
1 Izzet Chronarch|COM
1 Jötun Grunt|COM
1 Journey to Nowhere|COM
1 Lash Out|COM
1 Lightning Greaves|COM
1 Martyr's Bond|COM
2 Mountain|COM|1
2 Mountain|COM|2
2 Mountain|COM|3
2 Mountain|COM|4
1 Murmurs from Beyond|COM
1 Nin, the Pain Artist|COM
1 Numot, the Devastator|COM
1 Oblation|COM
1 Perilous Research|COM
2 Plains|COM|1
2 Plains|COM|2
2 Plains|COM|3
2 Plains|COM|4
1 Plumeveil|COM
1 Pollen Lullaby|COM
1 Prison Term|COM
1 Propaganda|COM
1 Prophetic Prism|COM
1 Punishing Fire|COM
1 Rapacious One|COM
1 Reins of Power|COM
1 Repulse|COM
1 Ruhan of the Fomori|COM
1 Scattering Stroke|COM
1 Skyscribing|COM
1 Sol Ring|COM
1 Soul Snare|COM
1 Spell Crumple|COM
1 Spurnmage Advocate|COM
1 Terramorphic Expanse|COM
1 Trade Secrets|COM
1 Vedalken Plotter|COM
1 Vision Skeins|COM
1 Vow of Duty|COM
1 Vow of Flight|COM
1 Vow of Lightning|COM
1 Wall of Denial|COM
1 Wall of Omens|COM
1 Whirlpool Whelm|COM
1 Wild Ricochet|COM
1 Windborn Muse|COM
[Sideboard]
```

</details>

<details>
<summary>Seat 4 — Counterpunch (100 cards)</summary>

[Forge deck file](../../../forge-gui/res/quest/commanderprecons/Counterpunch%20%5BCOM%5D%20%5B2011%5D.dck)

```text
[metadata]
Name=Counterpunch [COM] [2011]
Set=COM
[Commander]
1 Ghave, Guru of Spores|COM
[Main]
1 Acorn Catapult|COM
1 Afterlife|COM
1 Alliance of Arms|COM
1 Aquastrand Spider|COM
1 Attrition|COM
1 Aura Shards|COM
1 Awakening Zone|COM
1 Barren Moor|COM
1 Bestial Menace|COM
1 Celestial Force|COM
1 Chorus of the Conclave|COM
1 Cobra Trap|COM
1 Command Tower|COM
1 Cultivate|COM
1 Dark Hatchling|COM
1 Darksteel Ingot|COM
1 Deadly Recluse|COM
1 Death Mutation|COM
1 Doom Blade|COM
1 Evolving Wilds|COM
1 Fertilid|COM
1 Fists of Ironwood|COM
1 Footbottom Feast|COM
3 Forest|COM|1
3 Forest|COM|2
2 Forest|COM|3
2 Forest|COM|4
1 Golgari Guildmage|COM
1 Golgari Rot Farm|COM
1 Golgari Signet|COM
1 Harmonize|COM
1 Hex|COM
1 Hornet Queen|COM
1 Hour of Reckoning|COM
1 Karador, Ghost Chieftain|COM
1 Lightning Greaves|COM
1 Monk Realist|COM
1 Mortify|COM
1 Nantuko Husk|COM
1 Necrogenesis|COM
1 Nemesis Trap|COM
1 Oblivion Ring|COM
1 Orzhov Basilica|COM
1 Orzhov Signet|COM
1 Penumbra Spider|COM
2 Plains|COM|1
2 Plains|COM|2
2 Plains|COM|3
2 Plains|COM|4
1 Rupture Spire|COM
1 Sakura-Tribe Elder|COM
1 Scavenging Ooze|COM
1 Secluded Steppe|COM
1 Selesnya Evangel|COM
1 Selesnya Guildmage|COM
1 Selesnya Sanctuary|COM
1 Selesnya Signet|COM
1 Shriekmaw|COM
1 Sigil Captain|COM
1 Skullclamp|COM
1 Sol Ring|COM
1 Soul Snare|COM
1 Spawnwrithe|COM
1 Spike Feeder|COM
1 Squallmonger|COM
1 Storm Herd|COM
2 Swamp|COM|1
2 Swamp|COM|2
2 Swamp|COM|3
2 Swamp|COM|4
1 Symbiotic Wurm|COM
1 Syphon Flesh|COM
1 Temple of the False God|COM
1 Teneb, the Harvester|COM
1 Tranquil Thicket|COM
1 Tribute to the Wild|COM
1 Vampire Nighthawk|COM
1 Vish Kal, Blood Arbiter|COM
1 Vivid Grove|COM
1 Vivid Marsh|COM
1 Vivid Meadow|COM
1 Vow of Duty|COM
1 Vow of Malice|COM
1 Vow of Wildness|COM
1 Yavimaya Elder|COM
[Sideboard]
```

</details>
