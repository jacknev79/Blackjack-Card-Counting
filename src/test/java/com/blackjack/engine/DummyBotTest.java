package com.blackjack.engine;

import com.blackjack.config.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class DummyBotTest {
    private Dealer dealer;
    private GameConfig config;

    @BeforeEach
    void setUp() {
        config = new GameConfig(1, 1, 10, 2, 1, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        dealer = new Dealer(List.of(new DummyBot(1)), config);
    }

    @AfterEach
    void restoreStrategy() {
        BlackjackStrategyLoader.initialize(new GameConfig(1, 1, 10, 2, 1, true, false, true));
    }

    private void stackDeckWithHighCountSupport(Card... topCardsInDrawOrder) {
        dealer.stackDeckWithFiller(60, new Card('C', "2"), topCardsInDrawOrder);
    }

    @Test
    void testInheritsFromBlackjackBotAndNormalizesBotIdToNegative() {
        DummyBot defaultDummy = new DummyBot();
        DummyBot zeroArgDummy = new DummyBot(0);
        DummyBot positiveArgDummy = new DummyBot(2);
        DummyBot negativeArgDummy = new DummyBot(-3);

        assertInstanceOf(BlackjackBot.class, defaultDummy);
        assertEquals(-1, defaultDummy.getBotId());
        assertEquals(-1, zeroArgDummy.getBotId());
        assertEquals(-2, positiveArgDummy.getBotId());
        assertEquals(-3, negativeArgDummy.getBotId());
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
        assertEquals(-1, twoArgZero.getBotId());
        assertEquals("DummyBot-1", twoArgZero.getName());
        assertEquals(-4, twoArgPos.getBotId());
        assertEquals("DummyBot-4", twoArgPos.getName());
        assertEquals(-7, twoArgNeg.getBotId());
        assertEquals("DummyBot-7", twoArgNeg.getName());
    }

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

            assertEquals(betNeg, betZero);
            assertEquals(betZero, betPos);
            assertTrue(betPos >= 25);
            observedBets.add(betPos);
        }

        assertTrue(observedBets.size() > 1);
    }

    @Test
    void testNeverUsesDeviationStrategy_16vs10AtHighCount() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.setRunningCount(15);

        dummyBot.addHand(new Hand(new Card('H', "10"), new Card('C', "6"), 50));
        dealer.setHand(new Hand(new Card('S', "10"), new Card('D', "7"), 0));
        stackDeckWithHighCountSupport(new Card('D', "3"));

        assertTrue(dealer.getTrueCount() >= 5);
        dummyBot.play(dealer);

        assertEquals(3, dummyBot.getHands().getFirst().getHand().size());
        assertEquals(19, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testNeverUsesDeviationStrategy_12vs2AtHighCount() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.setRunningCount(15);

        dummyBot.addHand(new Hand(new Card('H', "10"), new Card('C', "2"), 50));
        dealer.setHand(new Hand(new Card('S', "2"), new Card('D', "10"), 0));
        stackDeckWithHighCountSupport(new Card('D', "7"));

        dummyBot.play(dealer);

        assertEquals(3, dummyBot.getHands().getFirst().getHand().size());
        assertEquals(19, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testNeverUsesDeviationStrategy_20vs6SplitTensAtHighCount() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.setRunningCount(15);

        dummyBot.addHand(new Hand(new Card('H', "10"), new Card('D', "K"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        stackDeckWithHighCountSupport(new Card('C', "5"), new Card('H', "5"));

        dummyBot.play(dealer);

        assertEquals(1, dummyBot.getHands().size());
        assertEquals(20, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testBasicStrategy_HardHandDoubleDown() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "6"), new Card('C', "5"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('D', "10"), 0));
        stackDeckWithHighCountSupport(new Card('D', "10"));

        dummyBot.play(dealer);

        Hand playedHand = dummyBot.getHands().getFirst();
        assertEquals(3, playedHand.getHand().size());
        assertEquals(100, playedHand.getBet());
        assertEquals(21, playedHand.getScore());
    }

    @Test
    void testBasicStrategy_SoftHandLookupAndTransitionToHard() {
        DummyBot softDoubleBot = new DummyBot(1, new Random(1L), 0.0);
        softDoubleBot.addHand(new Hand(new Card('H', "A"), new Card('C', "6"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('D', "10"), 0));
        stackDeckWithHighCountSupport(new Card('D', "3"));

        softDoubleBot.play(dealer);
        assertEquals(100, softDoubleBot.getHands().getFirst().getBet());
        assertEquals(20, softDoubleBot.getHands().getFirst().getScore());

        DummyBot hardAceBot = new DummyBot(2, new Random(1L), 0.0);
        Hand multiCard17 = new Hand(new Card('H', "A"), new Card('C', "6"), 50);
        multiCard17.hit(new Card('S', "10"));
        hardAceBot.addHand(multiCard17);
        stackDeckWithHighCountSupport(new Card('D', "4"));

        hardAceBot.play(dealer);
        assertEquals(3, hardAceBot.getHands().getFirst().getHand().size());
    }

    @Test
    void testBasicStrategy_SplitsEightsAgainstSix() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        stackDeckWithHighCountSupport(new Card('S', "10"), new Card('C', "9"));

        dummyBot.play(dealer);

        assertEquals(2, dummyBot.getHands().size());
        assertEquals(17, dummyBot.getHands().get(0).getScore());
        assertEquals(18, dummyBot.getHands().get(1).getScore());
    }

    @Test
    void testMixesBasicStrategyAndRandomMovesByDefault() {
        int basicStandCount = 0;
        int randomDeviationCount = 0;
        Random seeded = new Random(2026L);

        for (int i = 0; i < 200; i++) {
            DummyBot bot = new DummyBot(1, seeded, 0.25);
            bot.addHand(new Hand(new Card('H', "10"), new Card('D', "Q"), 50));
            dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
            stackDeckWithHighCountSupport(new Card('C', "2"), new Card('D', "3"), new Card('H', "9"));

            bot.play(dealer);

            if (bot.getHands().size() == 1 && bot.getHands().getFirst().getHand().size() == 2) {
                basicStandCount++;
            } else {
                randomDeviationCount++;
            }
        }

        assertTrue(basicStandCount > 100);
        assertTrue(randomDeviationCount > 15);
    }

    @Test
    void testTakeInsuranceIgnoresTrueCount() {
        DummyBot basicDummy = new DummyBot(1, new Random(99L), 0.0);
        assertFalse(basicDummy.takeInsurance(10));

        DummyBot countNegBot = new DummyBot(1, new Random(777L), 0.6);
        DummyBot countPosBot = new DummyBot(2, new Random(777L), 0.6);
        for (int i = 0; i < 30; i++) {
            assertEquals(countNegBot.takeInsurance(-5), countPosBot.takeInsurance(8));
        }
    }

    @Test
    void testCheckSurrenderFollowsBasicStrategyUnlessDeviatingRandomly() {
        dealer.setHand(new Hand(new Card('S', "10"), new Card('D', "7"), 0));

        DummyBot basicDummy = new DummyBot(1, new Random(1L), 0.0);
        basicDummy.addHand(new Hand(new Card('H', "10"), new Card('C', "6"), 100));
        basicDummy.checkSurrender(dealer);
        assertTrue(basicDummy.getHands().isEmpty());
        assertEquals(-50, basicDummy.getWinnings());

        DummyBot randomDummy = new DummyBot(2, new Random(1L), 1.0);
        randomDummy.addHand(new Hand(new Card('H', "10"), new Card('C', "6"), 100));
        randomDummy.checkSurrender(dealer);
        assertEquals(1, randomDummy.getHands().size());
        assertEquals(0, randomDummy.getWinnings());
    }

    @Test
    void testEmptyDeckMidTurnTerminatesCleanlyWithoutInfiniteLoop() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "5"), new Card('C', "4"), 50));
        dealer.setHand(new Hand(new Card('S', "10"), new Card('D', "7"), 0));
        dealer.clearDeck();

        assertDoesNotThrow(() -> dummyBot.play(dealer));
        assertEquals(9, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testSplitHandsCappedAtMaxFourHands() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));

        Card[] manyEights = new Card[16];
        for (int i = 0; i < manyEights.length; i++) {
            manyEights[i] = new Card('S', "8");
        }
        stackDeckWithHighCountSupport(manyEights);

        dummyBot.play(dealer);

        assertEquals(4, dummyBot.getHands().size());
    }

    @Test
    void testPlaysAlongsideCountingBotsInFullGameAndExcludesDummyWinnings() {
        BlackjackBot counter = new BlackjackBot(1);
        DummyBot dummy1 = new DummyBot(1);
        DummyBot dummy2 = new DummyBot(2);

        GameConfig simConfig = new GameConfig(1, 2, 5, 2, 1, true, false, true);
        Game game = new Game(0, List.of(counter, dummy1, dummy2), simConfig);

        assertDoesNotThrow(game::runSimulation);
        assertEquals(counter.getWinnings(), game.getWinnings());
    }

    @Test
    void testSplitAcesReceiveOneCardOnlyInDummyBot() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        stackDeckWithHighCountSupport(new Card('C', "2"), new Card('S', "3"), new Card('D', "4"));

        dummyBot.play(dealer);

        assertEquals(2, dummyBot.getHands().size());
        assertTrue(dummyBot.getHands().get(0).isSplitAces());
        assertTrue(dummyBot.getHands().get(1).isSplitAces());
        assertEquals(2, dummyBot.getHands().get(0).getHand().size());
        assertEquals(2, dummyBot.getHands().get(1).getHand().size());

        DummyBot randomDummy = new DummyBot(2, new Random(42L), 1.0);
        Hand splitAceHand = new Hand(new Card('H', "A"), new Card('C', "2"), 50);
        splitAceHand.setFromSplit(true);
        splitAceHand.setSplitAces(true);
        randomDummy.addHand(splitAceHand);
        stackDeckWithHighCountSupport(new Card('D', "5"));

        randomDummy.play(dealer);
        assertEquals(2, splitAceHand.getHand().size());
    }

    @Test
    void testNoDoubleAfterSplitAndThreeCardSoftDoubleFallbackDsAndDh() {
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));

        DummyBot ndasBot = new DummyBot(1, new Random(1L), 0.0);
        ndasBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        stackDeckWithHighCountSupport(new Card('S', "10"), new Card('C', "3"), new Card('D', "9"));

        ndasBot.play(dealer);
        assertEquals(2, ndasBot.getHands().size());
        assertEquals(50, ndasBot.getHands().get(0).getBet());
        assertEquals(20, ndasBot.getHands().get(0).getScore());
        assertEquals(18, ndasBot.getHands().get(1).getScore());

        DummyBot dsBot = new DummyBot(2, new Random(1L), 0.0);
        Hand threeCardSoft18 = new Hand(new Card('H', "A"), new Card('C', "4"), 50);
        threeCardSoft18.hit(new Card('D', "3"));
        dsBot.addHand(threeCardSoft18);
        stackDeckWithHighCountSupport(new Card('S', "2"));

        dsBot.play(dealer);
        assertEquals(3, threeCardSoft18.getHand().size());
        assertEquals(18, threeCardSoft18.getScore());
        assertEquals(50, threeCardSoft18.getBet());

        DummyBot postSplitDsBot = new DummyBot(3, new Random(1L), 0.0);
        Hand postSplitSoft18 = new Hand(new Card('H', "7"), new Card('C', "A"), 50);
        postSplitSoft18.setFromSplit(true);
        postSplitDsBot.addHand(postSplitSoft18);
        stackDeckWithHighCountSupport(new Card('S', "2"));

        postSplitDsBot.play(dealer);
        assertEquals(2, postSplitSoft18.getHand().size());
        assertEquals(18, postSplitSoft18.getScore());
        assertEquals(50, postSplitSoft18.getBet());

        DummyBot dhBot = new DummyBot(4, new Random(1L), 0.0);
        Hand threeCardSoft16 = new Hand(new Card('H', "A"), new Card('C', "2"), 50);
        threeCardSoft16.hit(new Card('D', "3"));
        dhBot.addHand(threeCardSoft16);
        stackDeckWithHighCountSupport(new Card('S', "2"));

        dhBot.play(dealer);
        assertEquals(4, threeCardSoft16.getHand().size());
        assertEquals(18, threeCardSoft16.getScore());
        assertEquals(50, threeCardSoft16.getBet());
    }

    @Test
    void testUnsplitAcesHitWhenShoeHasFewerThanTwoCardsInDummyBot() {
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dummyBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 50));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));

        dealer.stackDeck(new Card('C', "9"));

        dummyBot.play(dealer);

        assertEquals(1, dummyBot.getHands().size());
        assertEquals(3, dummyBot.getHands().getFirst().getHand().size());
        assertEquals(21, dummyBot.getHands().getFirst().getScore());

        DummyBot emptyBot = new DummyBot(2, new Random(1L), 0.0);
        assertDoesNotThrow(() -> emptyBot.checkSurrender(dealer));

        dealer.clearDeck();
        emptyBot.addHand(new Hand(new Card('H', "6"), new Card('C', "5"), 50));
        assertDoesNotThrow(() -> emptyBot.play(dealer));
        assertEquals(50, emptyBot.getHands().getFirst().getBet());
    }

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
            return 1 % bound;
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
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));

        ScriptedRandom splitRng = new ScriptedRandom(new int[]{3, 1, 1}, new double[]{0.0, 0.0, 0.0});
        DummyBot randomSplitBot = new DummyBot(1, splitRng, 1.0);
        randomSplitBot.addHand(new Hand(new Card('H', "5"), new Card('D', "5"), 50));
        stackDeckWithHighCountSupport(new Card('C', "8"), new Card('S', "9"));

        randomSplitBot.play(dealer);

        assertEquals(2, randomSplitBot.getHands().size());
        assertEquals(14, randomSplitBot.getHands().get(0).getScore());
        assertEquals(13, randomSplitBot.getHands().get(1).getScore());
        assertEquals(4, splitRng.seenBounds.get(0));
        assertEquals(2, splitRng.seenBounds.get(1));
        assertEquals(2, splitRng.seenBounds.get(2));

        ScriptedRandom capRng = new ScriptedRandom(new int[]{1, 1, 1, 1}, new double[]{0.0, 0.0, 0.0, 0.0});
        DummyBot cappedBot = new DummyBot(2, capRng, 1.0);
        cappedBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        cappedBot.addHand(new Hand(new Card('C', "10"), new Card('S', "10"), 50));
        cappedBot.addHand(new Hand(new Card('C', "10"), new Card('D', "10"), 50));
        cappedBot.addHand(new Hand(new Card('H', "10"), new Card('S', "10"), 50));
        stackDeckWithHighCountSupport(new Card('C', "2"));
        cappedBot.play(dealer);
        assertEquals(4, cappedBot.getHands().size());
        assertEquals(3, capRng.seenBounds.get(0));

        ScriptedRandom doubleRng = new ScriptedRandom(new int[]{2}, new double[]{0.0});
        DummyBot randomDoubleBot = new DummyBot(3, doubleRng, 1.0);
        randomDoubleBot.addHand(new Hand(new Card('H', "10"), new Card('D', "9"), 50));
        stackDeckWithHighCountSupport(new Card('C', "2"));
        randomDoubleBot.play(dealer);
        assertEquals(3, doubleRng.seenBounds.get(0));
        assertEquals(100, randomDoubleBot.getHands().getFirst().getBet());
        assertEquals(21, randomDoubleBot.getHands().getFirst().getScore());

        ScriptedRandom hitEmptyRng = new ScriptedRandom(new int[]{0}, new double[]{0.0});
        DummyBot hitEmptyBot = new DummyBot(4, hitEmptyRng, 1.0);
        hitEmptyBot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 50));
        dealer.clearDeck();
        assertDoesNotThrow(() -> hitEmptyBot.play(dealer));
        assertEquals(9, hitEmptyBot.getHands().getFirst().getScore());

        ScriptedRandom hitThenStandRng = new ScriptedRandom(new int[]{0, 1}, new double[]{0.0, 0.0});
        DummyBot hitContinueBot = new DummyBot(5, hitThenStandRng, 1.0);
        hitContinueBot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 50));
        stackDeckWithHighCountSupport(new Card('C', "6"));
        hitContinueBot.play(dealer);
        assertEquals(15, hitContinueBot.getHands().getFirst().getScore());
        assertEquals(2, hitThenStandRng.seenBounds.get(1));
    }

    @Test
    void testBasicStrategyFailsafeMissingKeysNdasEmptyDeckAndUnknownMove() {
        BlackjackStrategyLoader base = BlackjackStrategyLoader.getInstance();
        Map<String, Map<String, String>> customHard = new HashMap<>(base.getHardStrategy());
        Map<String, Map<String, String>> customSoft = new HashMap<>(base.getSoftStrategy());
        Map<String, Map<String, String>> customSplit = new HashMap<>(base.getSplitStrategy());
        customHard.remove("8");
        customSoft.remove("8");
        customSplit.remove("8");
        Map<String, String> up6Hard = new HashMap<>(customHard.get("6"));
        up6Hard.put("13", "X");
        customHard.put("6", up6Hard);

        BlackjackStrategyLoader customLoader = base.withTables(customHard, customSoft, customSplit, null);
        dealer.setHand(new Hand(new Card('S', "8"), new Card('C', "10"), 0));

        DummyBot failsafeBot = new DummyBot(1, new Random(1L), 0.0, customLoader);
        failsafeBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        stackDeckWithHighCountSupport(new Card('C', "2"));
        failsafeBot.play(dealer);
        assertEquals(1, failsafeBot.getHands().size());
        assertEquals(18, failsafeBot.getHands().getFirst().getScore());

        failsafeBot.finishRound();
        failsafeBot.addHand(new Hand(new Card('H', "A"), new Card('D', "4"), 50));
        stackDeckWithHighCountSupport(new Card('C', "3"));
        failsafeBot.play(dealer);
        assertEquals(18, failsafeBot.getHands().getFirst().getScore());

        DummyBot ndasEmptyBot = new DummyBot(2, new Random(1L), 0.0, customLoader);
        Hand postSplitSoft17 = new Hand(new Card('H', "6"), new Card('C', "A"), 50);
        postSplitSoft17.setFromSplit(true);
        ndasEmptyBot.addHand(postSplitSoft17);
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        dealer.clearDeck();
        assertDoesNotThrow(() -> ndasEmptyBot.play(dealer));
        assertEquals(17, postSplitSoft17.getScore());
        assertEquals(50, postSplitSoft17.getBet());

        DummyBot unknownMoveBot = new DummyBot(3, new Random(1L), 0.0, customLoader);
        unknownMoveBot.addHand(new Hand(new Card('H', "10"), new Card('C', "3"), 50));
        stackDeckWithHighCountSupport(new Card('D', "2"));
        assertDoesNotThrow(() -> unknownMoveBot.play(dealer));
        assertEquals(2, unknownMoveBot.getHands().getFirst().getHand().size());
    }

    @Test
    void testDefaultNullRngEmptyHandsNatural21AndTakeInsuranceTrueAndFalse() {
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));

        DummyBot defaultRngBot = new DummyBot(1);
        int bet = defaultRngBot.enterBet(5);
        assertTrue(bet >= 25 && bet <= 150);
        assertDoesNotThrow(() -> defaultRngBot.takeInsurance(5));
        assertDoesNotThrow(() -> defaultRngBot.play(dealer));

        DummyBot bjBot = new DummyBot(2, new Random(1L), 1.0);
        bjBot.addHand(new Hand(new Card('H', "A"), new Card('D', "K"), 50));
        stackDeckWithHighCountSupport(new Card('C', "5"));
        int before = dealer.getCardsRemaining();
        bjBot.play(dealer);
        assertEquals(before, dealer.getCardsRemaining());

        ScriptedRandom insRng = new ScriptedRandom(new int[]{}, new double[]{0.25, 0.75});
        DummyBot insBot = new DummyBot(3, insRng, 1.0);
        assertTrue(insBot.takeInsurance(-10));
        assertFalse(insBot.takeInsurance(10));
    }

    @Test
    void testConfigMaxSplitsTighterThanFourOverridesDummyBotHardcodedLimit() {
        GameConfig maxTwoConfig = new GameConfig(0, 1, 75.0, 2, 1, false, false, false,
                false, 2, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(maxTwoConfig);

        DummyBot dummy = new DummyBot(1, new Random(1L), 0.0);
        Dealer d = new Dealer(List.of(dummy), maxTwoConfig);
        d.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        d.stackDeckWithFiller(20, new Card('S', "8"));

        dummy.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 50));
        dummy.play(d);

        assertEquals(2, dummy.getHands().size());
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
            assertTrue(bet > 0 && bet <= 50);
        }
    }
}
