package forge.analytics.engine;

import forge.StaticData;
import forge.ai.AiAbilityDecision;
import forge.ai.ComputerUtilAbility;
import forge.ai.ComputerUtilCost;
import forge.ai.LobbyPlayerAi;
import forge.ai.PlayerControllerAi;
import forge.ai.ability.ChangeZoneAi;
import forge.ai.ability.PumpAllAi;
import forge.analytics.AnalyticsWorker;
import forge.analytics.metrics.GameResult;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameEndReason;
import forge.game.GameEntityCounterTable;
import forge.game.GameRules;
import forge.game.GameStage;
import forge.game.GameType;
import forge.game.Match;
import forge.game.ability.AbilityKey;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.combat.Combat;
import forge.game.event.GameEventGameRestarted;
import forge.game.event.GameEventGameStarted;
import forge.game.event.GameEventSnapshotRestored;
import forge.game.event.GameEventTurnBegan;
import forge.game.event.GameEventTurnEnded;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.TriggerType;
import forge.game.zone.ZoneType;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

public class ForgeCommanderTest {
    private Path assets;

    @BeforeClass
    public void initializeForge() {
        System.setProperty("java.awt.headless", "true");
        assets = Path.of(System.getProperty("forge.analytics.testAssets")).toAbsolutePath().normalize();
        AnalyticsWorker.initializeForge(assets);
    }

    @Test
    public void importsTextWithAnExplicitCommanderAndRejectsUnknownCards() {
        Path path = Path.of("White deck.txt");
        String text = "Commander\n1 Isamaru, Hound of Konda\n\nDeck\n99 Plains\n";
        Deck deck = CommanderDecks.read(path, text.getBytes(StandardCharsets.UTF_8));
        assertEquals(deck.getName(), "White deck");
        assertEquals(deck.getCommanders().get(0).getName(), "Isamaru, Hound of Konda");
        assertEquals(deck.getMain().countAll(), 99);

        IllegalArgumentException unknown = expectThrows(IllegalArgumentException.class, () ->
                CommanderDecks.read(path, (text + "1 Made Up Card Name\n").getBytes(StandardCharsets.UTF_8)));
        assertTrue(unknown.getMessage().contains("Made Up Card Name"));
        IllegalArgumentException missingCommander = expectThrows(IllegalArgumentException.class, () ->
                CommanderDecks.read(path, text.replace("Commander\n", "").getBytes(StandardCharsets.UTF_8)));
        assertTrue(missingCommander.getMessage().contains("explicit Commander section"));
    }

    @Test
    public void countsActualDrawsAndCompletedOwnTurns() {
        Fixture fixture = new Fixture();
        Player focus = fixture.player(0);
        for (int i = 0; i < 4; i++) {
            putCard(focus, "Forest", ZoneType.Library);
        }
        fixture.game.setAge(GameStage.Mulligan);
        focus.drawCards(1);
        fixture.game.setAge(GameStage.Play);
        fixture.beginTurn(0, 1);
        Card narset = putCard(fixture.player(1), "Narset, Parter of Veils", ZoneType.Hand);
        fixture.game.getAction().moveToPlay(narset, null, AbilityKey.newMap());

        assertEquals(focus.drawCards(2).size(), 1);
        Card putIntoHand = focus.getCardsIn(ZoneType.Library).getFirst();
        fixture.game.getAction().moveTo(focus.getZone(ZoneType.Hand), putIntoHand, null);
        focus.playLand(focus.getCardsIn(ZoneType.Hand).getFirst(), null);
        fixture.game.fireEvent(new GameEventTurnEnded()); // A cleanup pass before counters roll over.
        fixture.game.onCleanupPhase();
        fixture.game.fireEvent(new GameEventTurnEnded());
        fixture.beginTurn(1, 2);
        assertEquals(focus.drawCards(1).size(), 1);

        GameResult result = fixture.drawGame();
        GameResult.SeatResult seat = result.seats().get(0);
        assertEquals(seat.cardsDrawn(), Integer.valueOf(2));
        assertEquals(seat.landsPlayed(), Integer.valueOf(1));
        assertEquals(seat.completedOwnTurns(), Integer.valueOf(1));
        assertEquals(seat.ownTurnsWithoutLandPlay(), Integer.valueOf(0));
        assertEquals(result.seats().get(1).completedOwnTurns(), Integer.valueOf(0));
        assertTrue(result.draw());
        assertNull(result.winningSeat());
        assertNull(seat.lossGameTurn());
    }

