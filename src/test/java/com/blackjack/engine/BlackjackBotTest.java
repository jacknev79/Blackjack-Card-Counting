package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;

public class BlackjackBotTest {
    private BlackjackBot bot;
    private Dealer dealer;

    @BeforeEach
    void setUp() {
        GameConfig config = new GameConfig(1, 0, 10, 1, 1, false,true, true);
        BlackjackStrategyLoader.initialize(config);

        bot = new BlackjackBot(1);
        ArrayList<BlackjackBot> players = new ArrayList<>();
        players.add(bot);
        dealer = new Dealer(players, config);
    }

    @AfterEach
    void restoreStrategy() {
        BlackjackStrategyLoader.initialize(new GameConfig(1, 0, 10, 1, 1, false, true, true));
    }

    @Test
    void testEnterBetScalesWithTrueCount() {
        assertEquals(25, bot.enterBet(0), "Bet should be minimum if TC <= 0");
        assertEquals(25, bot.enterBet(-2), "Bet should be minimum if TC <= 0");
        assertEquals(300, bot.enterBet(3), "Bet should scale 100 * TC");
        //assertEquals(1600, bot.enterBet(6), "Bet should cap logic at TC > 5 (1000 + 100 * TC)");
    }

    @Test
    void testTakeInsuranceDependsOnTrueCount() {
        assertTrue(bot.takeInsurance(3), "Bot should take insurance if TC >= 3");
        assertFalse(bot.takeInsurance(2), "Bot should NOT take insurance if TC < 3");
    }

    @Test
    void testGetScoresExceptFirstAce() {
        Hand hand = new Hand(new Card('H', "A"), new Card('C', "5"), 0); // A + 5
        hand.hit(new Card('D', "A")); // A + 5 + A

        int scoreWithoutFirstAce = bot.getScoresExceptFirstAce(hand);
        assertEquals(6, scoreWithoutFirstAce, "Should sum 5 + 1 (the second Ace), skipping first Ace");
    }

    @Test
    void testFallbackPlayStrategy_HitsUnder17() {
        // Without mocked files, the strategy loader falls back to move = (score >= 17) ? "S" : "H"
        Hand botHand = new Hand(new Card('H', "10"), new Card('C', "4"), 100); // 16
        bot.addHand(botHand);

        dealer.hand = new Hand(new Card('H', "10"), new Card('D', "2"), 0);

        // Stack deck with a card that won't bust it over 21
        dealer.deck.getDeck().clear();
        dealer.deck.getDeck().add(new Card('S', "10")); // Drawn during hit
        dealer.deck.getDeck().add(new Card('S', "5")); // Failsafe

        bot.play(dealer);

        assertEquals(1, bot.getHands().size(), "Should still be one hand (no split)");
        assertEquals(3, bot.getHands().get(0).getHand().size(), "Bot should have hit on 16 to get 3 cards");
        assertEquals(19, bot.getHands().get(0).getScore(), "14 + 5 = 19");
    }

    @Test
    void testFallbackPlayStrategy_StandsOn17AndAbove() {
        Hand botHand = new Hand(new Card('H', "10"), new Card('C', "7"), 100); // 17
        bot.addHand(botHand);

        dealer.hand = new Hand(new Card('H', "10"), new Card('D', "2"), 0);

        int initialDeckSize = dealer.deck.getDeck().size();
        bot.play(dealer);

        assertEquals(17, bot.getHands().get(0).getScore(), "Bot should stand on 17");
        assertEquals(initialDeckSize, dealer.deck.getDeck().size(), "No cards should be drawn");
    }

    @Test
    void testSoftHandUsesSoftStrategyAndDoesNotSurrender() {
        // Soft 16 (A + 5) vs 10 must NOT surrender and must HIT (not Stand on TC>=0 16v10 deviation)
        Hand soft16 = new Hand(new Card('H', "A"), new Card('C', "5"), 100);
        bot.addHand(soft16);
        dealer.hand = new Hand(new Card('S', "10"), new Card('D', "7"), 0);
        dealer.runningCount = 4; // High positive count

        bot.checkSurrender(dealer);
        assertEquals(1, bot.getHands().size(), "Soft 16 must NEVER be surrendered");

        dealer.deck.getDeck().clear();
        for (int i = 0; i < 52; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.deck.getDeck().add(new Card('D', "3")); // A + 5 + 3 = Soft 19 -> Stand

        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "Soft 16 vs 10 must Hit even at positive TC");
        assertEquals(19, bot.getHands().getFirst().getScore());
    }

    @Test
    void testSplittingPairsNoDoubleAfterSplitAndOneCardOnSplitAces() {
        // 1. Split 8,8 vs 6: draws 3 (making 11) and 10 (making 18). Under NDAS, 11 after split must HIT, not Double!
        Hand eights = new Hand(new Card('H', "8"), new Card('D', "8"), 100);
        bot.addHand(eights);
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);

