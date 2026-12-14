package com.blackjack.engine;

import com.blackjack.config.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class GameTest {
    private Game game;
    private BlackjackBot bot;
    private Dealer dealer;

    @BeforeEach
    void setUp() {
        GameConfig config = new GameConfig(1, 0, 10, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(config);

        bot = new BlackjackBot(1);
        game = new Game(1, List.of(bot), config);
        dealer = game.getDealer();
        dealer.setHand(new Hand(new Card('H', "10"), new Card('C', "10"), 0));
    }

    private void executeResolveRound(int dealerScore) {
        game.resolveRound(dealerScore);
    }

    @Test
    void testPlayerBlackjackPayout() {
        bot.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        executeResolveRound(20);
        assertEquals(150, bot.getWinnings(), "Player should win 1.5x on Blackjack");
    }

    @Test
    void testPlayerBustLosesBet() {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "10"), 100);
        botHand.hit(new Card('C', "5"));
        bot.addHand(botHand);
        executeResolveRound(20);
        assertEquals(-100, bot.getWinnings(), "Player should lose bet on bust");
    }

    @Test
    void testDealerBustPlayerWins() {
        bot.addHand(new Hand(new Card('S', "10"), new Card('H', "5"), 100));
        dealer.setHand(new Hand(new Card('D', "10"), new Card('D', "6"), 0));
        dealer.getHand().hit(new Card('D', "10"));
        executeResolveRound(26);
        assertEquals(100, bot.getWinnings(), "Player wins normal bet when dealer busts");
    }

    @Test
    void testPushLeavesWinningsUnchanged() {
        bot.addHand(new Hand(new Card('S', "10"), new Card('H', "8"), 100));
        executeResolveRound(18);
        assertEquals(0, bot.getWinnings(), "Winnings should remain 0 on a push");
    }

    @Test
    void testDealerBlackjackBeatsPlayer21() {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "6"), 100);
        botHand.hit(new Card('D', "5"));
        bot.addHand(botHand);
        dealer.setHand(new Hand(new Card('C', "A"), new Card('S', "K"), 0));
        executeResolveRound(21);
        assertEquals(-100, bot.getWinnings(), "Player multi-card 21 loses to Dealer Blackjack");
    }

    @Test
    void testPlayerBlackjackPushesDealerBlackjack() {
        bot.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        dealer.setHand(new Hand(new Card('C', "A"), new Card('S', "K"), 0));
        executeResolveRound(21);
        assertEquals(0, bot.getWinnings(), "Player BJ and Dealer BJ should Push");
    }

    @Test
    void testOddBetBlackjackPaysExactFractionalAmount() {
        bot.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 25));
        executeResolveRound(20);
        assertEquals(37.5, bot.getWinnings(), 1e-9);
    }

    @Test
    void testSplit21PaysOneToOneNotThreeToTwo() {
        Hand splitHand = new Hand(new Card('S', "A"), new Card('H', "K"), 100);
        splitHand.setFromSplit(true);
        bot.addHand(splitHand);
        executeResolveRound(20);
        assertEquals(100.0, bot.getWinnings(), 1e-9);
    }

    @Test
    void testThreeCardSoft21ScoredAs21Not11() {
        Hand doubledTen = new Hand(new Card('S', "5"), new Card('H', "5"), 100);
        doubledTen.hit(new Card('D', "A"));
        assertEquals(21, doubledTen.getScore());
        assertTrue(doubledTen.isSoft());
    }

    @Test
    void testLateSurrenderTriggersOnlyWhenDealerLacksBlackjack() {
        GameConfig lateSurrConfig = new GameConfig(1, 0, 100.0, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(lateSurrConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        Game lateSurrGame = new Game(0, List.of(playerBot), lateSurrConfig);
        lateSurrGame.getDealer().stackDeck(
                new Card('H', "10"), new Card('C', "7"),
                new Card('S', "10"), new Card('D', "6")
        );

        lateSurrGame.runSimulation();
        assertEquals(-12.5, playerBot.getWinnings(), 1e-9);
        assertTrue(lateSurrGame.getHoursSpentCounting() > 0);
    }

    @Test
    void testResolveRoundPlayerWinsWithHigherNonBustScore() {
        bot.addHand(new Hand(new Card('S', "10"), new Card('H', "9"), 100));
        dealer.setHand(new Hand(new Card('D', "10"), new Card('C', "8"), 0));
        executeResolveRound(18);
        assertEquals(100.0, bot.getWinnings(), 1e-9);
    }

    @Test
    void testResolveRoundPlayerLosesWithLowerNonBustScore() {
        bot.addHand(new Hand(new Card('S', "10"), new Card('H', "7"), 100));
        dealer.setHand(new Hand(new Card('D', "10"), new Card('C', "10"), 0));
        executeResolveRound(20);
        assertEquals(-100.0, bot.getWinnings(), 1e-9);
    }

    @Test
    void testIsBustBoundaryAt21And22() {
        Hand natural21 = new Hand(new Card('S', "A"), new Card('H', "K"), 25);
        assertFalse(game.isBust(natural21));

        Hand multiCard21 = new Hand(new Card('S', "10"), new Card('H', "6"), 25);
        multiCard21.hit(new Card('D', "5"));
        assertFalse(game.isBust(multiCard21));

        Hand bust22 = new Hand(new Card('S', "10"), new Card('H', "6"), 25);
        bust22.hit(new Card('D', "6"));
        assertTrue(game.isBust(bust22));
    }

    @Test
    void testDealerBlackjackRoundResolvesImmediatelyRevealsHoleCardAndCountsHours() {
        GameConfig bjConfig = new GameConfig(1, 0, 98.0, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(bjConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        Game bjGame = new Game(7, List.of(playerBot), bjConfig);

        Dealer gameDealer = bjGame.getDealer();
        gameDealer.stackDeckWithFiller(1, new Card('C', "2"),
                new Card('H', "10"), new Card('C', "A"),
                new Card('S', "10"), new Card('D', "6")
        );

        bjGame.runSimulation();

        assertEquals(1, gameDealer.getCardsRemaining());
        assertEquals(-25.0, playerBot.getWinnings(), 1e-9);
        assertEquals(-25.0, bjGame.getWinnings(), 1e-9);
        assertEquals(1.0 / 180.0, bjGame.getHoursSpentCounting(), 1e-9);
        assertEquals(-2, gameDealer.getRunningCount());
    }

    @Test
    void testAllPlayersBustSkipsDealerDrawsAndRevealsHoleCard() {
        GameConfig bustConfig = new GameConfig(1, 0, 98.0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(bustConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        Game bustGame = new Game(8, List.of(playerBot), bustConfig);

        Dealer gameDealer = bustGame.getDealer();
        gameDealer.stackDeckWithFiller(1, new Card('C', "2"),
                new Card('H', "10"), new Card('C', "5"),
                new Card('S', "10"), new Card('D', "5"),
                new Card('D', "K")
        );

        bustGame.runSimulation();

        assertEquals(1, gameDealer.getCardsRemaining());
        assertEquals(2, gameDealer.getHand().size());
        assertEquals(15, gameDealer.getHand().getScore());
        assertEquals(-25.0, bustGame.getWinnings(), 1e-9);
        assertEquals(-1, gameDealer.getRunningCount());
    }

    @Test
    void testAllPlayersNaturalBlackjackSkipsDealerDrawsAndRevealsHoleCard() {
        GameConfig naturalBjConfig = new GameConfig(1, 0, 98.0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(naturalBjConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        Game naturalBjGame = new Game(9, List.of(playerBot), naturalBjConfig);

        Dealer gameDealer = naturalBjGame.getDealer();
        gameDealer.stackDeckWithFiller(1, new Card('C', "2"),
                new Card('D', "9"), new Card('C', "6"),
                new Card('S', "A"), new Card('H', "K")
        );

        naturalBjGame.runSimulation();

        assertEquals(1, gameDealer.getCardsRemaining());
        assertEquals(2, gameDealer.getHand().size());
        assertEquals(15, gameDealer.getHand().getScore());
        assertEquals(37.5, naturalBjGame.getWinnings(), 1e-9);
        assertEquals(-1, gameDealer.getRunningCount());
    }

    @Test
    void testDummyWinningsSeparatedFromCountingWinnings() {
        GameConfig mixedConfig = new GameConfig(1, 1, 96.0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(mixedConfig);

        BlackjackBot counter = new BlackjackBot(1);
        DummyBot dummy = new DummyBot(-1, new Random(0), 0.0);

        Game mixedGame = new Game(10, List.of(counter, dummy), mixedConfig);
        mixedGame.getDealer().setDeckCards(List.of(
                new Card('C', "2"),
                new Card('D', "3"),
                new Card('H', "7"),
                new Card('S', "10"),
                new Card('H', "K"),
                new Card('S', "A"),
                new Card('C', "8"),
                new Card('D', "10")
        ));

        mixedGame.runSimulation();

        assertEquals(37.5, mixedGame.getWinnings(), 1e-9);
        assertTrue(mixedGame.getDummyWinnings() < 0);
        assertEquals(dummy.getWinnings(), mixedGame.getDummyWinnings(), 1e-9);
        assertEquals(1.0 / 160.0, mixedGame.getHoursSpentCounting(), 1e-9);
    }

    @Test
    void testDummyOnlyTableComputesPositiveHoursAndZeroCountingWinnings() {
        GameConfig dummyOnlyConfig = new GameConfig(0, 2, 5, 2, 1, false, false, false);
        BlackjackStrategyLoader.initialize(dummyOnlyConfig);

        DummyBot dummy1 = new DummyBot(-1, new Random(11), 0.0);
        DummyBot dummy2 = new DummyBot(-2, new Random(22), 0.0);

        Game dummyOnlyGame = new Game(11, List.of(dummy1, dummy2), dummyOnlyConfig);
        dummyOnlyGame.runSimulation();

        assertEquals(0.0, dummyOnlyGame.getWinnings(), 1e-9);
        assertEquals(dummy1.getWinnings() + dummy2.getWinnings(), dummyOnlyGame.getDummyWinnings(), 1e-9);
        assertTrue(dummyOnlyGame.getHoursSpentCounting() > 0.0);
    }

    @Test
    void testEmptyPlayerListProducesZeroHoursAndZeroWinnings() {
        GameConfig emptyConfig = new GameConfig(0, 0, 0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(emptyConfig);

        Game emptyGame = new Game(12, List.of(), emptyConfig);
        emptyGame.runSimulation();

        assertEquals(0.0, emptyGame.getHoursSpentCounting(), 1e-9);
        assertEquals(0.0, emptyGame.getWinnings(), 1e-9);
        assertEquals(0.0, emptyGame.getDummyWinnings(), 1e-9);
    }

    @Test
    void testTenPlusPlayersClampsHandsPerHourFloorAtTwenty() {
        int seatedPlayers = 12;
        GameConfig crowdedConfig = new GameConfig(seatedPlayers, 0, 88.5, 2, 1, false, false, false);
        BlackjackStrategyLoader.initialize(crowdedConfig);

        ArrayList<BlackjackBot> table = new ArrayList<>(seatedPlayers);
        for (int i = 1; i <= seatedPlayers; i++) {
            table.add(new BlackjackBot(i));
        }

        Game crowdedGame = new Game(13, table, crowdedConfig);
        ArrayList<Card> cards = new ArrayList<>(38);
        for (int i = 0; i < 12; i++) cards.add(new Card('C', "2"));
        for (int i = 0; i < 26; i++) cards.add(new Card('H', "10"));
        crowdedGame.getDealer().setDeckCards(cards);

        crowdedGame.runSimulation();

        assertEquals(0.05, crowdedGame.getHoursSpentCounting(), 1e-9);
        assertEquals(0.0, crowdedGame.getWinnings(), 1e-9);
    }

    @Test
    void testGetIdAndRunDelegatesToRunSimulation() {
        GameConfig runConfig = new GameConfig(1, 0, 40, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(runConfig);

        Game runnableGame = new Game(42, List.of(new BlackjackBot(1)), runConfig);
        assertEquals(42, runnableGame.getId());
        assertEquals(0.0, runnableGame.getHoursSpentCounting(), 1e-9);

        runnableGame.run();

        assertTrue(runnableGame.getHoursSpentCounting() > 0.0);
        // Defensive copy check on getStats()
        SimulationStats copy = runnableGame.getStats();
        long originalRounds = copy.getBotRounds();
        copy.recordBotRound(0, 100, 100.0);
        assertEquals(originalRounds, runnableGame.getStats().getBotRounds(),
                "Mutating getStats() return value must not corrupt Game internal stats");
    }

    @Test
    void testDeckPenetrationAndMinCardsForRoundBoundaries() {
        GameConfig penEqConfig = new GameConfig(1, 0, 80.77, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(penEqConfig);

        Game g1 = new Game(20, List.of(new BlackjackBot(1)), penEqConfig);
        g1.getDealer().stackDeckWithFiller(10, new Card('H', "10"));
        g1.runSimulation();
        assertEquals(10, g1.getDealer().getCardsRemaining());
        assertEquals(0.0, g1.getHoursSpentCounting(), 1e-9);

        Game g2 = new Game(21, List.of(new BlackjackBot(1)), penEqConfig);
        g2.getDealer().stackDeckWithFiller(11, new Card('H', "10"));
        g2.runSimulation();
        assertEquals(7, g2.getDealer().getCardsRemaining());
        assertTrue(g2.getHoursSpentCounting() > 0.0);

        GameConfig zeroPenConfig = new GameConfig(1, 0, 100.0, 1, 1, false, false, false);
        Game g3 = new Game(22, List.of(new BlackjackBot(1)), zeroPenConfig);
        g3.getDealer().stackDeckWithFiller(3, new Card('H', "10"));
        g3.runSimulation();
        assertEquals(3, g3.getDealer().getCardsRemaining());
        assertEquals(0.0, g3.getHoursSpentCounting(), 1e-9);
    }

    @Test
    void testMixedRoundOutcomesWithSplitBustBlackjackSurrenderAndDealerDraw() {
        GameConfig mixedConfig = new GameConfig(3, 1, 92.3, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(mixedConfig);

        BlackjackBot bjBot = new BlackjackBot(1);
        BlackjackBot bustBot = new BlackjackBot(2);
        BlackjackBot splitBot = new BlackjackBot(3);
        DummyBot surrDummy = new DummyBot(-1, new Random(1L), 0.0);

        Game mixedGame = new Game(23, List.of(bjBot, bustBot, splitBot, surrDummy), mixedConfig);
        mixedGame.getDealer().stackDeckWithFiller(4, new Card('C', "2"),
                new Card('H', "10"), new Card('C', "6"),
                new Card('S', "A"), new Card('H', "K"),
                new Card('D', "10"), new Card('D', "4"),
                new Card('S', "8"), new Card('C', "8"),
                new Card('S', "10"), new Card('H', "6"),
                new Card('C', "10"),
                new Card('S', "10"), new Card('C', "9"),
                new Card('D', "3")
        );

        mixedGame.runSimulation();

        assertEquals(37.5, bjBot.getWinnings(), 1e-9);
        assertEquals(-25.0, bustBot.getWinnings(), 1e-9);
        assertEquals(-50.0, splitBot.getWinnings(), 1e-9);
        assertEquals(-37.5, mixedGame.getWinnings(), 1e-9);
        assertTrue(mixedGame.getDummyWinnings() < 0.0);
        assertEquals(4.0 / 120.0 / 3.0, mixedGame.getHoursSpentCounting(), 1e-9);
    }

    @Test
    void testMixedNonLivePlayersAllBustBlackjackOrSurrenderSkipsDealerDraw() {
        GameConfig nonLiveConfig = new GameConfig(3, 0, 94.2, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(nonLiveConfig);

        BlackjackBot bjBot = new BlackjackBot(1);
        BlackjackBot bustBot = new BlackjackBot(2);
        BlackjackBot surrBot = new BlackjackBot(3);

        Game g = new Game(24, List.of(bjBot, bustBot, surrBot), nonLiveConfig);
        g.getDealer().stackDeckWithFiller(3, new Card('C', "2"),
                new Card('H', "10"), new Card('C', "5"),
                new Card('S', "A"), new Card('H', "K"),
                new Card('D', "10"), new Card('D', "4"),
                new Card('S', "10"), new Card('H', "6"),
                new Card('C', "10")
        );

        g.runSimulation();

        assertEquals(3, g.getDealer().getCardsRemaining());
        assertEquals(15, g.getDealer().getHand().getScore());
        assertEquals(37.5, bjBot.getWinnings(), 1e-9);
        assertEquals(-25.0, bustBot.getWinnings(), 1e-9);
        assertEquals(-12.5, surrBot.getWinnings(), 1e-9);
        assertEquals(0.0, g.getWinnings(), 1e-9);
    }

    @Test
    void testResolveRoundDealerThreeCard21IsNotBlackjack() {
        BlackjackBot naturalBjBot = bot;
        BlackjackBot threeCard21Bot = new BlackjackBot(2);
        BlackjackBot twentyBot = new BlackjackBot(3);

        Game multiGame = new Game(25, List.of(naturalBjBot, threeCard21Bot, twentyBot),
                new GameConfig(3, 0, 10, 1, 1, false, false, false));
        Dealer d = multiGame.getDealer();
        d.setHand(new Hand(new Card('H', "10"), new Card('C', "5"), 0));
        d.getHand().hit(new Card('D', "6"));

        naturalBjBot.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        Hand p21 = new Hand(new Card('S', "7"), new Card('D', "7"), 100);
        p21.hit(new Card('C', "7"));
        threeCard21Bot.addHand(p21);
        twentyBot.addHand(new Hand(new Card('S', "10"), new Card('D', "10"), 100));

        multiGame.resolveRound(21);

        assertEquals(150.0, naturalBjBot.getWinnings(), 1e-9);
        assertEquals(0.0, threeCard21Bot.getWinnings(), 1e-9);
        assertEquals(-100.0, twentyBot.getWinnings(), 1e-9);
    }

    @Test
    void testBlackjackPayoutSixToFiveAndOneToOne() {
        GameConfig sixToFive = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.SIX_TO_FIVE, 0, false);
        BlackjackStrategyLoader.initialize(sixToFive);
        BlackjackBot b65 = new BlackjackBot(1);
        Game g65 = new Game(30, List.of(b65), sixToFive);
        g65.getDealer().setHand(new Hand(new Card('H', "10"), new Card('C', "10"), 0));
        b65.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 25));

        g65.resolveRound(20);
        assertEquals(30.0, b65.getWinnings(), 1e-9);

        GameConfig oneToOne = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.ONE_TO_ONE, 0, false);
        BlackjackStrategyLoader.initialize(oneToOne);
        BlackjackBot b11 = new BlackjackBot(1);
        Game g11 = new Game(31, List.of(b11), oneToOne);
        g11.getDealer().setHand(new Hand(new Card('H', "10"), new Card('C', "10"), 0));
        b11.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        g11.resolveRound(20);
        assertEquals(100.0, b11.getWinnings(), 1e-9);
    }

    @Test
    void testCsmModePlaysFixedFiftyRoundsAndResetsRunningCount() {
        GameConfig csmConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 1, true);
        BlackjackStrategyLoader.initialize(csmConfig);
        BlackjackBot csmBot = new BlackjackBot(1);
        Game csmGame = new Game(32, List.of(csmBot), csmConfig);
        csmGame.runSimulation();

        Dealer csmDealer = csmGame.getDealer();
        assertEquals(0, csmDealer.getRunningCount());
        assertEquals(103, csmDealer.getCardsRemaining());
        assertTrue(csmGame.getHoursSpentCounting() >= 50.0 / 180.0 - 1e-9);
    }
}