    @Test
    public void attributesResolvedDamageToControllerAndTracksAnEarlyLoss() {
        Fixture fixture = new Fixture();
        fixture.beginTurn(0, 1);
        Player owner = fixture.player(0);
        Player controller = fixture.player(1);
        Player target = fixture.player(2);
        Card source = putCard(owner, "Grizzly Bears", ZoneType.Battlefield);
        source.setController(controller, fixture.game.getNextTimestamp());
        GameEntityCounterTable counters = new GameEntityCounterTable();
        target.addDamageAfterPrevention(0, source, null, false, counters);
        target.loseLife(3, false, false, null);
        target.addDamageAfterPrevention(5, source, null, false, counters);
        controller.addDamageAfterPrevention(2, source, null, false, counters);
        target.concede();
        fixture.game.onPlayerLost(target);
        fixture.game.onCleanupPhase();
        fixture.beginTurn(1, 2);
        for (Player player : List.of(owner, fixture.player(3))) {
            player.concede();
            fixture.game.onPlayerLost(player);
        }
        fixture.game.setGameOver(GameEndReason.AllOpponentsLost);

        GameResult result = fixture.result();
        assertEquals(result.winningSeat(), Integer.valueOf(2));
        assertFalse(result.draw());
        assertEquals(result.seats().get(0).damageDealt(), Integer.valueOf(0));
        assertEquals(result.seats().get(1).damageDealt(), Integer.valueOf(5));
        assertEquals(result.seats().get(1).damageTaken(), Integer.valueOf(2));
        assertEquals(result.seats().get(2).damageTaken(), Integer.valueOf(5));
        assertEquals(result.seats().get(2).lossGameTurn(), Integer.valueOf(1));
        assertEquals(result.seats().get(0).ownTurnsWithoutLandPlay(), Integer.valueOf(1));
        assertEquals(result.seats().get(0).ownTurnsEndingWithEmptyHand(), Integer.valueOf(1));
    }

    @Test
    public void reportsUnsupportedGameHistoryWithoutPublishingPartialCounters() {
        Fixture fixture = new Fixture();
        fixture.beginTurn(0, 1);
        fixture.game.getPhaseHandler().restart();
        fixture.game.fireEvent(new GameEventGameRestarted(fixture.player(0).getView()));
        fixture.beginTurn(0, 1);
        fixture.game.fireEvent(new GameEventSnapshotRestored(false));
        GameResult result = fixture.drawGame();
        assertEquals(result.incompleteMetricsReasons(), List.of("game_restarted", "snapshot_restored"));
        assertNull(result.seats().get(0).cardsDrawn());
        assertNull(result.seats().get(0).damageDealt());
        assertTrue(result.draw());
        assertEquals(result.startingSeat(), Integer.valueOf(1));
    }

    @Test
    public void terminalCleanupLeavesOnlyDrawTotalsUnknown() {
        Fixture fixture = new Fixture();
        fixture.beginTurn(0, 1);
        fixture.game.fireEvent(new GameEventTurnEnded());
        GameResult result = fixture.drawGame();
        assertEquals(result.incompleteMetricsReasons(), List.of("game_ended_after_cleanup_event"));
        assertNull(result.seats().get(0).cardsDrawn());
        assertEquals(result.seats().get(0).damageDealt(), Integer.valueOf(0));
        assertTrue(result.draw());
    }

