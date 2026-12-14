package com.blackjack.engine;

import com.blackjack.config.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class BlackjackBotTest {
    private BlackjackBot bot;
    private Dealer dealer;

    @BeforeEach
    void setUp() {
        GameConfig config = new GameConfig(1, 0, 10, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(config);

        bot = new BlackjackBot(1);
        dealer = new Dealer(List.of(bot), config);
    }

    @AfterEach
    void restoreStrategy() {
        BlackjackStrategyLoader.initialize(new GameConfig(1, 0, 10, 1, 1, false, true, true));
    }

    private void prepareExactOneDeckWithTrueCount(Dealer targetDealer, int trueCount, Card... topCardsInDrawOrder) {
        int fillerCount = 52 - topCardsInDrawOrder.length;
        targetDealer.stackDeckWithFiller(fillerCount, new Card('C', "8"), topCardsInDrawOrder);
        targetDealer.setRunningCount(trueCount);
        assertEquals(trueCount, targetDealer.getTrueCount(), "Helper must produce exact target True Count");
    }

    @Test
    void testEnterBetScalesWithTrueCount() {
        assertEquals(25, bot.enterBet(0));
        assertEquals(25, bot.enterBet(-2));
        assertEquals(300, bot.enterBet(3));
    }

    @Test
    void testTakeInsuranceDependsOnTrueCount() {
        assertTrue(bot.takeInsurance(3));
        assertFalse(bot.takeInsurance(2));
    }

    @Test
    void testGetScoresExceptFirstAce() {
        Hand hand = new Hand(new Card('H', "A"), new Card('C', "5"), 0);
        hand.hit(new Card('D', "A"));
        assertEquals(6, bot.getScoresExceptFirstAce(hand));
    }

    @Test
    void testFallbackPlayStrategy_HitsUnder17() {
        bot.addHand(new Hand(new Card('H', "10"), new Card('C', "4"), 100));
        dealer.setHand(new Hand(new Card('H', "10"), new Card('D', "2"), 0));
        dealer.stackDeck(new Card('S', "5"), new Card('S', "10"));

        bot.play(dealer);

        assertEquals(1, bot.getHands().size());
        assertEquals(3, bot.getHands().get(0).getHand().size());
        assertEquals(19, bot.getHands().get(0).getScore());
    }

    @Test
    void testFallbackPlayStrategy_StandsOn17AndAbove() {
        bot.addHand(new Hand(new Card('H', "10"), new Card('C', "7"), 100));
        dealer.setHand(new Hand(new Card('H', "10"), new Card('D', "2"), 0));

        int initialDeckSize = dealer.getCardsRemaining();
        bot.play(dealer);

        assertEquals(17, bot.getHands().get(0).getScore());
        assertEquals(initialDeckSize, dealer.getCardsRemaining());
    }

    @Test
    void testSoftHandUsesSoftStrategyAndDoesNotSurrender() {
        bot.addHand(new Hand(new Card('H', "A"), new Card('C', "5"), 100));
        dealer.setHand(new Hand(new Card('S', "10"), new Card('D', "7"), 0));
        dealer.setRunningCount(4);

        bot.checkSurrender(dealer);
        assertEquals(1, bot.getHands().size());

        dealer.stackDeckWithFiller(52, new Card('C', "8"), new Card('D', "3"));

        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());
        assertEquals(19, bot.getHands().getFirst().getScore());
    }

    @Test
    void testSplittingPairsNoDoubleAfterSplitAndOneCardOnSplitAces() {
        bot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        dealer.stackDeckWithFiller(52, new Card('C', "8"),
                new Card('S', "10"), new Card('C', "3"), new Card('D', "9"));

        bot.play(dealer);

        assertEquals(2, bot.getHands().size());
        assertEquals(100, bot.getHands().get(0).getBet());
        assertEquals(20, bot.getHands().get(0).getScore());
        assertEquals(18, bot.getHands().get(1).getScore());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        dealer.stackDeckWithFiller(52, new Card('C', "8"),
                new Card('S', "3"), new Card('C', "2"));

        bot.play(dealer);

        assertEquals(2, bot.getHands().size());
        assertEquals(2, bot.getHands().get(0).getHand().size());
        assertEquals(2, bot.getHands().get(1).getHand().size());
    }

    @Test
    void testDeviationSplitTensAtHighTrueCountAndTenVsAceDeviation() {
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "K"), 100));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        dealer.stackDeckWithFiller(50, new Card('C', "8"), new Card('S', "9"), new Card('C', "9"));
        dealer.setRunningCount(4);

        bot.play(dealer);
        assertEquals(2, bot.getHands().size());
        assertEquals(19, bot.getHands().get(0).getScore());
        assertEquals(19, bot.getHands().get(1).getScore());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "4"), 100));
        dealer.setHand(new Hand(new Card('S', "A"), new Card('C', "7"), 0));
        dealer.stackDeckWithFiller(52, new Card('C', "8"), new Card('S', "10"));
        dealer.setRunningCount(5);

        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet());
        assertEquals(20, bot.getHands().getFirst().getScore());
    }

    @Test
    void testNegativeTrueCountDeviationsHitHardTwelveVsFour() {
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 25));
        dealer.setHand(new Hand(new Card('S', "4"), new Card('C', "10"), 0));
        dealer.stackDeckWithFiller(52, new Card('C', "8"), new Card('S', "6"));
        dealer.setRunningCount(-2);

        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());
        assertEquals(18, bot.getHands().getFirst().getScore());
    }

    @Test
    void testFullEnterBetRampAndBotId() {
        assertEquals(1, bot.getBotId());
        assertEquals(25, bot.enterBet(-5));
        assertEquals(25, bot.enterBet(-1));
        assertEquals(25, bot.enterBet(0));
        assertEquals(100, bot.enterBet(1));
        assertEquals(200, bot.enterBet(2));
        assertEquals(500, bot.enterBet(5));
        assertEquals(700, bot.enterBet(7));
    }

    @Test
    void testSoftDoubleFallbackDsStandsOnSoft18And19WhereasDhHitsSoft13To17() {
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));

        Hand threeCardSoft18 = new Hand(new Card('H', "A"), new Card('C', "4"), 100);
        threeCardSoft18.hit(new Card('D', "3"));
        bot.addHand(threeCardSoft18);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(3, threeCardSoft18.getHand().size());
        assertEquals(18, threeCardSoft18.getScore());
        assertEquals(100, threeCardSoft18.getBet());

        bot.finishRound();
        Hand threeCardSoft19 = new Hand(new Card('H', "A"), new Card('C', "5"), 100);
        threeCardSoft19.hit(new Card('D', "3"));
        bot.addHand(threeCardSoft19);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(3, threeCardSoft19.getHand().size());
        assertEquals(19, threeCardSoft19.getScore());
        assertEquals(100, threeCardSoft19.getBet());

        bot.finishRound();
        Hand postSplitSoft18 = new Hand(new Card('H', "7"), new Card('C', "A"), 100);
        postSplitSoft18.setFromSplit(true);
        bot.addHand(postSplitSoft18);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(2, postSplitSoft18.getHand().size());
        assertEquals(18, postSplitSoft18.getScore());
        assertEquals(100, postSplitSoft18.getBet());

        bot.finishRound();
        Hand threeCardSoft16 = new Hand(new Card('H', "A"), new Card('C', "2"), 100);
        threeCardSoft16.hit(new Card('D', "3"));
        bot.addHand(threeCardSoft16);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(4, threeCardSoft16.getHand().size());
        assertEquals(18, threeCardSoft16.getScore());
        assertEquals(100, threeCardSoft16.getBet());

        bot.finishRound();
        Hand postSplitSoft17 = new Hand(new Card('H', "6"), new Card('C', "A"), 100);
        postSplitSoft17.setFromSplit(true);
        bot.addHand(postSplitSoft17);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(3, postSplitSoft17.getHand().size());
        assertEquals(19, postSplitSoft17.getScore());
        assertEquals(100, postSplitSoft17.getBet());
    }

    @Test
    void testUnsplitAcesHitWhenShoeHasFewerThanTwoCards() {
        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        dealer.stackDeck(new Card('C', "9"));

        bot.play(dealer);

        assertEquals(1, bot.getHands().size());
        assertEquals(3, bot.getHands().getFirst().getHand().size());
        assertEquals(21, bot.getHands().getFirst().getScore());
    }

    @Test
    void testUnlimitedResplitsOnNonAcePairsProducesFivePlusHands() {
        bot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));

        prepareExactOneDeckWithTrueCount(dealer, 0,
                new Card('C', "8"), new Card('S', "8"), new Card('H', "8"), new Card('D', "8"),
                new Card('C', "10"), new Card('S', "10"), new Card('H', "10"),
                new Card('D', "10"), new Card('C', "K"), new Card('S', "Q")
        );

        bot.play(dealer);

        assertEquals(6, bot.getHands().size());
        for (Hand h : bot.getHands()) {
            assertEquals(18, h.getScore());
            assertEquals(100, h.getBet());
        }
    }

    @Test
    void testCountDeviationsAcrossPositiveLevelsTC1ThroughTC5() {
        GameConfig s17Config = new GameConfig(1, 0, 10, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(s17Config);
        BlackjackBot s17Bot = new BlackjackBot(1);
        Dealer s17Dealer = new Dealer(List.of(s17Bot), s17Config);

        s17Bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        s17Dealer.setHand(new Hand(new Card('S', "A"), new Card('C', "7"), 0));
        prepareExactOneDeckWithTrueCount(s17Dealer, 0, new Card('C', "9"));
        s17Bot.play(s17Dealer);
        assertEquals(100, s17Bot.getHands().getFirst().getBet());

        s17Bot.finishRound();
        s17Bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        prepareExactOneDeckWithTrueCount(s17Dealer, 1, new Card('C', "9"));
        s17Bot.play(s17Dealer);
        assertEquals(200, s17Bot.getHands().getFirst().getBet());
        assertEquals(20, s17Bot.getHands().getFirst().getScore());

        GameConfig h17Config = new GameConfig(1, 0, 10, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(h17Config);
        bot = new BlackjackBot(1);

        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        dealer.setHand(new Hand(new Card('S', "2"), new Card('C', "10"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 1, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet());
        assertEquals(19, bot.getHands().getFirst().getScore());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        dealer.setHand(new Hand(new Card('S', "3"), new Card('C', "10"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 1, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 2, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        dealer.setHand(new Hand(new Card('S', "2"), new Card('C', "10"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 2, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        dealer.setHand(new Hand(new Card('S', "7"), new Card('C', "10"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 2, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "4"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "4"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "Q"), 100));
        dealer.setHand(new Hand(new Card('S', "5"), new Card('C', "10"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "9"), new Card('S', "9"));
        bot.play(dealer);
        assertEquals(1, bot.getHands().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "Q"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 5, new Card('C', "9"), new Card('S', "9"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().size());
        assertEquals(19, bot.getHands().get(0).getScore());
        assertEquals(19, bot.getHands().get(1).getScore());

        bot.finishRound();
        Hand threeCard20 = new Hand(new Card('H', "10"), new Card('D', "6"), 100);
        threeCard20.hit(new Card('C', "4"));
        bot.addHand(threeCard20);
        prepareExactOneDeckWithTrueCount(dealer, 7, new Card('C', "2"));
        bot.play(dealer);
        assertEquals(1, bot.getHands().size());
        assertEquals(3, threeCard20.getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        dealer.setHand(new Hand(new Card('S', "9"), new Card('C', "10"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "3"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 5, new Card('C', "3"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size());
    }

    @Test
    void testNegativeTrueCountDeviationsHitAcrossCanonicalIllustrious18Thresholds() {
        int[][] cases = {
                {10, 6, 10, 3,  0, -1},
                {10, 3,  2, 6,  0, -1},
                {10, 3,  3, 6, -1, -2},
                {10, 2,  5, 7, -1, -2},
                {10, 2,  6, 7,  0, -1}
        };

        for (int[] c : cases) {
            String c1 = String.valueOf(c[0]);
            String c2 = String.valueOf(c[1]);
            String up = String.valueOf(c[2]);
            String hitCard = String.valueOf(c[3]);
            int standTc = c[4];
            int hitTc = c[5];

            bot.finishRound();
            bot.addHand(new Hand(new Card('H', c1), new Card('D', c2), 25));
            dealer.setHand(new Hand(new Card('S', up), new Card('C', "10"), 0));
            prepareExactOneDeckWithTrueCount(dealer, standTc, new Card('C', hitCard));
            bot.play(dealer);
            assertEquals(2, bot.getHands().getFirst().getHand().size());

            bot.finishRound();
            bot.addHand(new Hand(new Card('H', c1), new Card('D', c2), 25));
            dealer.setHand(new Hand(new Card('S', up), new Card('C', "10"), 0));
            prepareExactOneDeckWithTrueCount(dealer, hitTc, new Card('C', hitCard));
            bot.play(dealer);
            assertEquals(3, bot.getHands().getFirst().getHand().size());
            assertEquals(19, bot.getHands().getFirst().getScore());
        }

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        dealer.setHand(new Hand(new Card('S', "A"), new Card('C', "7"), 0));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        prepareExactOneDeckWithTrueCount(dealer, -1, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet());
        assertEquals(20, bot.getHands().getFirst().getScore());
    }

    @Test
    void testSurrenderH17OnlyPlaysVsS17AndPair8sBlackjackAndEmptyHandsGuards() {
        dealer.setHand(new Hand(new Card('S', "A"), new Card('C', "7"), 0));
        assertDoesNotThrow(() -> bot.checkSurrender(dealer));
        assertEquals(0.0, bot.getWinnings(), 1e-9);

        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        bot.checkSurrender(dealer);
        assertTrue(bot.getHands().isEmpty());
        assertEquals(-50.0, bot.getWinnings(), 1e-9);

        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "7"), 100));
        bot.checkSurrender(dealer);
        assertTrue(bot.getHands().isEmpty());
        assertEquals(-100.0, bot.getWinnings(), 1e-9);

        BlackjackBot splitPriorityBot = new BlackjackBot(2);
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        splitPriorityBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size());
        assertEquals(0.0, splitPriorityBot.getWinnings(), 1e-9);

        splitPriorityBot.finishRound();
        dealer.setHand(new Hand(new Card('S', "A"), new Card('C', "7"), 0));
        splitPriorityBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size());
        assertEquals(0.0, splitPriorityBot.getWinnings(), 1e-9);

        splitPriorityBot.finishRound();
        splitPriorityBot.addHand(new Hand(new Card('H', "A"), new Card('D', "K"), 100));
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size());
        assertEquals(0.0, splitPriorityBot.getWinnings(), 1e-9);

        splitPriorityBot.finishRound();
        Hand threeCard16 = new Hand(new Card('H', "5"), new Card('D', "6"), 100);
        threeCard16.hit(new Card('C', "5"));
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        splitPriorityBot.addHand(threeCard16);
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size());

        GameConfig s17SurrConfig = new GameConfig(1, 0, 10, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(s17SurrConfig);
        BlackjackBot s17Bot = new BlackjackBot(3);
        Dealer s17Dealer = new Dealer(List.of(s17Bot), s17SurrConfig);
        s17Dealer.setHand(new Hand(new Card('S', "A"), new Card('C', "7"), 0));

        s17Bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        s17Bot.checkSurrender(s17Dealer);
        assertEquals(1, s17Bot.getHands().size());
        assertEquals(0.0, s17Bot.getWinnings(), 1e-9);

        s17Bot.finishRound();
        s17Bot.addHand(new Hand(new Card('H', "10"), new Card('D', "7"), 100));
        s17Bot.checkSurrender(s17Dealer);
        assertEquals(1, s17Bot.getHands().size());
        assertEquals(0.0, s17Bot.getWinnings(), 1e-9);

        s17Bot.finishRound();
        s17Bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        s17Bot.checkSurrender(s17Dealer);
        assertTrue(s17Bot.getHands().isEmpty());
        assertEquals(-50.0, s17Bot.getWinnings(), 1e-9);
    }

    @Test
    void testEmptyDeckMidHitAndMidDoubleTerminatesCleanly() {
        dealer.clearDeck();

        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        assertDoesNotThrow(() -> bot.play(dealer));
        assertEquals(2, bot.getHands().getFirst().getHand().size());
        assertEquals(12, bot.getHands().getFirst().getScore());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        dealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        assertDoesNotThrow(() -> bot.play(dealer));
        assertEquals(2, bot.getHands().getFirst().getHand().size());
        assertEquals(100, bot.getHands().getFirst().getBet());

        bot.finishRound();
        Hand soft16ThreeCards = new Hand(new Card('H', "A"), new Card('D', "2"), 100);
        soft16ThreeCards.hit(new Card('C', "3"));
        bot.addHand(soft16ThreeCards);
        assertDoesNotThrow(() -> bot.play(dealer));
        assertEquals(3, soft16ThreeCards.getHand().size());
        assertEquals(16, soft16ThreeCards.getScore());
    }

    @Test
    void testTrueFailsafeMoveBranchWhenStrategyMapsLackKeysForUnder17And17Plus() {
        BlackjackStrategyLoader base = BlackjackStrategyLoader.getInstance();
        Map<String, Map<String, String>> customHard = new HashMap<>(base.getHardStrategy());
        Map<String, Map<String, String>> customSoft = new HashMap<>(base.getSoftStrategy());
        Map<String, Map<String, String>> customSplit = new HashMap<>(base.getSplitStrategy());
        customHard.remove("8");
        customSoft.remove("8");
        customSplit.remove("8");
        Map<String, String> up10Hard = new HashMap<>(customHard.get("10"));
        up10Hard.remove("18");
        customHard.put("10", up10Hard);

        BlackjackStrategyLoader customLoader = base.withTables(customHard, customSoft, customSplit, null);
        BlackjackBot customBot = new BlackjackBot(1, customLoader);
        dealer.setHand(new Hand(new Card('S', "8"), new Card('C', "10"), 0));

        customBot.addHand(new Hand(new Card('H', "10"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "3"));
        customBot.play(dealer);
        assertEquals(3, customBot.getHands().getFirst().getHand().size());
        assertEquals(17, customBot.getHands().getFirst().getScore());

        customBot.finishRound();
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        customBot.addHand(new Hand(new Card('H', "10"), new Card('D', "8"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "2"));
        customBot.play(dealer);
        assertEquals(2, customBot.getHands().getFirst().getHand().size());
        assertEquals(18, customBot.getHands().getFirst().getScore());

        customBot.finishRound();
        dealer.setHand(new Hand(new Card('S', "8"), new Card('C', "10"), 0));
        customBot.addHand(new Hand(new Card('H', "A"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "2"));
        customBot.play(dealer);
        assertEquals(3, customBot.getHands().getFirst().getHand().size());
        assertEquals(17, customBot.getHands().getFirst().getScore());

        customBot.finishRound();
        customBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "4"));
        customBot.play(dealer);
        assertEquals(1, customBot.getHands().size());
        assertEquals(20, customBot.getHands().getFirst().getScore());
    }

    @Test
    void testPlayEmptyHandsNatural21BustAndDeviationNullMaps() {
        dealer.setHand(new Hand(new Card('S', "8"), new Card('C', "10"), 0));

        assertDoesNotThrow(() -> bot.play(dealer));
        assertTrue(bot.getHands().isEmpty());

        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "K"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "5"));
        int before = dealer.getCardsRemaining();
        bot.play(dealer);
        assertEquals(before, dealer.getCardsRemaining());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "10"), new Card('S', "2"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());
        assertEquals(26, bot.getHands().getFirst().getScore());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        prepareExactOneDeckWithTrueCount(dealer, -2, new Card('C', "2"));
        bot.play(dealer);
        assertEquals(18, bot.getHands().getFirst().getScore());

        bot.finishRound();
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "7"), 100));
        prepareExactOneDeckWithTrueCount(dealer, -2, new Card('C', "2"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size());
    }

    @Test
    void testSurrenderAdditionalGuardsAndHelperMethods() {
        dealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));

        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        bot.addHand(new Hand(new Card('C', "10"), new Card('S', "9"), 100));
        assertThrows(UnsupportedOperationException.class, () -> bot.getHands().clear(),
                "Player.getHands() must return an unmodifiable view");
        bot.checkSurrender(dealer);
        assertEquals(2, bot.getHands().size());
        assertEquals(0.0, bot.getWinnings(), 1e-9);

        bot.finishRound();
        Hand split16 = new Hand(new Card('H', "10"), new Card('D', "6"), 100);
        split16.setFromSplit(true);
        bot.addHand(split16);
        bot.checkSurrender(dealer);
        assertEquals(1, bot.getHands().size());

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "7"), new Card('D', "7"), 100));
        bot.checkSurrender(dealer);
        assertEquals(1, bot.getHands().size());

        BlackjackStrategyLoader base = BlackjackStrategyLoader.getInstance();
        Map<String, Map<String, String>> customSplit = new HashMap<>(base.getSplitStrategy());
        customSplit.remove("10");
        BlackjackBot missingSplitBot = new BlackjackBot(9, base.withTables(null, null, customSplit, null));
        missingSplitBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        missingSplitBot.checkSurrender(dealer);
        assertTrue(missingSplitBot.getHands().isEmpty());
        assertEquals(-50.0, missingSplitBot.getWinnings(), 1e-9);

        assertFalse(bot.isSoft(null));
        assertFalse(bot.isSplittable(new Hand(null, new Card('H', "8"), 100)));
        assertFalse(bot.isSplittable(new Hand(new Card('H', "8"), null, 100)));

        Hand splitAcePair = new Hand(new Card('H', "A"), new Card('D', "A"), 100);
        splitAcePair.setSplitAces(true);
        assertFalse(bot.isSplittable(splitAcePair));

        Hand threeCardPair = new Hand(new Card('H', "8"), new Card('D', "8"), 100);
        threeCardPair.hit(new Card('C', "2"));
        assertFalse(bot.isSplittable(threeCardPair));
    }

    @Test
    void testOptionalCasinoRulesDasMaxSplitsRsaHitSplitAcesStrictRankAndDoubleOn() {
        GameConfig dasMax2 = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                true, 2, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(dasMax2);
        BlackjackBot dasBot = new BlackjackBot(1);
        Dealer dasDealer = new Dealer(List.of(dasBot), dasMax2);
        dasDealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        dasDealer.stackDeckWithFiller(40, new Card('C', "8"),
                new Card('S', "8"), new Card('C', "3"), new Card('D', "9"));
        dasBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        dasBot.play(dasDealer);

        assertEquals(2, dasBot.getHands().size());
        assertEquals(200, dasBot.getHands().get(0).getBet());
        assertEquals(20, dasBot.getHands().get(0).getScore());

        GameConfig rsaConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 4, true, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(rsaConfig);
        BlackjackBot rsaBot = new BlackjackBot(1);
        Dealer rsaDealer = new Dealer(List.of(rsaBot), rsaConfig);
        rsaDealer.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        rsaDealer.stackDeckWithFiller(40, new Card('C', "8"),
                new Card('H', "2"), new Card('S', "A"), new Card('C', "4"), new Card('D', "5"));
        rsaBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        rsaBot.play(rsaDealer);

        assertEquals(3, rsaBot.getHands().size());
        for (Hand h : rsaBot.getHands()) {
            assertEquals(2, h.getHand().size());
        }

        GameConfig hsaConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, true, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(hsaConfig);
        BlackjackBot hsaBot = new BlackjackBot(1);
        Dealer hsaDealer = new Dealer(List.of(hsaBot), hsaConfig);
        hsaDealer.setHand(new Hand(new Card('S', "10"), new Card('C', "7"), 0));
        hsaDealer.stackDeckWithFiller(40, new Card('C', "8"),
                new Card('S', "8"), new Card('C', "2"), new Card('D', "6"));
        hsaBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        hsaBot.play(hsaDealer);

        assertEquals(2, hsaBot.getHands().size());
        assertEquals(3, hsaBot.getHands().get(0).getHand().size());
        assertEquals(19, hsaBot.getHands().get(0).getScore());

        GameConfig strictConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, true, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(strictConfig);
        BlackjackBot strictBot = new BlackjackBot(1);
        assertFalse(strictBot.isSplittable(new Hand(new Card('H', "10"), new Card('D', "K"), 100), strictConfig));
        assertTrue(strictBot.isSplittable(new Hand(new Card('H', "K"), new Card('D', "K"), 100), strictConfig));
    }

    @Test
    void testAntiHeatCoverRulesSuppressTenSplitsInsuranceAndBetJumps() {
        GameConfig.CoverRules allCover = new GameConfig.CoverRules(true, true, 2.0, true, true);
        GameConfig coverConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                0, false, GameConfig.BetSpread.DEFAULT, 0, null, null, allCover);
        BlackjackStrategyLoader.initialize(coverConfig);

        BlackjackBot coverBot = new BlackjackBot(1);
        Dealer d = new Dealer(List.of(coverBot), coverConfig);
        d.setHand(new Hand(new Card('S', "6"), new Card('C', "10"), 0));
        d.stackDeckWithFiller(52, new Card('C', "8"));
        d.setRunningCount(5);
        coverBot.addHand(new Hand(new Card('H', "10"), new Card('D', "10"), 100));
        coverBot.play(d);
        assertEquals(1, coverBot.getHands().size());
        assertEquals(20, coverBot.getHands().getFirst().getScore());

        assertFalse(coverBot.takeInsurance(5));

        coverBot.recordRoundOutcome(25, 0.0);
        assertEquals(50, coverBot.enterBet(4));

        coverBot.recordRoundOutcome(50, -50.0);
        assertEquals(50, coverBot.enterBet(5));

        coverBot.recordRoundOutcome(200, 200.0);
        assertEquals(200, coverBot.enterBet(-2));
    }
}
