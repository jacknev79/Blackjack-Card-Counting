import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class DummyBotTest {
    private Dealer dealer;
    private GameConfig config;

    @BeforeEach
    void setUp() throws Exception {
        resetStrategySingleton();
        config = new GameConfig(1, 1, 10, 2, 1, true, false, true);
        BlackjackStrategyLoader.initialize(config);

        ArrayList<BlackjackBot> players = new ArrayList<>();
        players.add(new DummyBot(1));
        dealer = new Dealer(players, config);
    }

    private void resetStrategySingleton() throws Exception {
        Field instanceField = BlackjackStrategyLoader.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
    }

    private void stackDeckWithHighCountSupport(Card... topCardsInDrawOrder) {
        dealer.deck.getDeck().clear();
        // Keep >= 52 filler cards at bottom so Dealer.getTrueCount() divides by remaining decks cleanly
        for (int i = 0; i < 60; i++) {
            dealer.deck.getDeck().add(new Card('C', "2"));
        }
        // Deck.takeCard() uses removeLast(), so add in reverse order
        for (int i = topCardsInDrawOrder.length - 1; i >= 0; i--) {
            dealer.deck.getDeck().add(topCardsInDrawOrder[i]);
        }
    }

    // =========================================================================
    // 1. Inheritance, Constructors & Bot ID Normalization
    // =========================================================================

    @Test
    void testInheritsFromBlackjackBotAndNormalizesBotIdToNegative() {
        DummyBot defaultDummy = new DummyBot();
        DummyBot zeroArgDummy = new DummyBot(0);
        DummyBot positiveArgDummy = new DummyBot(2);
        DummyBot negativeArgDummy = new DummyBot(-3);

        assertInstanceOf(BlackjackBot.class, defaultDummy);
        assertEquals(-1, defaultDummy.getBotId(), "Default DummyBot ID should be -1");
        assertEquals(-1, zeroArgDummy.getBotId(), "Zero ID should normalize to -1");
        assertEquals(-2, positiveArgDummy.getBotId(), "Positive ID should normalize to negative");
        assertEquals(-3, negativeArgDummy.getBotId(), "Negative ID should be preserved");
    }

    @Test
    void testInvalidRandomPlayProbabilityThrowsException() {
        assertThrows(IllegalArgumentException.class, () -> new DummyBot(1, -0.1));
        assertThrows(IllegalArgumentException.class, () -> new DummyBot(1, 1.1));
    }

    // =========================================================================
    // 2. Count-Independent Pseudo-Random Betting
    // =========================================================================

    @Test
    void testEnterBetIgnoresTrueCountAndVariesPseudoRandomly() {
        DummyBot lowCountBot = new DummyBot(1, new Random(12345L), 0.25);
        DummyBot zeroCountBot = new DummyBot(2, new Random(12345L), 0.25);
        DummyBot highCountBot = new DummyBot(3, new Random(12345L), 0.25);

        Set<Integer> observedBets = new HashSet<>();
        for (int i = 0; i < 40; i++) {
            int betNeg = lowCountBot.enterBet(-6);
            int betZero = zeroCountBot.enterBet(0);
            int betPos = highCountBot.enterBet(10);

            assertEquals(betNeg, betZero, "Bet must not depend on trueCount");
            assertEquals(betZero, betPos, "Bet must not depend on trueCount");
            assertTrue(betPos >= 25, "Bet must be a valid table amount");
            observedBets.add(betPos);
        }

        assertTrue(observedBets.size() > 1, "DummyBot should change bet size pseudo-randomly over time");
    }

    // =========================================================================
    // 3. Never Uses Deviation Strategy Maps
    // =========================================================================

    @Test
    void testNeverUsesDeviationStrategy_16vs10AtHighCount() {
        // Deviation at TC >= 0: 16 vs 10 -> Stand ("S"). Basic Strategy: Hit ("H").
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.runningCount = 15; // TC >= 5

        dummyBot.addHand(new Hand(new Card('H', "10"), new Card('C', "6"), 50)); // Hard 16
        dealer.hand = new Hand(new Card('S', "10"), new Card('D', "7"), 0);       // Upcard 10
        stackDeckWithHighCountSupport(new Card('D', "3"));                        // 16 + 3 = 19

        assertTrue(dealer.getTrueCount() >= 5);
        dummyBot.play(dealer);

        assertEquals(3, dummyBot.getHands().getFirst().getHand().size(),
                "DummyBot must Hit 16 vs 10 (Basic Strategy) and ignore TC>=0 Stand deviation");
        assertEquals(19, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testNeverUsesDeviationStrategy_12vs2AtHighCount() {
        // Deviation at TC >= 3: 12 vs 2 -> Stand ("S"). Basic Strategy: Hit ("H").
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.runningCount = 15; // TC >= 5

        dummyBot.addHand(new Hand(new Card('H', "10"), new Card('C', "2"), 50)); // Hard 12
        dealer.hand = new Hand(new Card('S', "2"), new Card('D', "10"), 0);       // Upcard 2
        stackDeckWithHighCountSupport(new Card('D', "7"));                        // 12 + 7 = 19

        dummyBot.play(dealer);

        assertEquals(3, dummyBot.getHands().getFirst().getHand().size(),
                "DummyBot must Hit 12 vs 2 (Basic Strategy) and ignore TC>=3 Stand deviation");
        assertEquals(19, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testNeverUsesDeviationStrategy_20vs6SplitTensAtHighCount() {
        // Deviation at TC >= 4: 20 vs 6 -> Split ("split"). Basic Strategy: dont_split / Stand ("S").
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.runningCount = 15; // TC >= 5

        dummyBot.addHand(new Hand(new Card('H', "10"), new Card('D', "K"), 50)); // Pair of 10-value cards (20)
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);      // Upcard 6
        stackDeckWithHighCountSupport(new Card('C', "5"), new Card('H', "5"));

        dummyBot.play(dealer);

        assertEquals(1, dummyBot.getHands().size(),
                "DummyBot must NOT split 10s vs 6 even at TC >= 5");
        assertEquals(20, dummyBot.getHands().getFirst().getScore());
    }

    // =========================================================================
    // 4. Basic Strategy Lookup (Hard, Soft, Split)
    // =========================================================================

    @Test
    void testBasicStrategy_HardHandDoubleDown() {
        // Hard 11 vs 6 -> Double ("D")
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "6"), new Card('C', "5"), 50));
        dealer.hand = new Hand(new Card('S', "6"), new Card('D', "10"), 0);
        stackDeckWithHighCountSupport(new Card('D', "10"));

        dummyBot.play(dealer);

        Hand playedHand = dummyBot.getHands().getFirst();
        assertEquals(3, playedHand.getHand().size(), "Doubling draws exactly 1 card");
        assertEquals(100, playedHand.getBet(), "Doubling doubles the hand bet");
        assertEquals(21, playedHand.getScore());
    }

    @Test
    void testBasicStrategy_SoftHandLookupAndTransitionToHard() {
        // Soft 17 (A + 6) vs 6 -> Double ("D" from soft/6.properties key 6)
        DummyBot softDoubleBot = new DummyBot(1, new Random(1L), 0.0);
        softDoubleBot.addHand(new Hand(new Card('H', "A"), new Card('C', "6"), 50));
        dealer.hand = new Hand(new Card('S', "6"), new Card('D', "10"), 0);
        stackDeckWithHighCountSupport(new Card('D', "3"));

        softDoubleBot.play(dealer);
        assertEquals(100, softDoubleBot.getHands().getFirst().getBet(), "Soft 17 vs 6 should Double");
        assertEquals(20, softDoubleBot.getHands().getFirst().getScore());

        // Multi-card Hard 17 containing an Ace (A + 6 + 10 = 17) vs 6 -> Stand ("S", not soft 17)
        DummyBot hardAceBot = new DummyBot(2, new Random(1L), 0.0);
        Hand multiCard17 = new Hand(new Card('H', "A"), new Card('C', "6"), 50);
        multiCard17.hit(new Card('S', "10")); // Score is now Hard 17
        hardAceBot.addHand(multiCard17);
        stackDeckWithHighCountSupport(new Card('D', "4"));

        hardAceBot.play(dealer);
        assertEquals(3, hardAceBot.getHands().getFirst().getHand().size(),
                "Hard 17 with an Ace must Stand rather than hitting/doubling as Soft 17");
    }

    @Test
    void testBasicStrategy_SplitsEightsAgainstSix() {
        // Pair of 8s vs 6 -> Split ("split" from split/6.properties)
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        // Split draws 2 cards: first for new hand (8D + 10S = 18), second for original hand (8H + 9C = 17)
        stackDeckWithHighCountSupport(new Card('S', "10"), new Card('C', "9"));

        dummyBot.play(dealer);

        assertEquals(2, dummyBot.getHands().size(), "Pair of 8s vs 6 should split into 2 hands");
        assertEquals(17, dummyBot.getHands().get(0).getScore());
        assertEquals(18, dummyBot.getHands().get(1).getScore());
    }

    // =========================================================================
    // 5. Pseudo-Random Deviations from Basic Strategy
    // =========================================================================

    @Test
    void testMixesBasicStrategyAndRandomMovesByDefault() {
        // On 20 (10 + Q) vs 6, Basic Strategy ALWAYS stands (hand size stays 2, 1 hand).
        // With default randomPlayProbability (0.25), DummyBot should stand most of the time
        // and deviate (Hit, Double, or Split) some of the time.
        int basicStandCount = 0;
        int randomDeviationCount = 0;
        Random seeded = new Random(2026L);

        for (int i = 0; i < 200; i++) {
            DummyBot bot = new DummyBot(1, seeded, 0.25);
            bot.addHand(new Hand(new Card('H', "10"), new Card('D', "Q"), 50));
            dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
            stackDeckWithHighCountSupport(new Card('C', "2"), new Card('D', "3"), new Card('H', "9"));

            bot.play(dealer);

            if (bot.getHands().size() == 1 && bot.getHands().getFirst().getHand().size() == 2) {
                basicStandCount++;
            } else {
                randomDeviationCount++;
            }
        }

        assertTrue(basicStandCount > 100, "DummyBot should use basic strategy on the majority of hands");
        assertTrue(randomDeviationCount > 15, "DummyBot should deviate from basic strategy on a meaningful subset of hands");
    }

    // =========================================================================
    // 6. Insurance, Surrender & Safety Edge Cases
    // =========================================================================

    @Test
    void testTakeInsuranceIgnoresTrueCount() {
        DummyBot basicDummy = new DummyBot(1, new Random(99L), 0.0);
        assertFalse(basicDummy.takeInsurance(10), "With 0 random probability, DummyBot never takes insurance even at TC=10");

        DummyBot countNegBot = new DummyBot(1, new Random(777L), 0.6);
        DummyBot countPosBot = new DummyBot(2, new Random(777L), 0.6);
        for (int i = 0; i < 30; i++) {
            assertEquals(countNegBot.takeInsurance(-5), countPosBot.takeInsurance(8),
                    "Insurance choice must be independent of trueCount");
        }
    }

    @Test
    void testCheckSurrenderFollowsBasicStrategyUnlessDeviatingRandomly() {
        dealer.hand = new Hand(new Card('S', "10"), new Card('D', "7"), 0); // Upcard 10

        // 0.0 random probability -> follows basic strategy surrender on 16 vs 10
        DummyBot basicDummy = new DummyBot(1, new Random(1L), 0.0);
        basicDummy.addHand(new Hand(new Card('H', "10"), new Card('C', "6"), 100));
        basicDummy.checkSurrender(dealer);
        assertTrue(basicDummy.getHands().isEmpty(), "Should surrender 16 vs 10 when following basic strategy");
        assertEquals(-50, basicDummy.getWinnings(), "Surrender forfeits half the bet");

        // 1.0 random probability -> skips optimal surrender
        DummyBot randomDummy = new DummyBot(2, new Random(1L), 1.0);
        randomDummy.addHand(new Hand(new Card('H', "10"), new Card('C', "6"), 100));
        randomDummy.checkSurrender(dealer);
        assertEquals(1, randomDummy.getHands().size(), "Should skip basic-strategy surrender when randomly deviating");
        assertEquals(0, randomDummy.getWinnings());
    }

    @Test
    void testEmptyDeckMidTurnTerminatesCleanlyWithoutInfiniteLoop() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "5"), new Card('C', "4"), 50)); // Hard 9 vs 10 -> Hit
        dealer.hand = new Hand(new Card('S', "10"), new Card('D', "7"), 0);
        dealer.deck.getDeck().clear(); // Empty deck!

        assertDoesNotThrow(() -> dummyBot.play(dealer));
        assertEquals(9, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testSplitHandsCappedAtMaxFourHands() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);

        // Stack deck with lots of 8s so every split keeps producing pairs of 8s
        Card[] manyEights = new Card[16];
        for (int i = 0; i < manyEights.length; i++) {
            manyEights[i] = new Card('S', "8");
        }
        stackDeckWithHighCountSupport(manyEights);

        dummyBot.play(dealer);

        assertEquals(4, dummyBot.getHands().size(), "Splits must be capped at 4 hands");
    }

    @Test
    void testPlaysAlongsideCountingBotsInFullGameAndExcludesDummyWinnings() {
        ArrayList<BlackjackBot> tablePlayers = new ArrayList<>();
        BlackjackBot counter = new BlackjackBot(1);
        DummyBot dummy1 = new DummyBot(1);
        DummyBot dummy2 = new DummyBot(2);
        tablePlayers.add(counter);
        tablePlayers.add(dummy1);
        tablePlayers.add(dummy2);

        GameConfig simConfig = new GameConfig(1, 2, 5, 2, 1, true, false, true);
        Game game = new Game(0, tablePlayers, simConfig);

        assertDoesNotThrow(game::runSimulation);
        assertEquals(counter.getWinnings(), game.getWinnings(),
                "Game totalWinnings should only reflect card-counting bots (botId >= 0), not DummyBots");
    }
}
