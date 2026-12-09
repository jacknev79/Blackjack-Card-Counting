package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Random;

public class GameTest {
    private Game game;
    private BlackjackBot bot;
    private Dealer dealer;
    private Method resolveRoundMethod;

    @BeforeEach
    void setUp() throws Exception {
        GameConfig config = new GameConfig(1, 0, 10, 1, 1, false,true, true);
        BlackjackStrategyLoader.initialize(config);

        bot = new BlackjackBot(1);
        ArrayList<BlackjackBot> players = new ArrayList<>();
        players.add(bot);

        game = new Game(1, players, config);

        // Use reflection to access the private resolveRound method
        resolveRoundMethod = Game.class.getDeclaredMethod("resolveRound", int.class);
        resolveRoundMethod.setAccessible(true);

        // Setup a dummy dealer hand to prevent null pointers
        java.lang.reflect.Field dealerField = Game.class.getDeclaredField("dealer");
        dealerField.setAccessible(true);
        dealer = (Dealer) dealerField.get(game);
        dealer.hand = new Hand(new Card('H', "10"), new Card('C', "10"), 0); // Default 20
    }

    private void executeResolveRound(int dealerScore) throws Exception {
        resolveRoundMethod.invoke(game, dealerScore);
    }

    @Test
    void testPlayerBlackjackPayout() throws Exception {
        Hand botHand = new Hand(new Card('S', "A"), new Card('H', "K"), 100);
        bot.addHand(botHand);

        executeResolveRound(20);

        // 1.5 * 100 bet = 150 winnings
        assertEquals(150, bot.getWinnings(), "Player should win 1.5x on Blackjack");
    }

