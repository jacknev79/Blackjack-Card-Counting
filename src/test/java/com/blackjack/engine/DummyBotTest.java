package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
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

    @AfterEach
    void restoreStrategy() {
        BlackjackStrategyLoader.initialize(new GameConfig(1, 1, 10, 2, 1, true, false, true));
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
        assertThrows(IllegalArgumentException.class, () -> new DummyBot(1, new Random(1L), -0.01));
        assertThrows(IllegalArgumentException.class, () -> new DummyBot(1, new Random(1L), 1.01));

        DummyBot twoArgZero = new DummyBot(0, 0.0);
        DummyBot twoArgPos = new DummyBot(4, 1.0);
        DummyBot twoArgNeg = new DummyBot(-7, 0.5);
        assertEquals(-1, twoArgZero.getBotId(), "DummyBot(0, prob) must normalize botId to -1");
        assertEquals("DummyBot-1", twoArgZero.getName());
        assertEquals(-4, twoArgPos.getBotId(), "DummyBot(4, prob) must normalize botId to -4");
        assertEquals("DummyBot-4", twoArgPos.getName());
        assertEquals(-7, twoArgNeg.getBotId(), "DummyBot(-7, prob) must preserve negative botId");
        assertEquals("DummyBot-7", twoArgNeg.getName());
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

    // =========================================================================
    // 7. Split Aces, NDAS, Ds/Dh Soft Double Fallback & Unsplit A,A Edge Cases
    // =========================================================================

    @Test
    void testSplitAcesReceiveOneCardOnlyInDummyBot() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 50));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        // Split Aces draw 2 and 3 -> Soft 13 and Soft 14 (< 21), yet must NOT take any further hits or doubles
        stackDeckWithHighCountSupport(new Card('C', "2"), new Card('S', "3"), new Card('D', "4"));

        dummyBot.play(dealer);

        assertEquals(2, dummyBot.getHands().size(), "A,A should split into 2 hands");
        assertTrue(dummyBot.getHands().get(0).isSplitAces());
        assertTrue(dummyBot.getHands().get(1).isSplitAces());
        assertEquals(2, dummyBot.getHands().get(0).getHand().size(), "First split Ace hand receives 1 card only");
        assertEquals(2, dummyBot.getHands().get(1).getHand().size(), "Second split Ace hand receives 1 card only");

        // Even with 100% random play probability, pre-split or post-split Aces cannot take extra cards once split
        DummyBot randomDummy = new DummyBot(2, new Random(42L), 1.0);
        Hand splitAceHand = new Hand(new Card('H', "A"), new Card('C', "2"), 50);
        splitAceHand.setFromSplit(true);
        splitAceHand.setSplitAces(true);
        randomDummy.addHand(splitAceHand);
        stackDeckWithHighCountSupport(new Card('D', "5"));

        randomDummy.play(dealer);
        assertEquals(2, splitAceHand.getHand().size(), "Split Aces hand must not act even when randomPlayProbability is 1.0");
    }

    @Test
    void testNoDoubleAfterSplitAndThreeCardSoftDoubleFallbackDsAndDh() {
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0); // Upcard 6

        // 1. NDAS on post-split Hard 11: split 8,8 vs 6 -> draws 10 (for newHand = 18) and 3 (for hand0 = 11 -> hits 9 = 20)
        DummyBot ndasBot = new DummyBot(1, new Random(1L), 0.0);
        ndasBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        stackDeckWithHighCountSupport(new Card('S', "10"), new Card('C', "3"), new Card('D', "9"));

        ndasBot.play(dealer);
        assertEquals(2, ndasBot.getHands().size());
        assertEquals(50, ndasBot.getHands().get(0).getBet(), "NDAS: post-split 11 must NOT double its bet");
        assertEquals(20, ndasBot.getHands().get(0).getScore(), "NDAS: post-split 11 must Hit to 20");
        assertEquals(18, ndasBot.getHands().get(1).getScore());

        // 2. Ds: 3-card Soft 18 (A + 4 + 3 = 18, scoreWithoutFirstAce = 7 -> "D" vs 6) must STAND
        DummyBot dsBot = new DummyBot(2, new Random(1L), 0.0);
        Hand threeCardSoft18 = new Hand(new Card('H', "A"), new Card('C', "4"), 50);
        threeCardSoft18.hit(new Card('D', "3"));
        dsBot.addHand(threeCardSoft18);
        stackDeckWithHighCountSupport(new Card('S', "2"));

        dsBot.play(dealer);
        assertEquals(3, threeCardSoft18.getHand().size(), "Ds: 3-card Soft 18 vs 6 must Stand when doubling is disallowed");
        assertEquals(18, threeCardSoft18.getScore());
        assertEquals(50, threeCardSoft18.getBet());

        // 3. Ds after split: post-split Soft 18 (7 + A = 18 vs 6) must STAND without doubling
        DummyBot postSplitDsBot = new DummyBot(3, new Random(1L), 0.0);
        Hand postSplitSoft18 = new Hand(new Card('H', "7"), new Card('C', "A"), 50);
        postSplitSoft18.setFromSplit(true);
        postSplitDsBot.addHand(postSplitSoft18);
        stackDeckWithHighCountSupport(new Card('S', "2"));

        postSplitDsBot.play(dealer);
        assertEquals(2, postSplitSoft18.getHand().size(), "Ds: post-split Soft 18 vs 6 must Stand under NDAS");
        assertEquals(18, postSplitSoft18.getScore());
        assertEquals(50, postSplitSoft18.getBet());

        // 4. Dh: 3-card Soft 16 (A + 2 + 3 = 16, scoreWithoutFirstAce = 5 -> "D" vs 6) must HIT
        DummyBot dhBot = new DummyBot(4, new Random(1L), 0.0);
        Hand threeCardSoft16 = new Hand(new Card('H', "A"), new Card('C', "2"), 50);
        threeCardSoft16.hit(new Card('D', "3"));
        dhBot.addHand(threeCardSoft16);
        stackDeckWithHighCountSupport(new Card('S', "2")); // 16 + 2 = Soft 18 -> Ds stands!

        dhBot.play(dealer);
        assertEquals(4, threeCardSoft16.getHand().size(), "Dh: 3-card Soft 16 vs 6 must Hit when doubling is disallowed");
        assertEquals(18, threeCardSoft16.getScore());
        assertEquals(50, threeCardSoft16.getBet());
    }

    @Test
    void testUnsplitAcesHitWhenShoeHasFewerThanTwoCardsInDummyBot() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 50));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);

        // Only 1 card in shoe -> canSplit is false -> scoreWithoutFirstAce == 1 triggers Hit ("H")
        dealer.deck.getDeck().clear();
        dealer.deck.getDeck().add(new Card('C', "9")); // A + A + 9 = 21

        dummyBot.play(dealer);

        assertEquals(1, dummyBot.getHands().size(), "A,A must remain unsplit when fewer than 2 cards are left");
        assertEquals(3, dummyBot.getHands().getFirst().getHand().size(), "Unsplit A,A must Hit in DummyBot");
        assertEquals(21, dummyBot.getHands().getFirst().getScore());

        // Empty hands in checkSurrender and empty shoe mid-double in DummyBot terminate cleanly
        DummyBot emptyBot = new DummyBot(2, new Random(1L), 0.0);
        assertDoesNotThrow(() -> emptyBot.checkSurrender(dealer));

        dealer.deck.getDeck().clear();
        emptyBot.addHand(new Hand(new Card('H', "6"), new Card('C', "5"), 50)); // 11 vs 6 -> "D"
        assertDoesNotThrow(() -> emptyBot.play(dealer));
        assertEquals(50, emptyBot.getHands().getFirst().getBet(), "Empty shoe mid-double must not double bet");
    }

    // =========================================================================
    // 8. Deterministic Random Moves, Failsafe Strategy, NDAS Empty-Deck & RNG Paths
    // =========================================================================

    private static final class ScriptedRandom extends Random {
        private final int[] ints;
        private final double[] doubles;
        private int intIdx = 0;
        private int doubleIdx = 0;
        final ArrayList<Integer> seenBounds = new ArrayList<>();

        ScriptedRandom(int[] ints, double[] doubles) {
            this.ints = ints;
            this.doubles = doubles;
        }

        @Override
        public int nextInt(int bound) {
            seenBounds.add(bound);
            if (intIdx < ints.length) {
                return Math.floorMod(ints[intIdx++], bound);
            }
            return 1 % bound; // Default to "S"
        }

        @Override
        public double nextDouble() {
            if (doubleIdx < doubles.length) {
                return doubles[doubleIdx++];
            }
            return 0.0;
        }
    }

    @Test
    void testDeterministicRandomSplitDoubleHitStandAndLegalMoveBounds() {
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);

        // 1. Random "split" (index 3 in [H, S, D, split]) on 5,5 (never split in basic strategy!)
        // After split, hand 0 gets 9 (5+9=14, fromSplit=true -> legalMoves size 2 [H, S]), then picks "S" (1)
        // Hand 1 gets 8 (5+8=13, fromSplit=true -> legalMoves size 2 [H, S]), then picks "S" (1)
        ScriptedRandom splitRng = new ScriptedRandom(new int[]{3, 1, 1}, new double[]{0.0, 0.0, 0.0});
        DummyBot randomSplitBot = new DummyBot(1, splitRng, 1.0);
        randomSplitBot.addHand(new Hand(new Card('H', "5"), new Card('D', "5"), 50));
        stackDeckWithHighCountSupport(new Card('C', "8"), new Card('S', "9"));

        randomSplitBot.play(dealer);

        assertEquals(2, randomSplitBot.getHands().size(), "Random 'split' move must split 5,5");
        assertEquals(14, randomSplitBot.getHands().get(0).getScore());
        assertEquals(13, randomSplitBot.getHands().get(1).getScore());
        assertEquals(4, splitRng.seenBounds.get(0), "Initial pair offers [H, S, D, split] (4 choices)");
        assertEquals(2, splitRng.seenBounds.get(1), "Post-split non-pair offers only [H, S] (2 choices)");
        assertEquals(2, splitRng.seenBounds.get(2), "Second split hand offers only [H, S] (2 choices)");

        // 2. Random "split" blocked when hands.size() >= MAX_SPLIT_HANDS (4) -> legalMoves excludes split (size 3)
        ScriptedRandom capRng = new ScriptedRandom(new int[]{1, 1, 1, 1}, new double[]{0.0, 0.0, 0.0, 0.0});
        DummyBot cappedBot = new DummyBot(2, capRng, 1.0);
        cappedBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        cappedBot.addHand(new Hand(new Card('C', "10"), new Card('S', "10"), 50));
        cappedBot.addHand(new Hand(new Card('C', "10"), new Card('D', "10"), 50));
        cappedBot.addHand(new Hand(new Card('H', "10"), new Card('S', "10"), 50));
        stackDeckWithHighCountSupport(new Card('C', "2"));
        cappedBot.play(dealer);
        assertEquals(4, cappedBot.getHands().size());
        assertEquals(3, capRng.seenBounds.get(0), "At 4 hands, pair must NOT offer 'split' (only [H, S, D])");

        // 3. Random "D" (index 2) on 2-card unsplit non-pair (10 + 9 = 19) -> doubles bet & ends turn
        ScriptedRandom doubleRng = new ScriptedRandom(new int[]{2}, new double[]{0.0});
        DummyBot randomDoubleBot = new DummyBot(3, doubleRng, 1.0);
        randomDoubleBot.addHand(new Hand(new Card('H', "10"), new Card('D', "9"), 50));
        stackDeckWithHighCountSupport(new Card('C', "2"));
        randomDoubleBot.play(dealer);
        assertEquals(3, doubleRng.seenBounds.get(0), "Non-pair 2-card hand offers [H, S, D] (3 choices)");
        assertEquals(100, randomDoubleBot.getHands().getFirst().getBet(), "Random 'D' must double bet");
        assertEquals(21, randomDoubleBot.getHands().getFirst().getScore());

        // 4. Random "H" (index 0) on empty deck terminates cleanly, and random "H" on non-empty deck continues
        ScriptedRandom hitEmptyRng = new ScriptedRandom(new int[]{0}, new double[]{0.0});
        DummyBot hitEmptyBot = new DummyBot(4, hitEmptyRng, 1.0);
        hitEmptyBot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 50));
        dealer.deck.getDeck().clear();
        assertDoesNotThrow(() -> hitEmptyBot.play(dealer));
        assertEquals(9, hitEmptyBot.getHands().getFirst().getScore());

        ScriptedRandom hitThenStandRng = new ScriptedRandom(new int[]{0, 1}, new double[]{0.0, 0.0});
        DummyBot hitContinueBot = new DummyBot(5, hitThenStandRng, 1.0);
        hitContinueBot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 50));
        stackDeckWithHighCountSupport(new Card('C', "6"));
        hitContinueBot.play(dealer);
        assertEquals(15, hitContinueBot.getHands().getFirst().getScore());
        assertEquals(2, hitThenStandRng.seenBounds.get(1), "3-card hand offers [H, S] (2 choices)");
    }

    @Test
    void testBasicStrategyFailsafeMissingKeysNdasEmptyDeckAndUnknownMove() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();
        loader.getHardStrategy().remove("8");
        loader.getSoftStrategy().remove("8");
        loader.getSplitStrategy().remove("8");
        dealer.hand = new Hand(new Card('S', "8"), new Card('C', "10"), 0);

        // 1. Missing hard/soft/split maps: < 17 hits, >= 17 stands
        DummyBot failsafeBot = new DummyBot(1, new Random(1L), 0.0);
        failsafeBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50)); // Pair 16 vs 8 -> doesn't split, hits via failsafe
        stackDeckWithHighCountSupport(new Card('C', "2")); // 16 + 2 = 18 -> stands via failsafe
        failsafeBot.play(dealer);
        assertEquals(1, failsafeBot.getHands().size());
        assertEquals(18, failsafeBot.getHands().getFirst().getScore());

        // Soft < 17 with missing soft map hits via failsafe
        failsafeBot.finishRound();
        failsafeBot.addHand(new Hand(new Card('H', "A"), new Card('D', "4"), 50)); // Soft 15 vs 8 -> hits 3 -> Soft 18 -> stands
        stackDeckWithHighCountSupport(new Card('C', "3"));
        failsafeBot.play(dealer);
        assertEquals(18, failsafeBot.getHands().getFirst().getScore());

        // 2. NDAS "D" fallback (score < 18) when deck is empty -> terminates cleanly
        DummyBot ndasEmptyBot = new DummyBot(2, new Random(1L), 0.0);
        Hand postSplitSoft17 = new Hand(new Card('H', "6"), new Card('C', "A"), 50);
        postSplitSoft17.setFromSplit(true);
        ndasEmptyBot.addHand(postSplitSoft17);
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0); // Soft 17 vs 6 -> "D"
        dealer.deck.getDeck().clear();
        assertDoesNotThrow(() -> ndasEmptyBot.play(dealer));
        assertEquals(17, postSplitSoft17.getScore());
        assertEquals(50, postSplitSoft17.getBet());

        // 3. Unrecognized move in executeMove -> returns false and ends turn cleanly
        loader.getHardStrategy().get("6").put("13", "X");
        DummyBot unknownMoveBot = new DummyBot(3, new Random(1L), 0.0);
        unknownMoveBot.addHand(new Hand(new Card('H', "10"), new Card('C', "3"), 50));
        stackDeckWithHighCountSupport(new Card('D', "2"));
        assertDoesNotThrow(() -> unknownMoveBot.play(dealer));
        assertEquals(2, unknownMoveBot.getHands().getFirst().getHand().size());
    }

    @Test
    void testDefaultNullRngEmptyHandsNatural21AndTakeInsuranceTrueAndFalse() {
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);

        // 1. Default null Random (uses ThreadLocalRandom) for enterBet, takeInsurance, play
        DummyBot defaultRngBot = new DummyBot(1);
        int bet = defaultRngBot.enterBet(5);
        assertTrue(bet >= 25 && bet <= 150);
        assertDoesNotThrow(() -> defaultRngBot.takeInsurance(5));
        assertDoesNotThrow(() -> defaultRngBot.play(dealer)); // Empty hands

        // 2. Natural 21 skips play loop
        DummyBot bjBot = new DummyBot(2, new Random(1L), 1.0);
        bjBot.addHand(new Hand(new Card('H', "A"), new Card('D', "K"), 50));
        stackDeckWithHighCountSupport(new Card('C', "5"));
        int before = dealer.deck.getDeck().size();
        bjBot.play(dealer);
        assertEquals(before, dealer.deck.getDeck().size(), "Natural 21 must not draw cards");

        // 3. Deterministic takeInsurance: prob 1.0 -> threshold 0.5 (<0.5 true, >=0.5 false)
        ScriptedRandom insRng = new ScriptedRandom(new int[]{}, new double[]{0.25, 0.75});
        DummyBot insBot = new DummyBot(3, insRng, 1.0);
        assertTrue(insBot.takeInsurance(-10), "nextDouble 0.25 < 0.5 must return true regardless of negative TC");
        assertFalse(insBot.takeInsurance(10), "nextDouble 0.75 >= 0.5 must return false regardless of high TC");
    }

    @Test
    void testConfigMaxSplitsTighterThanFourOverridesDummyBotHardcodedLimit() {
        GameConfig maxTwoConfig = new GameConfig(0, 1, 75.0, 2, 1, false, false, false,
                false, 2, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(maxTwoConfig);

        DummyBot dummy = new DummyBot(1, new Random(1L), 0.0);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(dummy);
        Dealer d = new Dealer(table, maxTwoConfig);
        d.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        d.deck.getDeck().clear();
        for (int i = 0; i < 20; i++) {
            d.deck.getDeck().add(new Card('S', "8"));
        }

        dummy.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        dummy.play(d);

        assertEquals(2, dummy.getHands().size(), "Config maxSplits=2 (<4) must override DummyBot's hardcoded 4-hand cap");
    }

    @Test
    void testTableMaxCapsDummyBotBets() {
        GameConfig cappedConfig = new GameConfig(0, 1, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                0, false, GameConfig.BetSpread.DEFAULT, 50, null, null);
        BlackjackStrategyLoader.initialize(cappedConfig);

        DummyBot dummy = new DummyBot(1, new Random(123L), 0.25);
        for (int i = 0; i < 40; i++) {
            int bet = dummy.enterBet(5);
            assertTrue(bet > 0 && bet <= 50, "DummyBot bet must be capped by --table-max (50), got " + bet);
        }
    }
}
