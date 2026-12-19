# Card data and deck files

Forge ships with text scripts that define card behavior and separate files for printings and edition metadata. A deck file references cards from that data. The rules engine creates live card objects when it sets up a game.

## The path from disk to the battlefield

| Layer | What to look for |
| --- | --- |
| Card scripts | `forge-gui/res/cardsfolder` contains `.txt` scripts. `CardStorageReader` reads loose files or an archive and supports lazy loading. There is a separate token reader. |
| Rules definitions | `CardRules` holds characteristics and data for card faces. `CardRules.Reader` parses script fields such as `Name`, `ManaCost`, `Types`, `A`, `T`, `S`, `R`, `K`, and `SVar`. |
| Catalog and printings | `FModel` configures `StaticData`. `CardDb` provides catalog lookups. A `PaperCard` pairs rules with printing details such as edition and rarity. Many printings can share a rules definition. |
| Deck | `DeckSerializer` reads Forge `.dck` files. A Commander precon shows sections such as `[metadata]`, `[Commander]`, and `[Main]`, with entries such as `1 Kaalia of the Vast\|COM`. |
| Live game object | `CardFactory` builds a `Card` from the catalog entry for a specific game. The live object has an owner, a controller, a zone, and changing state. Multiple copies of the same catalog card can be in play at once. |

[Loader](../../../forge-core/src/main/java/forge/CardStorageReader.java) · [Rules parser](../../../forge-core/src/main/java/forge/card/CardRules.java) · [Application initialization](../../../forge-gui/src/main/java/forge/model/FModel.java) · [Catalog](../../../forge-core/src/main/java/forge/card/CardDb.java) · [Printings](../../../forge-core/src/main/java/forge/item/PaperCard.java) · [Deck serializer](../../../forge-core/src/main/java/forge/deck/io/DeckSerializer.java) · [Card factory](../../../forge-game/src/main/java/forge/game/card/CardFactory.java)

## Read two scripts

- **Lightning Bolt** defines a spell with `A:SP$ DealDamage`, an amount of three, and a target restriction. The `Oracle` field carries the card’s rules text. The scripted ability supplies the executable parameters.
- **Rhystic Study** uses `T:Mode$ SpellCast` to listen for an opponent casting a spell. `Execute$ TrigDraw` references an `SVar` that defines the draw and the unless-cost. This example crosses a trigger, an optional payment, and a draw.

`AbilityFactory` builds abilities from the script fields. Triggers, replacement effects, and static abilities have their own handling. The rules engine evaluates continuous effects through layers, so base characteristics from a card script can differ from what the card has at a particular moment in play.

[Lightning Bolt](../../../forge-gui/res/cardsfolder/l/lightning_bolt.txt) · [Rhystic Study](../../../forge-gui/res/cardsfolder/r/rhystic_study.txt) · [Ability factory](../../../forge-game/src/main/java/forge/game/ability/AbilityFactory.java) · [Static ability layers](../../../forge-game/src/main/java/forge/game/staticability/StaticAbilityLayer.java) · [Card scripting documentation](../../Card-scripting-API/Card-scripting-API.md)

## Implications for deck inputs and metrics

- Start with existing `.dck` lists and the same loader the simulator uses. Commander registration reads the commander section, including lists that supply more than one commander. Deck loading and format validation are distinct concerns. `DeckFormat.getDeckConformanceProblem` is the place to inspect Forge’s format checks if the analytics runner enforces Commander legality.
- Save the exact deck input or a stable reference to it. Deck names can collide, and a deck can occupy multiple seats. Record the Forge revision and card data source, including custom cards or tokens if enabled. These can change gameplay even when the deck lists stay the same.
- Pick the identity that fits the metric. For deck composition, a catalog identity usually makes sense across printings. For an event, retain the game and seat identifiers and any card identity the metric requires. Capture controller attribution when the action happens, since it can differ from ownership and change during the game.

[Example Commander deck](../../../forge-gui/res/quest/commanderprecons/Heavenly%20Inferno%20%5BCOM%5D%20%5B2011%5D.dck) · [Commander registration](../../../forge-game/src/main/java/forge/game/player/RegisteredPlayer.java) · [Deck format checks](../../../forge-core/src/main/java/forge/deck/DeckFormat.java)