    @Test
    void testPlayerBustLosesBet() throws Exception {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "10"), 100);
        botHand.hit(new Card('C', "5")); // Busts (25)
        bot.addHand(botHand);

        executeResolveRound(20);

        assertEquals(-100, bot.getWinnings(), "Player should lose bet on bust");
    }

    @Test
    void testDealerBustPlayerWins() throws Exception {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "5"), 100); // 15
        bot.addHand(botHand);

        // Modify dealer to bust
        dealer.hand = new Hand(new Card('D', "10"), new Card('D', "6"), 0);
        dealer.hand.hit(new Card('D', "10")); // Dealer 26 (Bust)

        executeResolveRound(26);

        assertEquals(100, bot.getWinnings(), "Player wins normal bet when dealer busts");
    }

    @Test
    void testPushLeavesWinningsUnchanged() throws Exception {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "8"), 100); // 18
        bot.addHand(botHand);

        executeResolveRound(18);

        assertEquals(0, bot.getWinnings(), "Winnings should remain 0 on a push");
    }

    @Test
    void testDealerBlackjackBeatsPlayer21() throws Exception {
        // Player has 21 (3 cards)
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "6"), 100);
        botHand.hit(new Card('D', "5"));
        bot.addHand(botHand);

        // Dealer has Blackjack
        dealer.hand = new Hand(new Card('C', "A"), new Card('S', "K"), 0);

        executeResolveRound(21);

        assertEquals(-100, bot.getWinnings(), "Player multi-card 21 loses to Dealer Blackjack");
    }

    @Test
    void testPlayerBlackjackPushesDealerBlackjack() throws Exception {
        // Player Blackjack
        Hand botHand = new Hand(new Card('S', "A"), new Card('H', "K"), 100);
        bot.addHand(botHand);

        // Dealer Blackjack
        dealer.hand = new Hand(new Card('C', "A"), new Card('S', "K"), 0);

        executeResolveRound(21);

        assertEquals(0, bot.getWinnings(), "Player BJ and Dealer BJ should Push");
    }

    @Test
    void testOddBetBlackjackPaysExactFractionalAmount() throws Exception {
        Hand botHand = new Hand(new Card('S', "A"), new Card('H', "K"), 25);
        bot.addHand(botHand);

        executeResolveRound(20);

        assertEquals(37.5, bot.getWinnings(), 1e-9, "25 bet Blackjack must pay exact 37.5, not truncated 37");
    }

    @Test
    void testSplit21PaysOneToOneNotThreeToTwo() throws Exception {
        Hand splitHand = new Hand(new Card('S', "A"), new Card('H', "K"), 100);
        splitHand.setFromSplit(true);
        bot.addHand(splitHand);

        executeResolveRound(20);

        assertEquals(100.0, bot.getWinnings(), 1e-9, "2-card 21 after a split is not a natural Blackjack and must pay 1:1");
    }

    @Test
    void testThreeCardSoft21ScoredAs21Not11() {
        Hand doubledTen = new Hand(new Card('S', "5"), new Card('H', "5"), 100);
        doubledTen.hit(new Card('D', "A"));
        assertEquals(21, doubledTen.getScore(), "5 + 5 + A must score as Soft 21, not 11");
        assertTrue(doubledTen.isSoft(), "5 + 5 + A is a soft 21");
    }

    @Test
    void testLateSurrenderTriggersOnlyWhenDealerLacksBlackjack() {
        // Dealer does NOT have Blackjack (10 + 7 = 17), Player has Hard 16 (10 + 6) -> Late Surrender loses 0.5x bet
        GameConfig lateSurrConfig = new GameConfig(1, 0, 100.0, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(lateSurrConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(playerBot);
        Game lateSurrGame = new Game(0, table, lateSurrConfig);

        try {
            java.lang.reflect.Field dealerField = Game.class.getDeclaredField("dealer");
            dealerField.setAccessible(true);
            Dealer gameDealer = (Dealer) dealerField.get(lateSurrGame);
            gameDealer.deck.getDeck().clear();
            // Drawn via removeLast(): dealer up 10, dealer hole 7, player 10, player 6
            gameDealer.deck.getDeck().add(new Card('D', "6"));
            gameDealer.deck.getDeck().add(new Card('S', "10"));
            gameDealer.deck.getDeck().add(new Card('C', "7"));
            gameDealer.deck.getDeck().add(new Card('H', "10"));
        } catch (Exception e) {
            fail(e);
        }

        lateSurrGame.runSimulation();
        assertEquals(-12.5, playerBot.getWinnings(), 1e-9, "Late surrender on $25 bet must lose exactly $12.50");
        assertTrue(lateSurrGame.getHoursSpentCounting() > 0, "Surrendered round must still count toward hoursSpentCounting");
    }

    private Dealer extractDealer(Game targetGame) throws Exception {
        Field dealerField = Game.class.getDeclaredField("dealer");
        dealerField.setAccessible(true);
        return (Dealer) dealerField.get(targetGame);
    }

    @Test
    void testResolveRoundPlayerWinsWithHigherNonBustScore() throws Exception {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "9"), 100); // 19
        bot.addHand(botHand);
        dealer.hand = new Hand(new Card('D', "10"), new Card('C', "8"), 0); // 18

        executeResolveRound(18);

        assertEquals(100.0, bot.getWinnings(), 1e-9, "Player 19 vs Dealer 18 should win 1:1");
    }

    @Test
    void testResolveRoundPlayerLosesWithLowerNonBustScore() throws Exception {
        Hand botHand = new Hand(new Card('S', "10"), new Card('H', "7"), 100); // 17
        bot.addHand(botHand);
        dealer.hand = new Hand(new Card('D', "10"), new Card('C', "10"), 0); // 20

        executeResolveRound(20);

        assertEquals(-100.0, bot.getWinnings(), 1e-9, "Player 17 vs Dealer 20 should lose bet");
    }

    @Test
    void testIsBustBoundaryAt21And22() {
        Hand natural21 = new Hand(new Card('S', "A"), new Card('H', "K"), 25);
        assertEquals(21, natural21.getScore());
        assertFalse(game.isBust(natural21), "2-card 21 must not be bust");

        Hand multiCard21 = new Hand(new Card('S', "10"), new Card('H', "6"), 25);
        multiCard21.hit(new Card('D', "5"));
        assertEquals(21, multiCard21.getScore());
        assertFalse(game.isBust(multiCard21), "Multi-card 21 must not be bust");

        Hand bust22 = new Hand(new Card('S', "10"), new Card('H', "6"), 25);
        bust22.hit(new Card('D', "6"));
        assertEquals(22, bust22.getScore());
        assertTrue(game.isBust(bust22), "Score 22 must be bust");
    }

    @Test
    void testDealerBlackjackRoundResolvesImmediatelyRevealsHoleCardAndCountsHours() throws Exception {
        // Configure lateSurrender=true and 98% penetration on 1 deck (cutCard = 1) so 1 leftover card terminates the loop
        GameConfig bjConfig = new GameConfig(1, 0, 98.0, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(bjConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(playerBot);
        Game bjGame = new Game(7, table, bjConfig);

        Dealer gameDealer = extractDealer(bjGame);
        gameDealer.deck.getDeck().clear();
        // Drawn LIFO via removeLast():
        // Dealer up: 10H (-1), Dealer hole: AC (-1) -> Dealer Blackjack!
        // Player: 10S (-1), 6D (+1) -> Hard 16 (would late-surrender or hit if round weren't ended immediately)
        // Bottom card: 2C (+1) -> must remain untouched in deck
        gameDealer.deck.getDeck().add(new Card('C', "2"));
        gameDealer.deck.getDeck().add(new Card('D', "6"));
        gameDealer.deck.getDeck().add(new Card('S', "10"));
        gameDealer.deck.getDeck().add(new Card('C', "A"));
        gameDealer.deck.getDeck().add(new Card('H', "10"));

        bjGame.runSimulation();

        assertEquals(1, gameDealer.deck.getDeck().size(), "Player must not hit when dealer has Blackjack");
        assertEquals(-25.0, playerBot.getWinnings(), 1e-9, "Dealer Blackjack immediately beats player Hard 16 for full bet (no late surrender)");
        assertEquals(-25.0, bjGame.getWinnings(), 1e-9);
        assertEquals(1.0 / 180.0, bjGame.getHoursSpentCounting(), 1e-9, "Dealer Blackjack round must still count toward hoursSpentCounting");
        // Running count: 10H(-1) + AC(-1) + 10S(-1) + 6D(+1) = -2 (confirms hole card AC was revealed once)
        assertEquals(-2, gameDealer.runningCount, "Dealer hole card must be revealed into runningCount on Dealer Blackjack");
    }

    @Test
    void testAllPlayersBustSkipsDealerDrawsAndRevealsHoleCard() throws Exception {
        GameConfig bustConfig = new GameConfig(1, 0, 98.0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(bustConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(playerBot);
        Game bustGame = new Game(8, table, bustConfig);

        Dealer gameDealer = extractDealer(bustGame);
        gameDealer.deck.getDeck().clear();
        // Drawn LIFO via removeLast():
        // Dealer up: 10H (-1), Dealer hole: 5C (+1) -> Dealer score 15 (<17, would draw if dealer.play() ran)
        // Player: 10S (-1), 5D (+1) -> Hard 15 vs 10 -> Hits KD (-1) -> Busts at 25
        // Bottom card: 2C -> must NOT be drawn by dealer
        gameDealer.deck.getDeck().add(new Card('C', "2"));
        gameDealer.deck.getDeck().add(new Card('D', "K"));
        gameDealer.deck.getDeck().add(new Card('D', "5"));
        gameDealer.deck.getDeck().add(new Card('S', "10"));
        gameDealer.deck.getDeck().add(new Card('C', "5"));
        gameDealer.deck.getDeck().add(new Card('H', "10"));

        bustGame.runSimulation();

        assertEquals(1, gameDealer.deck.getDeck().size(), "Dealer must not draw cards when all players have busted");
        assertEquals(2, gameDealer.hand.getHand().size(), "Dealer hand must remain at initial 2 cards");
        assertEquals(15, gameDealer.hand.getScore());
        assertEquals(-25.0, bustGame.getWinnings(), 1e-9);
        // Running count: 10H(-1) + 5C(+1) + 10S(-1) + 5D(+1) + KD(-1) = -1 (confirms 5C hole card revealed)
        assertEquals(-1, gameDealer.runningCount, "Dealer hole card must still be revealed when all players bust");
    }

    @Test
    void testAllPlayersNaturalBlackjackSkipsDealerDrawsAndRevealsHoleCard() throws Exception {
        GameConfig naturalBjConfig = new GameConfig(1, 0, 98.0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(naturalBjConfig);

        BlackjackBot playerBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(playerBot);
        Game naturalBjGame = new Game(9, table, naturalBjConfig);

        Dealer gameDealer = extractDealer(naturalBjGame);
        gameDealer.deck.getDeck().clear();
        // Drawn LIFO via removeLast():
        // Dealer up: 9D (0), Dealer hole: 6C (+1) -> Dealer score 15 (<17, would draw if dealer.play() ran)
        // Player: AS (-1), KH (-1) -> Natural Blackjack (21)
        // Bottom card: 2C -> must NOT be drawn by dealer
        gameDealer.deck.getDeck().add(new Card('C', "2"));
        gameDealer.deck.getDeck().add(new Card('H', "K"));
        gameDealer.deck.getDeck().add(new Card('S', "A"));
        gameDealer.deck.getDeck().add(new Card('C', "6"));
        gameDealer.deck.getDeck().add(new Card('D', "9"));

        naturalBjGame.runSimulation();

        assertEquals(1, gameDealer.deck.getDeck().size(), "Dealer must not draw extra hit cards when all players have natural Blackjack");
        assertEquals(2, gameDealer.hand.getHand().size());
        assertEquals(15, gameDealer.hand.getScore());
        assertEquals(37.5, naturalBjGame.getWinnings(), 1e-9, "Natural Blackjack on $25 bet pays $37.50");
        // Running count: 9D(0) + 6C(+1) + AS(-1) + KH(-1) = -1 (confirms 6C hole card revealed)
        assertEquals(-1, gameDealer.runningCount, "Dealer hole card must be revealed when all players have natural Blackjack");
    }

    @Test
    void testDummyWinningsSeparatedFromCountingWinnings() throws Exception {
        // 96% penetration on 1 deck -> cutCardThreshold = 2 cards
        GameConfig mixedConfig = new GameConfig(1, 1, 96.0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(mixedConfig);

        BlackjackBot counter = new BlackjackBot(1);
        DummyBot dummy = new DummyBot(-1, new Random(0), 0.0);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(counter);
        table.add(dummy);

        Game mixedGame = new Game(10, table, mixedConfig);
        Dealer gameDealer = extractDealer(mixedGame);
        gameDealer.deck.getDeck().clear();
        // DECK_PENETRATION = 1 * 2 = 2. Leave 2 cards at bottom so exactly 1 round executes.
        // Dealer: 10D, 8C -> 18 (stands)
        // Counter: AS, KH -> Natural Blackjack (+37.5 on $25 bet)
        // Dummy: 10S, 7H -> Hard 17 (stands with randomPlayProbability=0.0, loses to dealer 18)
        gameDealer.deck.getDeck().add(new Card('C', "2"));
        gameDealer.deck.getDeck().add(new Card('D', "3"));
        gameDealer.deck.getDeck().add(new Card('H', "7"));
        gameDealer.deck.getDeck().add(new Card('S', "10"));
        gameDealer.deck.getDeck().add(new Card('H', "K"));
        gameDealer.deck.getDeck().add(new Card('S', "A"));
        gameDealer.deck.getDeck().add(new Card('C', "8"));
        gameDealer.deck.getDeck().add(new Card('D', "10"));

        mixedGame.runSimulation();

        assertEquals(37.5, mixedGame.getWinnings(), 1e-9, "getWinnings() must include only counting bots");
        assertTrue(mixedGame.getDummyWinnings() < 0, "Dummy bot lost hand against dealer 18");
        assertEquals(dummy.getWinnings(), mixedGame.getDummyWinnings(), 1e-9, "getDummyWinnings() must match dummy bot winnings");
        // 2 seated players -> HANDS_PER_HOUR = 200 - 40 = 160; 1 counter hand / 160 / 1 counter
        assertEquals(1.0 / 160.0, mixedGame.getHoursSpentCounting(), 1e-9);
    }

    @Test
    void testDummyOnlyTableComputesPositiveHoursAndZeroCountingWinnings() {
        GameConfig dummyOnlyConfig = new GameConfig(0, 2, 5, 2, 1, false, false, false);
        BlackjackStrategyLoader.initialize(dummyOnlyConfig);

        DummyBot dummy1 = new DummyBot(-1, new Random(11), 0.0);
        DummyBot dummy2 = new DummyBot(-2, new Random(22), 0.0);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(dummy1);
        table.add(dummy2);

        Game dummyOnlyGame = new Game(11, table, dummyOnlyConfig);
        dummyOnlyGame.runSimulation();

        assertEquals(0.0, dummyOnlyGame.getWinnings(), 1e-9, "Counting winnings must be 0 when numPlayers == 0");
        assertEquals(dummy1.getWinnings() + dummy2.getWinnings(), dummyOnlyGame.getDummyWinnings(), 1e-9);
        assertTrue(dummyOnlyGame.getHoursSpentCounting() > 0.0, "Dummy-only table must still compute positive hoursSpentCounting");
    }

    @Test
    void testEmptyPlayerListProducesZeroHoursAndZeroWinnings() {
        GameConfig emptyConfig = new GameConfig(0, 0, 0, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(emptyConfig);

        ArrayList<BlackjackBot> emptyTable = new ArrayList<>();
        Game emptyGame = new Game(12, emptyTable, emptyConfig);
        emptyGame.runSimulation();

        assertEquals(0.0, emptyGame.getHoursSpentCounting(), 1e-9, "Empty table must report 0 hoursSpentCounting");
        assertEquals(0.0, emptyGame.getWinnings(), 1e-9);
        assertEquals(0.0, emptyGame.getDummyWinnings(), 1e-9);
    }

    @Test
    void testTenPlusPlayersClampsHandsPerHourFloorAtTwenty() throws Exception {
        int seatedPlayers = 12;
        // 88.5% penetration on 2 decks (104 cards) -> cutCardThreshold = 12 cards
        GameConfig crowdedConfig = new GameConfig(seatedPlayers, 0, 88.5, 2, 1, false, false, false);
        BlackjackStrategyLoader.initialize(crowdedConfig);

        ArrayList<BlackjackBot> table = new ArrayList<>(seatedPlayers);
        for (int i = 1; i <= seatedPlayers; i++) {
            table.add(new BlackjackBot(i));
        }

        Game crowdedGame = new Game(13, table, crowdedConfig);
        Dealer gameDealer = extractDealer(crowdedGame);
        gameDealer.deck.getDeck().clear();
        // DECK_PENETRATION = 1 * 12 = 12.
        // Add 12 bottom cards (leftover) + 26 tens (2 for dealer + 24 for 12 players -> everyone stands on 20, pushes).
        for (int i = 0; i < 12; i++) {
            gameDealer.deck.getDeck().add(new Card('C', "2"));
        }
        for (int i = 0; i < 26; i++) {
            gameDealer.deck.getDeck().add(new Card('H', "10"));
        }

        crowdedGame.runSimulation();

        // 200 - 20 * 12 = -40 -> clamped to HANDS_PER_HOUR = 20.0.
        // 12 totalHands / 20.0 / 12 NUM_PLAYERS = 0.05 hours.
        assertEquals(0.05, crowdedGame.getHoursSpentCounting(), 1e-9, "10+ players must clamp HANDS_PER_HOUR to 20.0 without zero/negative hours");
        assertEquals(0.0, crowdedGame.getWinnings(), 1e-9);
    }

    @Test
    void testGetIdAndRunDelegatesToRunSimulation() {
        GameConfig runConfig = new GameConfig(1, 0, 40, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(runConfig);

        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(new BlackjackBot(1));

        Game runnableGame = new Game(42, table, runConfig);
        assertEquals(42, runnableGame.getId(), "getId() must return constructor gameId");
        assertEquals(0.0, runnableGame.getHoursSpentCounting(), 1e-9);

        runnableGame.run();

        assertTrue(runnableGame.getHoursSpentCounting() > 0.0, "run() must delegate to runSimulation()");
    }

    // =========================================================================
    // Penetration Boundaries, Mixed Round Outcomes & 3-Card Dealer 21
    // =========================================================================

    @Test
    void testDeckPenetrationAndMinCardsForRoundBoundaries() throws Exception {
        // 1. deck.size() == DECK_PENETRATION (80.77% on 1 deck -> cutCardThreshold = 10) -> 0 rounds played
        GameConfig penEqConfig = new GameConfig(1, 0, 80.77, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(penEqConfig);
        BlackjackBot p1 = new BlackjackBot(1);
        ArrayList<BlackjackBot> t1 = new ArrayList<>();
        t1.add(p1);
        Game g1 = new Game(20, t1, penEqConfig);
        Dealer d1 = extractDealer(g1);
        d1.deck.getDeck().clear();
        for (int i = 0; i < 10; i++) { // cutCardThreshold = 10
            d1.deck.getDeck().add(new Card('H', "10"));
        }
        g1.runSimulation();
        assertEquals(10, d1.deck.getDeck().size(), "deck.size() == DECK_PENETRATION must not deal any round");
        assertEquals(0.0, g1.getHoursSpentCounting(), 1e-9);

        // 2. deck.size() == DECK_PENETRATION + 1 (11 > 10, and 11 >= 4) -> plays exactly 1 round and stops
        BlackjackBot p2 = new BlackjackBot(1);
        ArrayList<BlackjackBot> t2 = new ArrayList<>();
        t2.add(p2);
        Game g2 = new Game(21, t2, penEqConfig);
        Dealer d2 = extractDealer(g2);
        d2.deck.getDeck().clear();
        for (int i = 0; i < 11; i++) {
            d2.deck.getDeck().add(new Card('H', "10"));
        }
        g2.runSimulation();
        assertEquals(7, d2.deck.getDeck().size(), "11 cards (> 10) deals 1 round (4 cards), leaving 7 <= 10");
        assertTrue(g2.getHoursSpentCounting() > 0.0);

        // 3. deck.size() > DECK_PENETRATION (3 > 0) AND deck.size() == minCardsForRound - 1 (3 < 4) -> 0 rounds played
        GameConfig zeroPenConfig = new GameConfig(1, 0, 100.0, 1, 1, false, false, false);
        BlackjackBot p3 = new BlackjackBot(1);
        ArrayList<BlackjackBot> t3 = new ArrayList<>();
        t3.add(p3);
        Game g3 = new Game(22, t3, zeroPenConfig);
        Dealer d3 = extractDealer(g3);
        d3.deck.getDeck().clear();
        for (int i = 0; i < 3; i++) {
            d3.deck.getDeck().add(new Card('H', "10"));
        }
        g3.runSimulation();
        assertEquals(3, d3.deck.getDeck().size(), "deck.size() < minCardsForRound must not deal any round");
        assertEquals(0.0, g3.getHoursSpentCounting(), 1e-9);
    }

    @Test
    void testMixedRoundOutcomesWithSplitBustBlackjackSurrenderAndDealerDraw() throws Exception {
        // 3 counters + 1 dummy, late surrender enabled, S17. 92.3% on 1 deck -> cutCardThreshold = 4.
        GameConfig mixedConfig = new GameConfig(3, 1, 92.3, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(mixedConfig);

        BlackjackBot bjBot = new BlackjackBot(1);
        BlackjackBot bustBot = new BlackjackBot(2);
        BlackjackBot splitBot = new BlackjackBot(3);
        DummyBot surrDummy = new DummyBot(-1, new Random(1L), 0.0); // Follows basic strategy -> surrenders 16 vs 10

        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(bjBot);
        table.add(bustBot);
        table.add(splitBot);
        table.add(surrDummy);

        Game mixedGame = new Game(23, table, mixedConfig);
        Dealer gameDealer = extractDealer(mixedGame);
        gameDealer.deck.getDeck().clear();

        // Bottom 4 cards (DECK_PENETRATION = 4 so simulation stops after 1 round)
        // Draw order (LIFO from end):
        // 1. Dealer initial: 10H, 6C (16, no BJ)
        // 2. bjBot: AS, KH -> Natural Blackjack (+37.5 on $25)
        // 3. bustBot: 10D, 5D -> Hard 15 vs 10 (no surrender on 15 vs 10 under S17? Wait: 15 vs 10 IS SURR! Use 14 = 10+4!)
        //    bustBot: 10D, 4D -> Hard 14 vs 10 -> Hits 10C -> 24 (Bust, -25)
        // 4. splitBot: 8S, 8C -> 8,8 vs 10 -> Splits!
        //    split draws: newHand gets 10S (8+10=18), origHand gets 9C (8+9=17) -> both live!
        // 5. surrDummy: 10S, 6H -> Hard 16 vs 10 -> Late Surrenders (-0.5 * bet)
        // 6. Dealer play (since splitBot has live hands): hits 3D -> 16 + 3 = 19!
        //    Results vs dealer 19: bjBot +37.5, bustBot -25, splitBot loses both 18 (-25) and 17 (-25) = -50.
        //    Total counter winnings = 37.5 - 25 - 50 = -37.5.
        //    Total counter hands = 1 (bj) + 1 (bust) + 2 (split) = 4 hands.
        //    HANDS_PER_HOUR = 200 - 20 * 4 = 120; hours = 4 / 120 / 3 = 1/90.
        Card[] drawOrder = {
                new Card('H', "10"), new Card('C', "6"), // Dealer: 16
                new Card('S', "A"), new Card('H', "K"),  // bjBot: BJ
                new Card('D', "10"), new Card('D', "4"), // bustBot: 14
                new Card('S', "8"), new Card('C', "8"),  // splitBot: 8,8
                new Card('S', "10"), new Card('H', "6"), // surrDummy: 16 (surrenders)
                new Card('C', "10"),                     // bustBot hit -> 24 (bust)
                new Card('S', "10"), new Card('C', "9"), // splitBot split draws: new=18, orig=17
                new Card('D', "3")                       // Dealer hit -> 19
        };
        for (int i = 0; i < 4; i++) {
            gameDealer.deck.getDeck().add(new Card('C', "2"));
        }
        for (int i = drawOrder.length - 1; i >= 0; i--) {
            gameDealer.deck.getDeck().add(drawOrder[i]);
        }

        mixedGame.runSimulation();

        assertEquals(37.5, bjBot.getWinnings(), 1e-9);
        assertEquals(-25.0, bustBot.getWinnings(), 1e-9);
        assertEquals(-50.0, splitBot.getWinnings(), 1e-9);
        assertEquals(-37.5, mixedGame.getWinnings(), 1e-9);
        assertTrue(mixedGame.getDummyWinnings() < 0.0, "Surrendered dummy bot has negative winnings");
        assertEquals(4.0 / 120.0 / 3.0, mixedGame.getHoursSpentCounting(), 1e-9,
                "Split hands (2) + single hands (2) = 4 counting hands");
    }

    @Test
    void testMixedNonLivePlayersAllBustBlackjackOrSurrenderSkipsDealerDraw() throws Exception {
        // 94.2% on 1 deck -> cutCardThreshold = 3 cards
        GameConfig nonLiveConfig = new GameConfig(3, 0, 94.2, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(nonLiveConfig);

        BlackjackBot bjBot = new BlackjackBot(1);
        BlackjackBot bustBot = new BlackjackBot(2);
        BlackjackBot surrBot = new BlackjackBot(3);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(bjBot);
        table.add(bustBot);
        table.add(surrBot);

        Game g = new Game(24, table, nonLiveConfig);
        Dealer d = extractDealer(g);
        d.deck.getDeck().clear();
        // DECK_PENETRATION = 3. Leave 3 cards at bottom; dealer has 10+5=15 and must NOT draw.
        Card[] drawOrder = {
                new Card('H', "10"), new Card('C', "5"), // Dealer: 15
                new Card('S', "A"), new Card('H', "K"),  // bjBot: BJ
                new Card('D', "10"), new Card('D', "4"), // bustBot: 14
                new Card('S', "10"), new Card('H', "6"), // surrBot: 16 -> late surrenders
                new Card('C', "10")                      // bustBot hit -> 24 (bust)
        };
        for (int i = 0; i < 3; i++) {
            d.deck.getDeck().add(new Card('C', "2"));
        }
        for (int i = drawOrder.length - 1; i >= 0; i--) {
            d.deck.getDeck().add(drawOrder[i]);
        }

        g.runSimulation();

        assertEquals(3, d.deck.getDeck().size(), "Dealer must not draw when all players BJ, bust, or surrender");
        assertEquals(15, d.hand.getScore());
        assertEquals(37.5, bjBot.getWinnings(), 1e-9);
        assertEquals(-25.0, bustBot.getWinnings(), 1e-9);
        assertEquals(-12.5, surrBot.getWinnings(), 1e-9);
        assertEquals(0.0, g.getWinnings(), 1e-9);
    }

    @Test
    void testResolveRoundDealerThreeCard21IsNotBlackjack() throws Exception {
        BlackjackBot naturalBjBot = bot;
        BlackjackBot threeCard21Bot = new BlackjackBot(2);
        BlackjackBot twentyBot = new BlackjackBot(3);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(naturalBjBot);
        table.add(threeCard21Bot);
        table.add(twentyBot);

        Game multiGame = new Game(25, table, new GameConfig(3, 0, 10, 1, 1, false, false, false));
        Dealer d = extractDealer(multiGame);
        d.hand = new Hand(new Card('H', "10"), new Card('C', "5"), 0);
        d.hand.hit(new Card('D', "6")); // Dealer 3-card 21 (NOT Blackjack)

        naturalBjBot.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        Hand p21 = new Hand(new Card('S', "7"), new Card('D', "7"), 100);
        p21.hit(new Card('C', "7"));
        threeCard21Bot.addHand(p21);
        twentyBot.addHand(new Hand(new Card('S', "10"), new Card('D', "10"), 100));

        Method m = Game.class.getDeclaredMethod("resolveRound", int.class);
        m.setAccessible(true);
        m.invoke(multiGame, 21);

        assertEquals(150.0, naturalBjBot.getWinnings(), 1e-9, "Natural BJ beats dealer 3-card 21 for 1.5x");
        assertEquals(0.0, threeCard21Bot.getWinnings(), 1e-9, "3-card 21 pushes dealer 3-card 21");
        assertEquals(-100.0, twentyBot.getWinnings(), 1e-9, "20 loses to dealer 3-card 21");
    }

    @Test
    void testBlackjackPayoutSixToFiveAndOneToOne() throws Exception {
        GameConfig sixToFive = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.SIX_TO_FIVE, 0, false);
        BlackjackStrategyLoader.initialize(sixToFive);
        BlackjackBot b65 = new BlackjackBot(1);
        ArrayList<BlackjackBot> t65 = new ArrayList<>();
        t65.add(b65);
        Game g65 = new Game(30, t65, sixToFive);
        Dealer d65 = extractDealer(g65);
        d65.hand = new Hand(new Card('H', "10"), new Card('C', "10"), 0);
        b65.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 25));

        Method m = Game.class.getDeclaredMethod("resolveRound", int.class);
        m.setAccessible(true);
        m.invoke(g65, 20);
        assertEquals(30.0, b65.getWinnings(), 1e-9, "6:5 payout on $25 Blackjack must pay $30.00");

        GameConfig oneToOne = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.ONE_TO_ONE, 0, false);
        BlackjackStrategyLoader.initialize(oneToOne);
        BlackjackBot b11 = new BlackjackBot(1);
        ArrayList<BlackjackBot> t11 = new ArrayList<>();
        t11.add(b11);
        Game g11 = new Game(31, t11, oneToOne);
        Dealer d11 = extractDealer(g11);
        d11.hand = new Hand(new Card('H', "10"), new Card('C', "10"), 0);
        b11.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        m.invoke(g11, 20);
        assertEquals(100.0, b11.getWinnings(), 1e-9, "1:1 payout on $100 Blackjack must pay $100.00");
    }

    @Test
    void testCsmModePlaysFixedFiftyRoundsAndResetsRunningCount() throws Exception {
        GameConfig csmConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 1, true);
        BlackjackStrategyLoader.initialize(csmConfig);
        BlackjackBot csmBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(csmBot);
        Game csmGame = new Game(32, table, csmConfig);
        csmGame.runSimulation();

        Dealer csmDealer = extractDealer(csmGame);
        assertEquals(0, csmDealer.runningCount, "CSM must reset runningCount to 0 after every round");
        assertEquals(103, csmDealer.deck.getDeck().size(), "CSM reshuffles fresh 2-deck shoe minus 1 burn card (103 cards)");
        // At least 50 hands played (50 rounds, possibly more with splits) / 180 hands/hr >= 50/180
        assertTrue(csmGame.getHoursSpentCounting() >= 50.0 / 180.0 - 1e-9,
                "CSM must execute exactly 50 rounds per game");
    }
}