        dealer.deck.getDeck().clear();
        for (int i = 0; i < 52; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        // Drawn via removeLast():
        // 1st card -> newHand (8D + 10S = 18 -> Stand)
        // 2nd card -> original hand (8H + 3C = 11 -> NDAS forces Hit instead of Double!)
        // 3rd card -> original hand hit (11 + 9D = 20 -> Stand)
        dealer.deck.getDeck().add(new Card('D', "9"));
        dealer.deck.getDeck().add(new Card('C', "3"));
        dealer.deck.getDeck().add(new Card('S', "10"));

        bot.play(dealer);

        assertEquals(2, bot.getHands().size(), "8,8 vs 6 must split into 2 hands");
        assertEquals(100, bot.getHands().get(0).getBet(), "NDAS: post-split 11 must NOT double its bet");
        assertEquals(20, bot.getHands().get(0).getScore(), "Post-split 8+3 must hit to 20");
        assertEquals(18, bot.getHands().get(1).getScore(), "Second split hand 8+10 stands on 18");

        // 2. Split Aces receive 1 card only (even if drawing a 2 for Soft 13)
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 52; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.deck.getDeck().add(new Card('C', "2"));
        dealer.deck.getDeck().add(new Card('S', "3"));

        bot.play(dealer);

        assertEquals(2, bot.getHands().size(), "A,A must split into 2 hands");
        assertEquals(2, bot.getHands().get(0).getHand().size(), "Split Aces receive 1 card only and cannot hit");
        assertEquals(2, bot.getHands().get(1).getHand().size(), "Split Aces receive 1 card only and cannot hit");
    }