    @Test
    public void sacrificesSelflessSpiritToSaveArthurFromLethalCombatDamage() {
        for (AiSearchMode mode : AiSearchMode.values()) {
            Fixture fixture = new Fixture();
            mode.configure(fixture.game);
            assertEquals(fixture.game.getAIFlatMonteCarlo(), mode == AiSearchMode.FLAT_MONTE_CARLO);
            Player defender = fixture.player(0);
            Player attacker = fixture.player(3);
            Card arthur = putCard(defender, "Arthur, Marigold Knight", ZoneType.Battlefield);
            Card beza = putCard(defender, "Beza, the Bounding Spring", ZoneType.Battlefield);
            Card spirit = putCard(defender, "Selfless Spirit", ZoneType.Battlefield);
            spirit.setTapped(true);
            Card scrapgorger = putCard(attacker, "Armored Scrapgorger", ZoneType.Battlefield);
            scrapgorger.setBasePower(5);
            scrapgorger.setBaseToughness(8);
            fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_BLOCKERS, attacker, 25);
            Combat combat = new Combat(attacker);
            combat.addAttacker(scrapgorger, defender);
            combat.addBlocker(scrapgorger, arthur);
            combat.addBlocker(scrapgorger, beza);
            fixture.game.getPhaseHandler().setCombat(combat);

            SpellAbility candidate = ComputerUtilAbility.getSpellAbilities(new CardCollection(spirit), defender)
                    .stream().filter(ability -> ability.getHostCard().equals(spirit)).findFirst().orElseThrow();
            candidate.setActivatingPlayer(defender);
            assertTrue(candidate.canPlay());
            assertTrue(ComputerUtilCost.canPayCost(candidate, defender, false));
            AiAbilityDecision score = new PumpAllAi().canPlayWithSubs(defender, candidate);
            List<SpellAbility> selection = defender.getController().chooseSpellAbilityToPlay();
            assertTrue(score.willingToPlay(), mode.option() + " rejected the sacrifice: " + score);
            assertTrue(selection != null && selection.stream().anyMatch(ability -> ability.getHostCard().equals(spirit)),
                    mode.option() + " did not choose Selfless Spirit");

            scrapgorger.setBasePower(1);
            assertFalse(ComputerUtilCost.checkSacrificeCost(defender, candidate.getPayCosts(), spirit, candidate),
                    "Spirit should stay on the battlefield when neither blocker needs protection");
        }
    }

    @Test
    public void attacksWithArthurWhenSpiritAlreadyAttacksAndASecondDefenderIsOpen() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Player defended = fixture.player(1);
        Player open = fixture.player(2);
        Card arthur = putCard(pilot, "Arthur, Marigold Knight", ZoneType.Battlefield);
        Card spirit = putCard(pilot, "Selfless Spirit", ZoneType.Battlefield);
        putCard(pilot, "Beza, the Bounding Spring", ZoneType.Battlefield).setSickness(true);
        spirit.setSickness(false);
        putCard(defended, "The Foretold Soldier", ZoneType.Battlefield);
        putCard(fixture.player(3), "The Foretold Soldier", ZoneType.Battlefield);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_ATTACKERS, pilot, 22);
        Combat combat = new Combat(pilot);
        fixture.game.getPhaseHandler().setCombat(combat);
        combat.addAttacker(spirit, defended);

        ((PlayerControllerAi) pilot.getController()).getAi().declareAttackers(pilot, combat);
        assertTrue(combat.isAttacking(spirit));
        assertEquals(combat.getDefenderByAttacker(arthur), open);
    }

    @Test
    public void blinksGearhulkInResponseToArthursEndOfCombatReturn() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card arthur = putCard(pilot, "Arthur, Marigold Knight", ZoneType.Battlefield);
        Card gearhulk = putCard(pilot, "Combustible Gearhulk", ZoneType.Battlefield);
        putCard(pilot, "Fblthp, the Lost", ZoneType.Battlefield);
        Card cloudshift = putCard(pilot, "Cloudshift", ZoneType.Hand);
        putCard(pilot, "Plains", ZoneType.Battlefield);
        SpellAbility blink = cloudshift.getFirstSpellAbility().copy(pilot);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_ATTACKERS, pilot, 28);

        arthur.addRemembered(gearhulk);
        SpellAbility dig = arthur.getTriggers().stream().filter(trigger -> trigger.getMode() == TriggerType.Attacks)
                .findFirst().orElseThrow().ensureAbility();
        SpellAbility delayedReturn = dig.getSubAbility();
        delayedReturn.setActivatingPlayer(pilot);
        delayedReturn.resolve();
        assertFalse(new ChangeZoneAi().canPlayWithSubs(pilot, blink).willingToPlay());

        fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_END, pilot, false, 28);
        fixture.game.getTriggerHandler().runTrigger(TriggerType.Phase, AbilityKey.mapFromPlayer(pilot), false);
        fixture.game.getStack().addAllTriggeredAbilitiesToStack();
        assertFalse(fixture.game.getStack().isEmpty());
        assertTrue(new ChangeZoneAi().canPlayWithSubs(pilot, blink).willingToPlay());
        assertEquals(blink.getTargets().getFirstTargetedCard(), gearhulk);
        assertTrue(ComputerUtilCost.canPayCost(blink, pilot, false));
        List<SpellAbility> chosen = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(chosen != null && chosen.stream().anyMatch(ability ->
                ability.getHostCard().equals(cloudshift) && gearhulk.equals(ability.getTargets().getFirstTargetedCard())));
    }

    private static Card putCard(Player player, String name, ZoneType zone) {
        Card card = Card.fromPaperCard(StaticData.instance().getCommonCards().getCard(name), player);
        player.getZone(zone).add(card);
        return card;
    }

    private final class Fixture {
        final Game game;
        final ForgeGameMetrics metrics;

        Fixture() {
            List<RegisteredPlayer> registrations = new ArrayList<>();
            List<ForgeCommander.SeatMetadata> metadata = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                LobbyPlayerAi ai = new LobbyPlayerAi("Seat " + i, null);
                ai.setAiProfile("Default");
                registrations.add(RegisteredPlayer.forCommander(new Deck("Test deck " + i)).setPlayer(ai));
                metadata.add(new ForgeCommander.SeatMetadata(new GameResult.DeckInput("test.dck", "Test deck " + i, ""),
                        "Default", ""));
            }
            GameRules rules = new GameRules(GameType.Commander);
            rules.setAppliedVariants(EnumSet.of(GameType.Commander));
            game = new Match(rules, registrations, "Metrics fixture").createGame();
            game.setNoGUIUser();
            game.setAge(GameStage.Play);
            metrics = new ForgeGameMetrics(game, metadata);
            game.subscribeToEvents(metrics);
            game.fireEvent(new GameEventGameStarted(GameType.Commander, player(0), game.getRegisteredPlayers()));
        }

        Player player(int index) {
            return game.getRegisteredPlayers().get(index);
        }

        void beginTurn(int active, int turn) {
            Player player = player(active);
            game.getPhaseHandler().devModeSet(PhaseType.MAIN1, player, turn);
            game.fireEvent(new GameEventTurnBegan(player.getView(), turn));
        }

        GameResult drawGame() {
            game.getRegisteredPlayers().forEach(Player::intentionalDraw);
            game.setGameOver(GameEndReason.Draw);
            return result();
        }

        GameResult result() {
            return metrics.result(123, 1, "test", assets, 0, AiSearchMode.HEURISTIC);
        }
    }
}
