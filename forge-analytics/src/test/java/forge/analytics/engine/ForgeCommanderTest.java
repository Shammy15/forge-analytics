package forge.analytics.engine;

import forge.StaticData;
import forge.ai.AIOption;
import forge.ai.AiAbilityDecision;
import forge.ai.AiProfileUtil;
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
import java.nio.file.Files;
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
        assertEquals(result.turnActivity().size(), 2);
        GameResult.TurnActivity firstTurn = result.turnActivity().get(0);
        assertTrue(firstTurn.completed());
        assertEquals(firstTurn.seats().get(0).cardsDrawn(), Integer.valueOf(1));
        assertEquals(firstTurn.seats().get(0).landsPlayed(), 1);
        assertEquals(firstTurn.seats().get(1).nonlandEntries(), 1);
        assertEquals(result.turnActivity().get(1).seats().get(0).cardsDrawn(), Integer.valueOf(1));
        assertFalse(result.turnActivity().get(1).completed());
    }

    @Test
    public void recordsSpellPaymentAndOpponentTargetedResolution() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Player opponent = fixture.player(1);
        Card island = putCard(pilot, "Island", ZoneType.Battlefield);
        island.setGamePieceType(forge.card.GamePieceType.TOKEN);
        Card pongify = putCard(pilot, "Pongify", ZoneType.Hand);
        Card bear = putCard(opponent, "Grizzly Bears", ZoneType.Battlefield);
        fixture.beginTurn(0, 3);

        SpellAbility cast = pongify.getFirstSpellAbility().copy(pilot);
        cast.getTargets().add(bear);
        assertTrue(forge.ai.ComputerUtil.playStack(cast, pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        GameResult result = fixture.drawGame();
        GameResult.TurnActivity activity = result.turnActivity().get(0);
        assertEquals(activity.seats().get(0).spellsCast(), 1);
        assertEquals(activity.seats().get(0).opposingObjectResolutions(), 1);
        assertEquals(activity.seats().get(1).nonlandExits(), 1);
        assertEquals(activity.seats().get(1).tokenEntries(), 1);
        GameResult.Cast recorded = result.casts().get(0);
        assertEquals(recorded.card(), "Pongify");
        assertEquals(recorded.origin(), "Hand");
        assertEquals(recorded.manaSpent(), 1);
        assertEquals(recorded.tokenManaSpent(), 1);
        assertEquals(result.battlefieldExits().get(0).cardId(), bear.getId());
        assertEquals(result.battlefieldExits().get(0).seat(), 2);
        assertEquals(result.manaProduction().size(), 1);
        GameResult.ManaProduction production = result.manaProduction().get(0);
        assertEquals(production.cardId(), island.getId());
        assertEquals(production.seat(), 1);
        assertEquals(production.amount(), 1);
        assertTrue(production.token());
        assertEquals(recorded.phase(), PhaseType.MAIN1.name());
        GameResult.TurnState initial = result.turnStates().get(0);
        assertEquals(initial.boundary(), "START");
        assertEquals(initial.gameTurn(), 3);
        assertEquals(initial.activeSeat(), 1);
        assertEquals(initial.seats().get(0).hand().get(0).cardId(), pongify.getId());
        assertTrue(initial.seats().get(0).battlefield().get(0).card().token());
        assertFalse(initial.seats().get(0).battlefield().get(0).potentialManaAbilities().isEmpty());
        GameResult.TurnState end = result.turnStates().get(1);
        assertEquals(end.boundary(), "GAME_END");
        assertTrue(end.seats().get(0).hand().isEmpty());
        assertTrue(end.seats().get(1).graveyard().stream().anyMatch(card -> card.cardId() == bear.getId()));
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
        assertTrue(result.turnActivity().isEmpty());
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
    public void chivalricAllianceAddsAnAttackerWithoutAttackingWithTheEnchantment() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Player defended = fixture.player(1);
        Player open = fixture.player(2);
        Card alliance = putCard(pilot, "Chivalric Alliance", ZoneType.Battlefield);
        Card spirit = putCard(pilot, "Selfless Spirit", ZoneType.Battlefield);
        Card beza = putCard(pilot, "Beza, the Bounding Spring", ZoneType.Battlefield);
        spirit.setSickness(false);
        beza.setSickness(false);
        putCard(defended, "The Foretold Soldier", ZoneType.Battlefield);
        putCard(fixture.player(3), "The Foretold Soldier", ZoneType.Battlefield);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_ATTACKERS, pilot, 22);
        Combat combat = new Combat(pilot);
        fixture.game.getPhaseHandler().setCombat(combat);
        combat.addAttacker(spirit, defended);

        ((PlayerControllerAi) pilot.getController()).getAi().declareAttackers(pilot, combat);
        assertTrue(combat.isAttacking(spirit));
        assertEquals(combat.getDefenderByAttacker(beza), open);
        assertFalse(combat.isAttacking(alliance));
        var params = AbilityKey.mapFromPlayer(pilot);
        params.put(AbilityKey.AttackingPlayer, pilot);
        params.put(AbilityKey.Attackers, combat.getAttackers());
        assertTrue(alliance.getTriggers().stream().anyMatch(trigger -> trigger.performTest(params)));
    }

    @Test
    public void savesASneakedCreatureFromTheEndStepSacrifice() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card sneakAttack = putCard(pilot, "Sneak Attack", ZoneType.Battlefield);
        Card angel = putCard(pilot, "Serra Angel", ZoneType.Battlefield);
        Card cloudshift = putCard(pilot, "Cloudshift", ZoneType.Hand);
        putCard(pilot, "Plains", ZoneType.Battlefield);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN1, pilot, 28);

        // Resolve the same sub-ability that grants haste and registers Sneak Attack's sacrifice.
        sneakAttack.addRemembered(angel);
        SpellAbility animate = sneakAttack.getNonManaAbilities().stream().filter(SpellAbility::isActivatedAbility)
                .findFirst().orElseThrow().getSubAbility();
        animate.setActivatingPlayer(pilot);
        animate.resolve();

        fixture.game.getPhaseHandler().devModeSet(PhaseType.END_OF_TURN, pilot, false, 28);
        fixture.game.getTriggerHandler().runTrigger(TriggerType.Phase, AbilityKey.mapFromPlayer(pilot), false);
        fixture.game.getStack().addAllTriggeredAbilitiesToStack();
        assertFalse(fixture.game.getStack().isEmpty());

        var chosen = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(chosen != null && !chosen.isEmpty());
        SpellAbility blink = chosen.get(0);
        assertEquals(blink.getHostCard(), cloudshift);
        assertEquals(blink.getTargets().getFirstTargetedCard(), angel);
        assertTrue(forge.ai.ComputerUtil.playStack(blink, pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        fixture.game.getStack().resolveStack();
        Card returned = fixture.game.getCardState(angel);
        assertTrue(returned.isInPlay());
        assertFalse(returned.equalsWithGameTimestamp(angel));
    }

    @Test
    public void blinksGearhulkInResponseToArthursEndOfCombatReturn() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card arthur = putCard(pilot, "Arthur, Marigold Knight", ZoneType.Battlefield);
        Card gearhulk = putCard(pilot, "Combustible Gearhulk", ZoneType.Battlefield);
        putCard(pilot, "Fblthp, the Lost", ZoneType.Battlefield);
        Card cloudshift = putCard(pilot, "Cloudshift", ZoneType.Hand);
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
        assertFalse(ComputerUtilCost.canPayCost(blink, pilot, false));
        List<SpellAbility> unaffordable = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(unaffordable == null || unaffordable.stream().noneMatch(ability -> ability.getHostCard().equals(cloudshift)));

        putCard(pilot, "Plains", ZoneType.Battlefield);
        List<SpellAbility> chosen = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(chosen != null && !chosen.isEmpty());
        SpellAbility response = chosen.get(0);
        assertEquals(response.getHostCard(), cloudshift);
        assertEquals(response.getTargets().getFirstTargetedCard(), gearhulk);
        assertTrue(forge.ai.ComputerUtil.playStack(response, pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        fixture.game.getStack().resolveStack();
        Card returned = fixture.game.getCardState(gearhulk);
        assertTrue(returned.isInPlay());
        assertFalse(returned.equalsWithGameTimestamp(gearhulk));
    }

    @Test
    public void modalCommanderFacePreferenceWorksForDifferentCommanders() throws Exception {
        Path profiles = Files.createTempDirectory("forge-commander-face-profiles-");
        Files.writeString(profiles.resolve("PreferBack.ai"), "MODAL_COMMANDER_FACE_PREFERENCE=back\n");
        Files.writeString(profiles.resolve("PreferFront.ai"), "MODAL_COMMANDER_FACE_PREFERENCE=front\n");
        AiProfileUtil.loadAllProfiles(profiles.toString());
        try {
            Fixture fixture = new Fixture();
            Player pilot = fixture.player(0);
            Card commander = putCard(pilot, "Esika, God of the Tree", ZoneType.Command);
            pilot.addCommander(commander);
            Card plains = putCard(pilot, "Plains", ZoneType.Battlefield);
            Card island = putCard(pilot, "Island", ZoneType.Battlefield);
            for (String basic : List.of("Swamp", "Mountain", "Forest", "Forest")) {
                putCard(pilot, basic, ZoneType.Battlefield);
            }
            fixture.beginTurn(0, 13);
            LobbyPlayerAi lobby = (LobbyPlayerAi) pilot.getLobbyPlayer();
            lobby.setAiProfile("PreferBack");
            assertEquals(pilot.getController().chooseSpellAbilityToPlay().get(0).getCardState().getName(),
                    "The Prismatic Bridge");
            PlayerControllerAi controller = (PlayerControllerAi) pilot.getController();
            controller.getAi().setUseSimulation(AIOption.USE_FULL_SIMULATION);
            assertEquals(controller.chooseSpellAbilityToPlay().get(0).getCardState().getName(), "The Prismatic Bridge");
            controller.getAi().setUseSimulation(null);
            lobby.setAiProfile("PreferFront");
            assertEquals(pilot.getController().chooseSpellAbilityToPlay().get(0).getCardState().getName(),
                    "Esika, God of the Tree");
            plains.setTapped(true);
            island.setTapped(true);
            assertEquals(pilot.getController().chooseSpellAbilityToPlay().get(0).getCardState().getName(),
                    "Esika, God of the Tree");
            lobby.setAiProfile("PreferBack");
            List<SpellAbility> choices = pilot.getController().chooseSpellAbilityToPlay();
            assertTrue(choices == null || choices.stream().noneMatch(ability -> ability.getHostCard().equals(commander)));

            Fixture waiting = new Fixture();
            Player other = waiting.player(0);
            other.addCommander(putCard(other, "Norman Osborn", ZoneType.Command));
            putCard(other, "Island", ZoneType.Battlefield);
            putCard(other, "Swamp", ZoneType.Battlefield);
            waiting.beginTurn(0, 5);
            ((LobbyPlayerAi) other.getLobbyPlayer()).setAiProfile("PreferBack");
            putCard(other, "Mountain", ZoneType.Battlefield);
            putCard(other, "Mountain", ZoneType.Battlefield);
            putCard(other, "Big Score", ZoneType.Hand);
            putCard(other, "Dimir Signet", ZoneType.Hand);
            assertEquals(other.getController().chooseSpellAbilityToPlay().get(0).getCardState().getName(),
                    "Green Goblin");
        } finally {
            AiProfileUtil.loadAllProfiles(assets.resolve("res/ai").toString());
        }
    }

    @Test
    public void paysForGreenWithBrushlandOnlyIfTheDamageImprovesReanimation() {
        for (int lifeAlreadyLost : List.of(0, 1)) {
            Fixture fixture = new Fixture();
            Player pilot = fixture.player(0);
            putCard(pilot, "Betor, Ancestor's Voice", ZoneType.Battlefield);
            putCard(pilot, "Essence Warden", ZoneType.Graveyard);
            Card forest = putCard(pilot, "Forest", ZoneType.Battlefield);
            Card brushland = putCard(pilot, "Brushland", ZoneType.Battlefield);
            Card mystic = putCard(pilot, "Elvish Mystic", ZoneType.Hand);
            fixture.beginTurn(0, 13);
            pilot.setLifeLostThisTurn(lifeAlreadyLost);

            SpellAbility cast = mystic.getFirstSpellAbility();
            cast.setActivatingPlayer(pilot);
            pilot.getController().playChosenSpellAbility(cast);

            assertEquals(brushland.isTapped(), lifeAlreadyLost == 0);
            assertEquals(forest.isTapped(), lifeAlreadyLost == 1);
            assertEquals(pilot.getLifeLostThisTurn(), 1);
        }
    }

    @Test
    public void usesPainfulPaymentWhenAnotherUntappedSourceCanFinishTheLifeLossPlan() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        putCard(pilot, "Betor, Ancestor's Voice", ZoneType.Battlefield);
        putCard(pilot, "Songbird, Sonic Screamer", ZoneType.Graveyard);
        Card forest = putCard(pilot, "Forest", ZoneType.Battlefield);
        Card brushland = putCard(pilot, "Brushland", ZoneType.Battlefield);
        Card caves = putCard(pilot, "Caves of Koilos", ZoneType.Battlefield);
        Card mystic = putCard(pilot, "Elvish Mystic", ZoneType.Hand);
        fixture.beginTurn(0, 13);

        SpellAbility cast = mystic.getFirstSpellAbility();
        cast.setActivatingPlayer(pilot);
        assertTrue(forge.ai.ComputerUtil.playStack(cast, pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        assertTrue(brushland.isTapped());
        assertFalse(forest.isTapped());
        assertEquals(pilot.getLifeLostThisTurn(), 1);

        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN2, pilot, 13);
        SpellAbility tap = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(tap.getHostCard(), caves);
        pilot.getController().playChosenSpellAbility(tap);
        assertEquals(pilot.getLifeLostThisTurn(), 2);
    }

    @Test
    public void paysLifeWithIdleManaSourcesToRaiseTheEndStepReanimationLimit() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        putCard(pilot, "Betor, Ancestor's Voice", ZoneType.Battlefield);
        putCard(pilot, "Songbird, Sonic Screamer", ZoneType.Graveyard);
        putCard(pilot, "Caves of Koilos", ZoneType.Battlefield);
        putCard(pilot, "Talisman of Unity", ZoneType.Battlefield);
        putCard(pilot, "Brushland", ZoneType.Battlefield);
        fixture.beginTurn(0, 13);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN2, pilot, 13);

        for (int loss = 1; loss <= 2; loss++) {
            SpellAbility tap = pilot.getController().chooseSpellAbilityToPlay().get(0);
            assertTrue(tap.isManaAbility());
            pilot.getController().playChosenSpellAbility(tap);
            assertEquals(pilot.getLifeLostThisTurn(), loss);
        }
        assertNull(pilot.getController().chooseSpellAbilityToPlay());
    }

    @Test
    public void paysLifeForAnActivatedCounterPayoffOnlyWhenItWillImprove() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card willowdusk = putCard(pilot, "Willowdusk, Essence Seer", ZoneType.Battlefield);
        willowdusk.setSickness(false);
        putCard(pilot, "Soul Warden", ZoneType.Battlefield);
        putCard(pilot, "Talisman of Unity", ZoneType.Battlefield);
        fixture.beginTurn(0, 13);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN2, pilot, 13);

        pilot.setLifeGainedThisTurn(2);
        List<SpellAbility> withLifeGain = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(withLifeGain == null || withLifeGain.stream().noneMatch(SpellAbility::isManaAbility));
        pilot.setLifeGainedThisTurn(0);
        SpellAbility mana = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertTrue(mana.isManaAbility());
        pilot.getController().playChosenSpellAbility(mana);
        assertEquals(pilot.getLifeLostThisTurn(), 1);
        SpellAbility counters = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(counters.getHostCard(), willowdusk);
        assertFalse(counters.isManaAbility());
    }

    @Test
    public void usesAnOutletAndPrefersAFreeMayhemDiscard() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card goblin = putCard(pilot, "Norman Osborn", ZoneType.Battlefield);
        goblin.setState(forge.card.CardStateName.Backside, true);
        Card frog = putCard(pilot, "Psychic Frog", ZoneType.Battlefield);
        Card signet = putCard(pilot, "Dimir Signet", ZoneType.Hand);
        Card expensive = putCard(pilot, "Abomination, World Ravager", ZoneType.Hand);
        Card bigScore = putCard(pilot, "Big Score", ZoneType.Hand);
        fixture.beginTurn(0, 13);

        SpellAbility activation = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(activation.getHostCard(), frog);
        assertTrue(signet.isInZone(ZoneType.Hand));

        assertTrue(forge.ai.ComputerUtil.playStack(activation, pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        Card discarded = fixture.game.getCardState(signet);
        assertTrue(discarded.isInZone(ZoneType.Graveyard));
        SpellAbility cast = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(cast.getHostCard(), discarded);
        assertTrue(cast.isMayhem());
        assertTrue(forge.ai.ComputerUtil.playStack(cast, pilot, fixture.game));
        fixture.game.getStack().resolveStack();

        Card talisman = putCard(pilot, "Talisman of Indulgence", ZoneType.Hand);
        for (int i = 0; i < 4; i++) {
            putCard(pilot, "Mountain", ZoneType.Battlefield);
        }
        SpellAbility score = bigScore.getFirstSpellAbility();
        score.setActivatingPlayer(pilot);
        assertTrue(forge.ai.ComputerUtil.playStack(score, pilot, fixture.game));
        assertTrue(fixture.game.getCardState(talisman).isInZone(ZoneType.Graveyard));
        assertTrue(fixture.game.getCardState(expensive).isInZone(ZoneType.Hand));
    }

    @Test
    public void choosesDiscountedBlitzWhenTheNormalCastIsUnaffordable() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card henzie = putCard(pilot, "Henzie \"Toolbox\" Torre", ZoneType.Command);
        pilot.addCommander(henzie);
        List<Card> sources = List.of(putCard(pilot, "Forest", ZoneType.Battlefield),
                putCard(pilot, "Swamp", ZoneType.Battlefield), putCard(pilot, "Mountain", ZoneType.Battlefield));
        fixture.beginTurn(0, 13);

        assertTrue(forge.ai.ComputerUtil.playStack(henzie.getFirstSpellAbility().copy(pilot), pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        assertTrue(fixture.game.getCardState(henzie).isInPlay());
        sources.forEach(source -> source.setTapped(false));

        Card solemn = putCard(pilot, "Solemn Simulacrum", ZoneType.Hand);
        assertFalse(ComputerUtilCost.canPayCost(solemn.getFirstSpellAbility().copy(pilot), pilot, false));
        List<SpellAbility> plays = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(plays != null && !plays.isEmpty());
        SpellAbility blitz = plays.get(0);
        assertEquals(blitz.getHostCard(), solemn);
        assertTrue(blitz.isBlitz());
        assertTrue(forge.ai.ComputerUtil.playStack(blitz, pilot, fixture.game));
        assertEquals(blitz.getTotalManaSpent(), 3);
        fixture.game.getStack().resolveStack();
        assertTrue(fixture.game.getCardState(solemn).isInPlay());
    }

    @Test
    public void prefersBlitzForEntryAndAttackWhenTheNormalCastIsAffordable() {
        assertPrefersBlitzWithAffordableNormalCast("Roxanne, Starfall Savant", PhaseType.MAIN1, "Forest", "Mountain", 4, false);
    }

    @Test
    public void prefersBlitzForAttackAndDeathWhenTheNormalCastIsAffordable() {
        assertPrefersBlitzWithAffordableNormalCast("Balor", PhaseType.MAIN1, "Mountain", "Mountain", 4, true);
    }

    @Test
    public void prefersBlitzForEntryAndDeathAfterCombat() {
        assertPrefersBlitzWithAffordableNormalCast("Solemn Simulacrum", PhaseType.MAIN2, "Forest", "Mountain", 3, false);
    }

    private void assertPrefersBlitzWithAffordableNormalCast(String creature, PhaseType phase,
                                                            String extraLand, String otherLand, int blitzCost,
                                                            boolean opponentArtifact) {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card henzie = putCard(pilot, "Henzie \"Toolbox\" Torre", ZoneType.Command);
        pilot.addCommander(henzie);
        List<Card> sources = List.of(putCard(pilot, "Forest", ZoneType.Battlefield),
                putCard(pilot, "Swamp", ZoneType.Battlefield), putCard(pilot, "Mountain", ZoneType.Battlefield));
        fixture.beginTurn(0, 13);
        assertTrue(forge.ai.ComputerUtil.playStack(henzie.getFirstSpellAbility().copy(pilot), pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        sources.forEach(source -> source.setTapped(false));
        putCard(pilot, extraLand, ZoneType.Battlefield);
        putCard(pilot, otherLand, ZoneType.Battlefield);
        fixture.game.getPhaseHandler().devModeSet(phase, pilot, 13);

        if (opponentArtifact) {
            // Balor's existing cast heuristic expects a legal artifact sacrifice target.
            putCard(fixture.player(1), "Sol Ring", ZoneType.Battlefield);
        }
        Card card = putCard(pilot, creature, ZoneType.Hand);
        assertTrue(ComputerUtilCost.canPayCost(card.getFirstSpellAbility().copy(pilot), pilot, false));
        List<SpellAbility> plays = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(plays != null && !plays.isEmpty());
        SpellAbility chosen = plays.get(0);
        assertEquals(chosen.getHostCard(), card);
        assertTrue(chosen.isBlitz());
        assertTrue(forge.ai.ComputerUtil.playStack(chosen, pilot, fixture.game));
        assertEquals(chosen.getTotalManaSpent(), blitzCost);
    }

    @Test
    public void savesManaForCombatExileUnlessEquipmentEnablesTheAttack() {
        for (String engine : List.of("Cait Sith, Fortune Teller", "Laelia, the Blade Reforged")) {
            Fixture fixture = new Fixture();
            Player pilot = fixture.player(0);
            putCard(pilot, engine, ZoneType.Battlefield).setSickness(false);
            Card boots = putCard(pilot, "Swiftfoot Boots", ZoneType.Battlefield);
            putCard(pilot, "Mountain", ZoneType.Battlefield);
            putCard(pilot, "Mountain", ZoneType.Battlefield);
            putCard(pilot, "Boros Signet", ZoneType.Library);
            fixture.beginTurn(0, 13);
            var plays = pilot.getController().chooseSpellAbilityToPlay();
            assertTrue(plays == null || plays.isEmpty(), engine);
            putCard(pilot, "Mountain", ZoneType.Battlefield);
            assertEquals(pilot.getController().chooseSpellAbilityToPlay().get(0).getHostCard(), boots);
        }

        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        putCard(pilot, "Cait Sith, Fortune Teller", ZoneType.Battlefield).setSickness(true);
        Card boots = putCard(pilot, "Swiftfoot Boots", ZoneType.Battlefield);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        fixture.beginTurn(0, 13);
        assertEquals(pilot.getController().chooseSpellAbilityToPlay().get(0).getHostCard(), boots);
    }

    @Test
    public void waitsForCombatDamageToDiscountExileAccess() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        putCard(pilot, "Laelia, the Blade Reforged", ZoneType.Battlefield);
        for (int i = 0; i < 7; i++) {
            putCard(pilot, "Mountain", ZoneType.Battlefield);
        }
        Card insight = putCard(pilot, "Bloodsoaked Insight", ZoneType.Hand);
        for (int i = 1; i <= 3; i++) {
            putCard(fixture.player(i), "Mountain", ZoneType.Library);
        }
        fixture.beginTurn(0, 17);
        pilot.setLandsPlayedThisTurn(1);
        var plays = pilot.getController().chooseSpellAbilityToPlay();
        assertTrue(plays == null || plays.isEmpty());
        fixture.player(1).setLifeLostThisTurn(6);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN2, pilot, 17);
        SpellAbility cast = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(cast.getHostCard(), insight);
        assertTrue(forge.ai.ComputerUtil.playStack(cast, pilot, fixture.game));
        assertEquals(cast.getTotalManaSpent(), 2);
    }

    @Test
    public void spreadsAttacksForExileAccessButPreservesLethalDamage() {
        for (boolean lethal : List.of(false, true)) {
            Fixture fixture = new Fixture();
            Player pilot = fixture.player(0);
            for (String creature : List.of("Commander Liara Portyr", "Selfless Spirit", "Dauthi Voidwalker")) {
                putCard(pilot, creature, ZoneType.Battlefield).setSickness(false);
            }
            if (lethal) {
                for (int i = 1; i <= 3; i++) {
                    fixture.player(i).setLife(9, null);
                }
            }
            fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_ATTACKERS, pilot, 13);
            Combat combat = new Combat(pilot);
            fixture.game.getPhaseHandler().setCombat(combat);
            ((PlayerControllerAi) pilot.getController()).getAi().declareAttackers(pilot, combat);
            assertTrue(forge.game.combat.CombatUtil.validateAttackers(combat));
            assertEquals(combat.getAttackers().size(), 3);
            assertEquals(combat.getAttackersAndDefenders().values().stream().distinct().count(), lethal ? 1L : 3L);
        }
    }

    @Test
    public void splitsExileAttacksAcrossSurvivableBlockers() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        for (String creature : List.of("Commander Liara Portyr", "Grizzly Bears", "Grizzly Bears")) {
            putCard(pilot, creature, ZoneType.Battlefield).setSickness(false);
        }
        for (int i = 1; i <= 3; i++) {
            putCard(fixture.player(i), "Llanowar Elves", ZoneType.Battlefield);
        }
        fixture.game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_ATTACKERS, pilot, 13);
        Combat combat = new Combat(pilot);
        fixture.game.getPhaseHandler().setCombat(combat);
        ((PlayerControllerAi) pilot.getController()).getAi().declareAttackers(pilot, combat);
        assertTrue(forge.game.combat.CombatUtil.validateAttackers(combat));
        assertEquals(combat.getAttackersAndDefenders().values().stream().distinct().count(), 3L);
    }

    @Test
    public void spendsExilePermissionBeforeEquivalentHandPlays() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        Card resolve = putCard(pilot, "Wrenn's Resolve", ZoneType.Hand);
        Card signet = putCard(pilot, "Boros Signet", ZoneType.Library);
        Card land = putCard(pilot, "Mountain", ZoneType.Library);
        fixture.beginTurn(0, 5);
        assertTrue(forge.ai.ComputerUtil.playStack(resolve.getFirstSpellAbility().copy(pilot), pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        fixture.game.getAction().checkStaticAbilities();
        putCard(pilot, "Mountain", ZoneType.Hand);
        putCard(pilot, "Cait Sith, Fortune Teller", ZoneType.Hand);
        putCard(pilot, "Sol Ring", ZoneType.Exile);
        fixture.beginTurn(0, 9);
        SpellAbility landPlay = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(landPlay.getHostCard(), land);
        pilot.playLand(land, landPlay);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN2, pilot, 9);
        for (Card mountain : pilot.getLandsInPlay()) {
            mountain.setTapped(false);
        }
        SpellAbility chosen = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(chosen.getHostCard(), signet);
        assertTrue(forge.ai.ComputerUtil.playStack(chosen, pilot, fixture.game));
    }

    @Test
    public void castsVariableExileDrawBeforeOwnTurn() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        for (int i = 0; i < 4; i++) {
            putCard(pilot, "Mountain", ZoneType.Battlefield);
        }
        Card commune = putCard(pilot, "Commune with Lava", ZoneType.Hand);
        putCard(pilot, "Boros Signet", ZoneType.Library);
        putCard(pilot, "Mountain", ZoneType.Library);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.END_OF_TURN, fixture.player(3), 8);
        SpellAbility chosen = pilot.getController().chooseSpellAbilityToPlay().get(0);
        assertEquals(chosen.getHostCard(), commune);
        assertTrue(forge.ai.ComputerUtil.playStack(chosen, pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        assertEquals(pilot.getCardsIn(ZoneType.Exile).size(), 2);
    }

    @Test
    public void prioritizesUpkeepExileAccessWithAnExilePayoff() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        pilot.addCommander(putCard(pilot, "Fire Lord Zuko", ZoneType.Command));
        for (String land : List.of("Mountain", "Mountain", "Plains", "Swamp")) {
            putCard(pilot, land, ZoneType.Battlefield);
        }
        Card wasteland = putCard(pilot, "Wild Wasteland", ZoneType.Hand);
        putCard(pilot, "Cait Sith, Fortune Teller", ZoneType.Hand);
        fixture.game.getPhaseHandler().devModeSet(PhaseType.MAIN1, pilot, 13);
        var plays = pilot.getController().chooseSpellAbilityToPlay();
        assertEquals(plays.get(0).getHostCard(), wasteland);
        assertTrue(forge.ai.ComputerUtil.playStack(plays.get(0), pilot, fixture.game));
        fixture.game.getStack().resolveStack();
        assertTrue(fixture.game.getCardState(wasteland).isInPlay());
    }

    @Test
    public void discardsAnUncastableSpellForExileAccessButKeepsTheOnlyLand() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        putCard(pilot, "Party Thrasher", ZoneType.Battlefield);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        Card smaug = putCard(pilot, "Smaug, Wicked Worm", ZoneType.Hand);
        Card wasteland = putCard(pilot, "Wild Wasteland", ZoneType.Hand);
        putCard(pilot, "Commune with Lava", ZoneType.Hand);
        putCard(pilot, "Wrenn's Resolve", ZoneType.Library);
        putCard(pilot, "Mountain", ZoneType.Library);
        fixture.beginTurn(0, 17);
        fixture.game.getAction().checkStaticAbilities();
        fixture.game.getTriggerHandler().resetActiveTriggers();
        fixture.game.getTriggerHandler().runTrigger(TriggerType.Phase, AbilityKey.mapFromPlayer(pilot), false);
        fixture.game.getStack().addAllTriggeredAbilitiesToStack();
        fixture.game.getStack().resolveStack();
        assertTrue(fixture.game.getCardState(smaug).isInZone(ZoneType.Graveyard));
        assertTrue(fixture.game.getCardState(wasteland).isInZone(ZoneType.Hand));
        assertEquals(pilot.getCardsIn(ZoneType.Exile).size(), 2);

        Fixture guarded = new Fixture();
        Player other = guarded.player(0);
        putCard(other, "Party Thrasher", ZoneType.Battlefield);
        putCard(other, "Mountain", ZoneType.Battlefield);
        putCard(other, "Mountain", ZoneType.Battlefield);
        putCard(other, "Plains", ZoneType.Hand);
        putCard(other, "Swords to Plowshares", ZoneType.Hand);
        putCard(other, "Wrenn's Resolve", ZoneType.Library);
        putCard(other, "Mountain", ZoneType.Library);
        guarded.beginTurn(0, 9);
        guarded.game.getTriggerHandler().resetActiveTriggers();
        guarded.game.getTriggerHandler().runTrigger(TriggerType.Phase, AbilityKey.mapFromPlayer(other), false);
        guarded.game.getStack().addAllTriggeredAbilitiesToStack();
        guarded.game.getStack().resolveStack();
        assertEquals(other.getCardsIn(ZoneType.Hand).size(), 2);
        assertTrue(other.getCardsIn(ZoneType.Exile).isEmpty());
    }

    @Test
    public void previewsTheGraveyardDiscountWithoutACommanderPreference() {
        Fixture fixture = new Fixture();
        Player pilot = fixture.player(0);
        Card goblin = putCard(pilot, "Norman Osborn", ZoneType.Battlefield);
        goblin.setState(forge.card.CardStateName.Backside, true);
        Card looting = putCard(pilot, "Faithless Looting", ZoneType.Graveyard);
        putCard(pilot, "Mountain", ZoneType.Battlefield);
        fixture.beginTurn(0, 13);

        SpellAbility flashback = looting.getAllPossibleAbilities(pilot, false).stream()
                .filter(SpellAbility::isFlashback).findFirst().orElseThrow();
        assertTrue(pilot.getCommanders().isEmpty());
        assertTrue(ComputerUtilCost.canPayCost(flashback, pilot, false));
        assertNull(looting.getCastFrom());
        assertNull(looting.getCastSA());

        goblin.setState(forge.card.CardStateName.Original, true);
        assertFalse(ComputerUtilCost.canPayCost(flashback, pilot, false));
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