    @Test
    void testDeviationSplitTensAtHighTrueCountAndTenVsAceDeviation() {
        // 10, K vs 6 at TC +4 -> Deviation "split"
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "K"), 100));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 50; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = 4; // 52 cards = 1.0 deck -> TC = +4
        dealer.deck.getDeck().add(new Card('C', "9"));
        dealer.deck.getDeck().add(new Card('S', "9"));

        bot.play(dealer);
        assertEquals(2, bot.getHands().size(), "10,K vs 6 must split at TC >= 4 without infinite looping");
        assertEquals(19, bot.getHands().get(0).getScore());
        assertEquals(19, bot.getHands().get(1).getScore());

        // Hard 10 (6 + 4) vs Dealer Ace ("1") at TC +4 -> Deviation Double ("D")
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "4"), 100));
        dealer.hand = new Hand(new Card('S', "A"), new Card('C', "7"), 0);
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 52; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = 5; // TC >= 4
        dealer.deck.getDeck().add(new Card('S', "10"));

        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet(), "Hard 10 vs Dealer Ace must Double at TC >= 4");
        assertEquals(20, bot.getHands().getFirst().getScore());
    }

    @Test
    void testNegativeTrueCountDeviationsHitHardTwelveVsFour() {
        // Hard 12 (10 + 2) vs 4 at TC = -1 -> Deviates from Basic Strategy Stand to Hit
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 25));
        dealer.hand = new Hand(new Card('S', "4"), new Card('C', "10"), 0);
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 52; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = -2; // TC = -2 (< 0)
        dealer.deck.getDeck().add(new Card('S', "6")); // 12 + 6 = 18 -> Stand

        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "Hard 12 vs 4 must Hit when TC < 0");
        assertEquals(18, bot.getHands().getFirst().getScore());
    }

    // =========================================================================
    // Helper for Exact 1-Deck True Count Setup
    // =========================================================================

    private void prepareExactOneDeckWithTrueCount(Dealer targetDealer, int trueCount, Card... topCardsInDrawOrder) {
        targetDealer.deck.getDeck().clear();
        int fillerCount = 52 - topCardsInDrawOrder.length;
        for (int i = 0; i < fillerCount; i++) {
            targetDealer.deck.getDeck().add(new Card('C', "8"));
        }
        for (int i = topCardsInDrawOrder.length - 1; i >= 0; i--) {
            targetDealer.deck.getDeck().add(topCardsInDrawOrder[i]);
        }
        targetDealer.runningCount = trueCount;
        assertEquals(trueCount, targetDealer.getTrueCount(), "Helper must produce exact target True Count");
    }

    // =========================================================================
    // Full Bet Ramp & Bot ID
    // =========================================================================

    @Test
    void testFullEnterBetRampAndBotId() {
        assertEquals(1, bot.getBotId());
        assertEquals(25, bot.enterBet(-5), "TC -5 should bet minimum 25");
        assertEquals(25, bot.enterBet(-1), "TC -1 should bet minimum 25");
        assertEquals(25, bot.enterBet(0), "TC 0 should bet minimum 25");
        assertEquals(100, bot.enterBet(1), "TC 1 should bet 100");
        assertEquals(200, bot.enterBet(2), "TC 2 should bet 200");
        assertEquals(500, bot.enterBet(5), "TC 5 should bet 500");
        assertEquals(700, bot.enterBet(7), "TC 7 should bet 700");
    }

    // =========================================================================
    // Soft Double Fallback (Ds vs Dh) & Unsplit A,A
    // =========================================================================

    @Test
    void testSoftDoubleFallbackDsStandsOnSoft18And19WhereasDhHitsSoft13To17() {
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0); // Upcard 6

        // 1. Ds: 3-card Soft 18 (A + 4 + 3 = 18, scoreWithoutFirstAce = 7 -> "D" vs 6) must STAND
        Hand threeCardSoft18 = new Hand(new Card('H', "A"), new Card('C', "4"), 100);
        threeCardSoft18.hit(new Card('D', "3"));
        bot.addHand(threeCardSoft18);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(3, threeCardSoft18.getHand().size(), "Ds: 3-card Soft 18 vs 6 must Stand when doubling is disallowed");
        assertEquals(18, threeCardSoft18.getScore());
        assertEquals(100, threeCardSoft18.getBet(), "Bet must not double on 3-card Soft 18");

        // 2. Ds: 3-card Soft 19 under H17 (A + 5 + 3 = 19, scoreWithoutFirstAce = 8 -> "D" vs 6 on H17) must STAND
        bot.finishRound();
        Hand threeCardSoft19 = new Hand(new Card('H', "A"), new Card('C', "5"), 100);
        threeCardSoft19.hit(new Card('D', "3"));
        bot.addHand(threeCardSoft19);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(3, threeCardSoft19.getHand().size(), "Ds: 3-card Soft 19 vs 6 must Stand when doubling is disallowed");
        assertEquals(19, threeCardSoft19.getScore());
        assertEquals(100, threeCardSoft19.getBet());

        // 3. Ds after split: post-split Soft 18 (7 + A vs 6) must STAND without doubling
        bot.finishRound();
        Hand postSplitSoft18 = new Hand(new Card('H', "7"), new Card('C', "A"), 100);
        postSplitSoft18.setFromSplit(true);
        bot.addHand(postSplitSoft18);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(2, postSplitSoft18.getHand().size(), "Ds: post-split Soft 18 vs 6 must Stand under NDAS");
        assertEquals(18, postSplitSoft18.getScore());
        assertEquals(100, postSplitSoft18.getBet());

        // 4. Dh: 3-card Soft 16 (A + 2 + 3 = 16, scoreWithoutFirstAce = 5 -> "D" vs 6) must HIT
        bot.finishRound();
        Hand threeCardSoft16 = new Hand(new Card('H', "A"), new Card('C', "2"), 100);
        threeCardSoft16.hit(new Card('D', "3"));
        bot.addHand(threeCardSoft16);
        // Draws 2 -> A + 2 + 3 + 2 = Soft 18 -> then Ds stands!
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2"));

        bot.play(dealer);
        assertEquals(4, threeCardSoft16.getHand().size(), "Dh: 3-card Soft 16 vs 6 must Hit when doubling is disallowed");
        assertEquals(18, threeCardSoft16.getScore());
        assertEquals(100, threeCardSoft16.getBet());

        // 5. Dh after split: post-split Soft 17 (6 + A = 17 vs 6) must HIT under NDAS
        bot.finishRound();
        Hand postSplitSoft17 = new Hand(new Card('H', "6"), new Card('C', "A"), 100);
        postSplitSoft17.setFromSplit(true);
        bot.addHand(postSplitSoft17);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('S', "2")); // 17 + 2 = Soft 19 -> Stand

        bot.play(dealer);
        assertEquals(3, postSplitSoft17.getHand().size(), "Dh: post-split Soft 17 vs 6 must Hit under NDAS");
        assertEquals(19, postSplitSoft17.getScore());
        assertEquals(100, postSplitSoft17.getBet());
    }

    @Test
    void testUnsplitAcesHitWhenShoeHasFewerThanTwoCards() {
        // Only 1 card left in deck -> canSplit(hand, dealer) is false -> unsplit A,A (Soft 12) hits via scoreWithoutFirstAce == 1
        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        dealer.deck.getDeck().clear();
        dealer.deck.getDeck().add(new Card('C', "9")); // Only 1 card (< 2) -> A + A + 9 = 21

        bot.play(dealer);

        assertEquals(1, bot.getHands().size(), "A,A cannot split when fewer than 2 cards remain in shoe");
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "Unsplit A,A (Soft 12) must Hit");
        assertEquals(21, bot.getHands().getFirst().getScore());
    }

    // =========================================================================
    // Unlimited Resplits on Non-Ace Pairs
    // =========================================================================

    @Test
    void testUnlimitedResplitsOnNonAcePairsProducesFivePlusHands() {
        bot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);

        // Draw order: four 8s create 6 total hands during cascading splits, followed by six 10s so every 8+10=18 stands
        prepareExactOneDeckWithTrueCount(dealer, 0,
                new Card('C', "8"), new Card('S', "8"), new Card('H', "8"), new Card('D', "8"),
                new Card('C', "10"), new Card('S', "10"), new Card('H', "10"),
                new Card('D', "10"), new Card('C', "K"), new Card('S', "Q")
        );

        bot.play(dealer);

        assertEquals(6, bot.getHands().size(), "BlackjackBot should allow unlimited resplits beyond 4 hands (6 hands)");
        for (Hand h : bot.getHands()) {
            assertEquals(18, h.getScore(), "Each resplit 8 receiving a 10-value card stands on 18");
            assertEquals(100, h.getBet());
        }
    }

    // =========================================================================
    // Count Deviations Across All Levels (TC < 0 through TC 5+)
    // =========================================================================

    @Test
    void testCountDeviationsAcrossPositiveLevelsTC1ThroughTC5() {
        // Use S17 config first so 11 vs A is Basic Strategy Hit ("H") at TC 0 and deviates to Double ("D") at TC 1
        GameConfig s17Config = new GameConfig(1, 0, 10, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(s17Config);
        BlackjackBot s17Bot = new BlackjackBot(1);
        ArrayList<BlackjackBot> s17Players = new ArrayList<>();
        s17Players.add(s17Bot);
        Dealer s17Dealer = new Dealer(s17Players, s17Config);

        // --- TC 1: 11 vs A ("1") -> Double ("D") ---
        s17Bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        s17Dealer.hand = new Hand(new Card('S', "A"), new Card('C', "7"), 0);
        prepareExactOneDeckWithTrueCount(s17Dealer, 0, new Card('C', "9"));
        s17Bot.play(s17Dealer);
        assertEquals(100, s17Bot.getHands().getFirst().getBet(), "On S17 at TC 0, 11 vs A should Hit, not Double");

        s17Bot.finishRound();
        s17Bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        prepareExactOneDeckWithTrueCount(s17Dealer, 1, new Card('C', "9"));
        s17Bot.play(s17Dealer);
        assertEquals(200, s17Bot.getHands().getFirst().getBet(), "At TC 1, 11 vs A must deviate to Double");
        assertEquals(20, s17Bot.getHands().getFirst().getScore());

        // Restore H17 config for remaining checks
        GameConfig h17Config = new GameConfig(1, 0, 10, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(h17Config);
        bot = new BlackjackBot(1);

        // --- TC 1: 9 vs 2 -> Double ("D") ---
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        dealer.hand = new Hand(new Card('S', "2"), new Card('C', "10"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet(), "At TC 0, 9 vs 2 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 1, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet(), "At TC 1, 9 vs 2 must deviate to Double");
        assertEquals(19, bot.getHands().getFirst().getScore());

        // --- TC 2: 12 vs 3 -> Stand ("S") ---
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        dealer.hand = new Hand(new Card('S', "3"), new Card('C', "10"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 1, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "At TC 1, 12 vs 3 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 2, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size(), "At TC 2, 12 vs 3 must deviate to Stand");

        // --- TC 3: 12 vs 2 -> Stand ("S") and 9 vs 7 -> Double ("D") ---
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        dealer.hand = new Hand(new Card('S', "2"), new Card('C', "10"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 2, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "At TC 2, 12 vs 2 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "7"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size(), "At TC 3, 12 vs 2 must deviate to Stand");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        dealer.hand = new Hand(new Card('S', "7"), new Card('C', "10"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 2, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet(), "At TC 2, 9 vs 7 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "5"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "10"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet(), "At TC 3, 9 vs 7 must deviate to Double");

        // --- TC 4: 15 vs 10 -> Stand ("S") and 10 vs 10 -> Double ("D") ---
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "4"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "At TC 3, 15 vs 10 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "4"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size(), "At TC 4, 15 vs 10 must deviate to Stand");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 3, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet(), "At TC 3, 10 vs 10 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet(), "At TC 4, 10 vs 10 must deviate to Double");

        // --- TC 5: 20 vs 5 -> split and 16 vs 9 -> Stand ("S") ---
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "Q"), 100));
        dealer.hand = new Hand(new Card('S', "5"), new Card('C', "10"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "9"), new Card('S', "9"));
        bot.play(dealer);
        assertEquals(1, bot.getHands().size(), "At TC 4, 20 vs 5 must NOT split");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "Q"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 5, new Card('C', "9"), new Card('S', "9"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().size(), "At TC 5, 20 vs 5 must deviate to split");
        assertEquals(19, bot.getHands().get(0).getScore());
        assertEquals(19, bot.getHands().get(1).getScore());

        // Non-pair 3-card Hard 20 vs 5 at TC 7 converts "split" deviation into Stand ("S")
        bot.finishRound();
        Hand threeCard20 = new Hand(new Card('H', "10"), new Card('D', "6"), 100);
        threeCard20.hit(new Card('C', "4"));
        bot.addHand(threeCard20);
        prepareExactOneDeckWithTrueCount(dealer, 7, new Card('C', "2"));
        bot.play(dealer);
        assertEquals(1, bot.getHands().size());
        assertEquals(3, threeCard20.getHand().size(), "Non-pair 20 vs 5 at TC >= 5 must Stand cleanly");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        dealer.hand = new Hand(new Card('S', "9"), new Card('C', "10"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 4, new Card('C', "3"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "At TC 4, 16 vs 9 should Hit");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 5, new Card('C', "3"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size(), "At TC 5, 16 vs 9 must deviate to Stand");
    }

    @Test
    void testNegativeTrueCountDeviationsHitAcrossCanonicalIllustrious18Thresholds() {
        // Canonical Schlesinger Hi-Lo I18 negative thresholds:
        // {c1, c2, upcard, hitCard, standMinTc, hitMaxTc}
        int[][] cases = {
                {10, 6, 10, 3,  0, -1}, // 16 vs 10: Stand at TC >= 0, Hit at TC <= -1
                {10, 3,  2, 6,  0, -1}, // 13 vs 2:  Stand at TC >= 0, Hit at TC <= -1
                {10, 3,  3, 6, -1, -2}, // 13 vs 3:  Stand at TC >= -1, Hit at TC <= -2
                {10, 2,  5, 7, -1, -2}, // 12 vs 5:  Stand at TC >= -1, Hit at TC <= -2
                {10, 2,  6, 7,  0, -1}  // 12 vs 6:  Stand at TC >= 0, Hit at TC <= -1
        };

        for (int[] c : cases) {
            String c1 = String.valueOf(c[0]);
            String c2 = String.valueOf(c[1]);
            String up = String.valueOf(c[2]);
            String hitCard = String.valueOf(c[3]);
            int standTc = c[4];
            int hitTc = c[5];
            String label = (c[0] + c[1]) + " vs " + up;

            // At standTc: Stand
            bot.finishRound();
            bot.addHand(new Hand(new Card('H', c1), new Card('D', c2), 25));
            dealer.hand = new Hand(new Card('S', up), new Card('C', "10"), 0);
            prepareExactOneDeckWithTrueCount(dealer, standTc, new Card('C', hitCard));
            bot.play(dealer);
            assertEquals(2, bot.getHands().getFirst().getHand().size(), label + " should Stand at TC " + standTc);

            // At hitTc: Hit
            bot.finishRound();
            bot.addHand(new Hand(new Card('H', c1), new Card('D', c2), 25));
            dealer.hand = new Hand(new Card('S', up), new Card('C', "10"), 0);
            prepareExactOneDeckWithTrueCount(dealer, hitTc, new Card('C', hitCard));
            bot.play(dealer);
            assertEquals(3, bot.getHands().getFirst().getHand().size(), label + " must Hit at TC " + hitTc);
            assertEquals(19, bot.getHands().getFirst().getScore());
        }

        // H17 rule-scoped 11 vs A: Double at TC 0 (Basic Strategy), Hit at TC <= -1
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        dealer.hand = new Hand(new Card('S', "A"), new Card('C', "7"), 0);
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(200, bot.getHands().getFirst().getBet(), "On H17 at TC 0, 11 vs A should Double");

        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        prepareExactOneDeckWithTrueCount(dealer, -1, new Card('C', "9"));
        bot.play(dealer);
        assertEquals(100, bot.getHands().getFirst().getBet(), "On H17 at TC -1, 11 vs A must deviate to Hit");
        assertEquals(20, bot.getHands().getFirst().getScore());
    }

    // =========================================================================
    // Surrender & Empty-Deck Edge Cases
    // =========================================================================

    @Test
    void testSurrenderH17OnlyPlaysVsS17AndPair8sBlackjackAndEmptyHandsGuards() {
        // 1. Empty hands -> safe no-op
        dealer.hand = new Hand(new Card('S', "A"), new Card('C', "7"), 0);
        assertDoesNotThrow(() -> bot.checkSurrender(dealer));
        assertEquals(0.0, bot.getWinnings(), 1e-9);

        // 2. H17 active (from setUp): 15 vs A and 17 vs A (SURR_H17) MUST surrender
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100)); // 15 vs A
        bot.checkSurrender(dealer);
        assertTrue(bot.getHands().isEmpty(), "15 vs A (SURR_H17) must surrender under H17");
        assertEquals(-50.0, bot.getWinnings(), 1e-9);

        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "7"), 100)); // 17 vs A
        bot.checkSurrender(dealer);
        assertTrue(bot.getHands().isEmpty(), "17 vs A (SURR_H17) must surrender under H17");
        assertEquals(-100.0, bot.getWinnings(), 1e-9);

        // 3. Pair of 8s (16) must NEVER surrender against 10 or A because split takes priority
        BlackjackBot splitPriorityBot = new BlackjackBot(2);
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        splitPriorityBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size(), "8,8 vs 10 must NOT surrender");
        assertEquals(0.0, splitPriorityBot.getWinnings(), 1e-9);

        splitPriorityBot.finishRound();
        dealer.hand = new Hand(new Card('S', "A"), new Card('C', "7"), 0);
        splitPriorityBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size(), "8,8 vs A must NOT surrender");
        assertEquals(0.0, splitPriorityBot.getWinnings(), 1e-9);

        // 4. Natural Blackjack (A + K = 21) and 3-card 16 must NEVER surrender
        splitPriorityBot.finishRound();
        splitPriorityBot.addHand(new Hand(new Card('H', "A"), new Card('D', "K"), 100));
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size(), "Natural Blackjack must NEVER surrender");
        assertEquals(0.0, splitPriorityBot.getWinnings(), 1e-9);

        splitPriorityBot.finishRound();
        Hand threeCard16 = new Hand(new Card('H', "5"), new Card('D', "6"), 100);
        threeCard16.hit(new Card('C', "5"));
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        splitPriorityBot.addHand(threeCard16);
        splitPriorityBot.checkSurrender(dealer);
        assertEquals(1, splitPriorityBot.getHands().size(), "3-card 16 must NEVER surrender");

        // 5. Under S17: 15 vs A and 17 vs A (SURR_H17) must NOT surrender, whereas 16 vs A (SURR) STILL surrenders
        GameConfig s17SurrConfig = new GameConfig(1, 0, 10, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(s17SurrConfig);
        BlackjackBot s17Bot = new BlackjackBot(3);
        ArrayList<BlackjackBot> s17List = new ArrayList<>();
        s17List.add(s17Bot);
        Dealer s17Dealer = new Dealer(s17List, s17SurrConfig);
        s17Dealer.hand = new Hand(new Card('S', "A"), new Card('C', "7"), 0);

        s17Bot.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100)); // 15 vs A
        s17Bot.checkSurrender(s17Dealer);
        assertEquals(1, s17Bot.getHands().size(), "15 vs A (SURR_H17) must NOT surrender under S17");
        assertEquals(0.0, s17Bot.getWinnings(), 1e-9);

        s17Bot.finishRound();
        s17Bot.addHand(new Hand(new Card('H', "10"), new Card('D', "7"), 100)); // 17 vs A
        s17Bot.checkSurrender(s17Dealer);
        assertEquals(1, s17Bot.getHands().size(), "17 vs A (SURR_H17) must NOT surrender under S17");
        assertEquals(0.0, s17Bot.getWinnings(), 1e-9);

        s17Bot.finishRound();
        s17Bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100)); // 16 vs A (SURR)
        s17Bot.checkSurrender(s17Dealer);
        assertTrue(s17Bot.getHands().isEmpty(), "16 vs A (universal SURR) must still surrender under S17");
        assertEquals(-50.0, s17Bot.getWinnings(), 1e-9);
    }

    @Test
    void testEmptyDeckMidHitAndMidDoubleTerminatesCleanly() {
        dealer.deck.getDeck().clear();

        // 1. Mid-hit on empty deck (12 vs 10 -> "H")
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "2"), 100));
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        assertDoesNotThrow(() -> bot.play(dealer));
        assertEquals(2, bot.getHands().getFirst().getHand().size());
        assertEquals(12, bot.getHands().getFirst().getScore());

        // 2. Mid-double on empty deck (11 vs 6 -> "D" on 2-card hand)
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "6"), new Card('D', "5"), 100));
        dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        assertDoesNotThrow(() -> bot.play(dealer));
        assertEquals(2, bot.getHands().getFirst().getHand().size());
        assertEquals(100, bot.getHands().getFirst().getBet(), "Bet must not double if deck is empty and no card was drawn");

        // 3. Mid-double fallback Dh on empty deck (3-card Soft 16 vs 6 -> "D" fallback hit)
        bot.finishRound();
        Hand soft16ThreeCards = new Hand(new Card('H', "A"), new Card('D', "2"), 100);
        soft16ThreeCards.hit(new Card('C', "3"));
        bot.addHand(soft16ThreeCards);
        assertDoesNotThrow(() -> bot.play(dealer));
        assertEquals(3, soft16ThreeCards.getHand().size());
        assertEquals(16, soft16ThreeCards.getScore());
    }

    // =========================================================================
    // Failsafe Move Branch (Missing Strategy Map Keys), Helper Guards & Deviations
    // =========================================================================

    @Test
    void testTrueFailsafeMoveBranchWhenStrategyMapsLackKeysForUnder17And17Plus() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        // Clear all deviation, hard, soft, and split entries for upcard "8" (plus null-map test via remove)
        loader.getHardStrategy().remove("8");
        loader.getSoftStrategy().remove("8");
        loader.getSplitStrategy().remove("8");
        dealer.hand = new Hand(new Card('S', "8"), new Card('C', "10"), 0);

        // 1. Hard < 17 (14 vs 8) with hardStrategy.get("8") == null -> failsafe Hits!
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "3")); // 14 + 3 = 17 -> failsafe Stands!
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "Hard < 17 must Hit via failsafe when hard map is missing");
        assertEquals(17, bot.getHands().getFirst().getScore(), "Failsafe must Stand once hand reaches 17");

        // 2. Hard >= 17 (18 vs 8) with key removed from non-null hard map -> failsafe Stands without drawing
        bot.finishRound();
        loader.getHardStrategy().get("10").remove("18");
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "8"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "2"));
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size(), "Hard >= 17 must Stand via failsafe when key is absent");
        assertEquals(18, bot.getHands().getFirst().getScore());

        // 3. Soft < 17 (Soft 15: A+4) with softStrategy.get("8") == null -> failsafe Hits to Soft 17 -> failsafe Stands!
        bot.finishRound();
        dealer.hand = new Hand(new Card('S', "8"), new Card('C', "10"), 0);
        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "4"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "2")); // A + 4 + 2 = Soft 17 -> Stand
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size(), "Soft < 17 must Hit via failsafe when soft map is missing");
        assertEquals(17, bot.getHands().getFirst().getScore());

        // 4. Pair of 8s with splitStrategy.get("8") == null -> does not split, hits via hard failsafe (16 -> 16+4=20)
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "4"));
        bot.play(dealer);
        assertEquals(1, bot.getHands().size(), "Missing splitStrategy map for upcard must safely skip split");
        assertEquals(20, bot.getHands().getFirst().getScore());
    }

    @Test
    void testPlayEmptyHandsNatural21BustAndDeviationNullMaps() {
        dealer.hand = new Hand(new Card('S', "8"), new Card('C', "10"), 0);

        // 1. Empty hands -> safe no-op
        assertDoesNotThrow(() -> bot.play(dealer));
        assertTrue(bot.getHands().isEmpty());

        // 2. Natural 21 -> while loop skipped immediately
        bot.addHand(new Hand(new Card('H', "A"), new Card('D', "K"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "5"));
        int before = dealer.deck.getDeck().size();
        bot.play(dealer);
        assertEquals(before, dealer.deck.getDeck().size(), "Natural 21 must not draw any cards");

        // 3. Busting > 21 exits while loop cleanly (Hard 16 vs 8 -> Hits 10 -> 26)
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        prepareExactOneDeckWithTrueCount(dealer, 0, new Card('C', "10"), new Card('S', "2"));
        bot.play(dealer);
        assertEquals(3, bot.getHands().getFirst().getHand().size());
        assertEquals(26, bot.getHands().getFirst().getScore(), "Busting hand must stop immediately");

        // 4. Negative TC when tcZeroMap == null (upcard "8") and when tcZeroMap exists without "S" (17 vs 10)
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        prepareExactOneDeckWithTrueCount(dealer, -2, new Card('C', "2")); // 16 vs 8 at TC -2 -> basic Hit -> 18
        bot.play(dealer);
        assertEquals(18, bot.getHands().getFirst().getScore());

        bot.finishRound();
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "7"), 100));
        prepareExactOneDeckWithTrueCount(dealer, -2, new Card('C', "2")); // 17 vs 10 at TC -2 -> Stands
        bot.play(dealer);
        assertEquals(2, bot.getHands().getFirst().getHand().size(), "17 vs 10 at TC < 0 must Stand");
    }

    @Test
    void testSurrenderAdditionalGuardsAndHelperMethods() {
        dealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);

        // 1. Multiple hands (hands.size() > 1) -> must NOT surrender even if first hand is 16 vs 10
        bot.addHand(new Hand(new Card('H', "10"), new Card('D', "6"), 100));
        bot.addHand(new Hand(new Card('C', "10"), new Card('S', "9"), 100));
        bot.checkSurrender(dealer);
        assertEquals(2, bot.getHands().size(), "Must not surrender when player already holds multiple hands");
        assertEquals(0.0, bot.getWinnings(), 1e-9);

        // 2. Post-split 2-card 16 vs 10 (isFromSplit == true) -> must NOT surrender
        bot.finishRound();
        Hand split16 = new Hand(new Card('H', "10"), new Card('D', "6"), 100);
        split16.setFromSplit(true);
        bot.addHand(split16);
        bot.checkSurrender(dealer);
        assertEquals(1, bot.getHands().size(), "Post-split hand must not surrender");

        // 3. Splittable pair whose split rule is "dont_split" (7,7 vs 10) falls through to shouldSurrender -> false
        bot.finishRound();
        bot.addHand(new Hand(new Card('H', "7"), new Card('D', "7"), 100));
        bot.checkSurrender(dealer);
        assertEquals(1, bot.getHands().size(), "7,7 vs 10 should not surrender");

        // 4. Splittable pair (8,8 vs 10) when splitStrategy.get("10") is null -> falls through to surrender
        bot.finishRound();
        BlackjackStrategyLoader.getInstance().getSplitStrategy().remove("10");
        bot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        bot.checkSurrender(dealer);
        assertTrue(bot.getHands().isEmpty(), "When splitStrategy lacks upcard key, 16 vs 10 surrenders");
        assertEquals(-50.0, bot.getWinnings(), 1e-9);

        // 5. isSoft(null) and isSplittable edge cases (null card/hole, splitAces, 3 cards)
        assertFalse(bot.isSoft(null), "isSoft(null) must return false");
        assertFalse(bot.isSplittable(new Hand(null, new Card('H', "8"), 100)));
        assertFalse(bot.isSplittable(new Hand(new Card('H', "8"), null, 100)));

        Hand splitAcePair = new Hand(new Card('H', "A"), new Card('D', "A"), 100);
        splitAcePair.setSplitAces(true);
        assertFalse(bot.isSplittable(splitAcePair), "Split aces hand cannot be split again");

        Hand threeCardPair = new Hand(new Card('H', "8"), new Card('D', "8"), 100);
        threeCardPair.hit(new Card('C', "2"));
        assertFalse(bot.isSplittable(threeCardPair), "3-card hand is not splittable");
    }

    @Test
    void testOptionalCasinoRulesDasMaxSplitsRsaHitSplitAcesStrictRankAndDoubleOn() {
        // 1. DAS allows doubling after split + maxSplits=2 caps 8,8 resplits at 2 hands
        GameConfig dasMax2 = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                true, 2, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(dasMax2);
        BlackjackBot dasBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> dasList = new ArrayList<>();
        dasList.add(dasBot);
        Dealer dasDealer = new Dealer(dasList, dasMax2);
        dasDealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        dasDealer.deck.getDeck().clear();
        for (int i = 0; i < 40; i++) dasDealer.deck.getDeck().add(new Card('C', "8"));
        // Draw LIFO: newHand gets 8 (pair of 8s, cannot resplit due to maxSplits=2 -> stands? 16 vs 6 -> S),
        // origHand gets 3 (8+3=11 -> doubles under DAS!), double draw = 9 (20)
        dasDealer.deck.getDeck().add(new Card('D', "9"));
        dasDealer.deck.getDeck().add(new Card('C', "3"));
        dasDealer.deck.getDeck().add(new Card('S', "8"));
        dasBot.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 100));
        dasBot.play(dasDealer);

        assertEquals(2, dasBot.getHands().size(), "maxSplits=2 must cap resplitting at 2 hands");
        assertEquals(200, dasBot.getHands().get(0).getBet(), "DAS must allow doubling post-split 11");
        assertEquals(20, dasBot.getHands().get(0).getScore());

        // 2. RSA (without hitSplitAces): A,A splits into [A,A] and [A,2]; [A,A] resplits into [A,5] and [A,4], none hit!
        GameConfig rsaConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 4, true, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(rsaConfig);
        BlackjackBot rsaBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> rsaList = new ArrayList<>();
        rsaList.add(rsaBot);
        Dealer rsaDealer = new Dealer(rsaList, rsaConfig);
        rsaDealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        rsaDealer.deck.getDeck().clear();
        for (int i = 0; i < 40; i++) rsaDealer.deck.getDeck().add(new Card('C', "8"));
        // 1st split: newHand gets 2 ([A,2]), origHand gets A ([A,A]) -> resplits!
        // 2nd split: newHand2 gets 4 ([A,4]), origHand gets 5 ([A,5]) -> all 3 hands stand with 2 cards!
        rsaDealer.deck.getDeck().add(new Card('D', "5"));
        rsaDealer.deck.getDeck().add(new Card('C', "4"));
        rsaDealer.deck.getDeck().add(new Card('S', "A"));
        rsaDealer.deck.getDeck().add(new Card('H', "2"));
        rsaBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        rsaBot.play(rsaDealer);

        assertEquals(3, rsaBot.getHands().size(), "RSA must allow resplitting Aces into 3 hands");
        for (Hand h : rsaBot.getHands()) {
            assertEquals(2, h.getHand().size(), "Without --hit-split-aces, each split Ace still receives 1 card only");
        }

        // 3. hitSplitAces=true allows hitting after splitting Aces
        GameConfig hsaConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, true, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(hsaConfig);
        BlackjackBot hsaBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> hsaList = new ArrayList<>();
        hsaList.add(hsaBot);
        Dealer hsaDealer = new Dealer(hsaList, hsaConfig);
        hsaDealer.hand = new Hand(new Card('S', "10"), new Card('C', "7"), 0);
        hsaDealer.deck.getDeck().clear();
        for (int i = 0; i < 40; i++) hsaDealer.deck.getDeck().add(new Card('C', "8"));
        // Split draws: newHand gets 8 ([A,8]=19 stands), origHand gets 2 ([A,2]=13 hits 6 -> 19 stands)
        hsaDealer.deck.getDeck().add(new Card('D', "6"));
        hsaDealer.deck.getDeck().add(new Card('C', "2"));
        hsaDealer.deck.getDeck().add(new Card('S', "8"));
        hsaBot.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        hsaBot.play(hsaDealer);

        assertEquals(2, hsaBot.getHands().size());
        assertEquals(3, hsaBot.getHands().get(0).getHand().size(), "--hit-split-aces must allow hitting split Ace hand");
        assertEquals(19, hsaBot.getHands().get(0).getScore());

        // 4. strictRankSplit=true blocks 10,K split at TC+4 vs 6, while allowing K,K
        GameConfig strictConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, true, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(strictConfig);
        BlackjackBot strictBot = new BlackjackBot(1);
        assertFalse(strictBot.isSplittable(new Hand(new Card('H', "10"), new Card('D', "K"), 100), strictConfig),
                "--strict-rank-split must reject 10 + K");
        assertTrue(strictBot.isSplittable(new Hand(new Card('H', "K"), new Card('D', "K"), 100), strictConfig),
                "--strict-rank-split must allow K + K");
    }

    @Test
    void testAntiHeatCoverRulesSuppressTenSplitsInsuranceAndBetJumps() {
        GameConfig.CoverRules allCover = new GameConfig.CoverRules(true, true, 2.0, true, true);
        GameConfig coverConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                0, false, GameConfig.BetSpread.DEFAULT, 0, null, null, allCover);
        BlackjackStrategyLoader.initialize(coverConfig);

        // 1. --no-split-tens removes 20 vs 5/6 split deviations
        BlackjackBot coverBot = new BlackjackBot(1);
        ArrayList<BlackjackBot> list = new ArrayList<>();
        list.add(coverBot);
        Dealer d = new Dealer(list, coverConfig);
        d.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);
        d.deck.getDeck().clear();
        for (int i = 0; i < 52; i++) d.deck.getDeck().add(new Card('C', "8"));
        d.runningCount = 5; // TC = +5
        coverBot.addHand(new Hand(new Card('H', "10"), new Card('D', "10"), 100));
        coverBot.play(d);
        assertEquals(1, coverBot.getHands().size(), "--no-split-tens must stand on 10,10 vs 6 even at TC +5");
        assertEquals(20, coverBot.getHands().getFirst().getScore());

        // 2. --no-insurance declines insurance even at TC +5
        assertFalse(coverBot.takeInsurance(5), "--no-insurance must always decline insurance");

        // 3. --max-bet-jump 2.0 caps jump from 25 -> 400 down to 50 after push (net 0)
        coverBot.recordRoundOutcome(25, 0.0);
        assertEquals(50, coverBot.enterBet(4), "--max-bet-jump 2.0 must cap 25 -> 400 to 50");

        // 4. --no-raise-after-loss blocks any bet increase after losing previous round
        coverBot.recordRoundOutcome(50, -50.0);
        assertEquals(50, coverBot.enterBet(5), "--no-raise-after-loss must keep bet at 50 after a loss");

        // 5. --no-drop-after-win prevents dropping bet after winning previous round
        coverBot.recordRoundOutcome(200, 200.0);
        assertEquals(200, coverBot.enterBet(-2), "--no-drop-after-win must keep bet at 200 after a win");
    }
}