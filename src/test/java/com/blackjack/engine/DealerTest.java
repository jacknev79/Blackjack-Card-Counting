package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Random;

public class DealerTest {
    private Dealer dealer;
    private ArrayList<BlackjackBot> players;
    private GameConfig config;

    @BeforeEach
    void setUp() {
        config = new GameConfig(1, 0, 0, 1, 1, false,true, true);
        BlackjackStrategyLoader.initialize(config);
        players = new ArrayList<>();
        players.add(new BlackjackBot(1));
        // Config: 1 player, 0 pen, 1 shoe, 1 game, surrender true, H17 true
        dealer = new Dealer(players, config);
    }

    private void stackDeckBackwards(Card... cards) {
        dealer.deck.getDeck().clear();
        // Deck uses removeLast(), so first card to be drawn must be at the end
        for (int i = cards.length - 1; i >= 0; i--) {
            dealer.deck.getDeck().add(cards[i]);
        }
    }

    @Test
    void testDealDistributesCardsCorrectly() {
        // Dealer up, dealer hole, player card, player hole
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "9"), // Dealer: 19
                new Card('S', "8"), new Card('D', "8")   // Player: 16
        );

        dealer.deal();

        assertEquals(19, dealer.hand.getScore(), "Dealer should have 19");
        assertEquals("10", dealer.hand.getCard().getRankLabel(), "Dealer upcard should be 10");
        assertEquals(16, players.get(0).getHands().get(0).getScore(), "Player should have 16");
    }

    @Test
    void testCardCountingLogic() {
        dealer.deck.getDeck().clear();

        // High cards (-1)
        dealer.deck.getDeck().add(new Card('H', "A"));
        dealer.deck.getDeck().add(new Card('S', "K"));
        // Neutral cards (0)
        dealer.deck.getDeck().add(new Card('C', "8"));
        // Low cards (+1)
        dealer.deck.getDeck().add(new Card('D', "2"));
        dealer.deck.getDeck().add(new Card('H', "6"));

        // Simulate drawing them one by one
        while (!dealer.deck.getDeck().isEmpty()) {
            dealer.takeCard();
        }

        // Calculation: A(-1) + K(-1) + 8(0) + 2(+1) + 6(+1) = 0
        assertEquals(0, dealer.runningCount, "Running count should equal 0");
    }

    @Test
    void testIsSoft() {
        dealer.hand = new Hand(new Card('H', "A"), new Card('S', "6"), 0);
        assertTrue(dealer.isSoft(), "A + 6 is a soft 17");

        dealer.hand.hit(new Card('D', "10")); // Score becomes 17 (Hard)
        assertFalse(dealer.isSoft(), "A + 6 + 10 is a hard 17");
    }

    @Test
    void testDealerHitsSoft17() {
        // H17 is true in config
        dealer.hand = new Hand(new Card('H', "A"), new Card('S', "6"), 0); // Soft 17

        stackDeckBackwards(new Card('C', "2")); // Next card is a 2

        int finalScore = dealer.play();

        assertEquals(19, finalScore, "Dealer should hit soft 17 and get 19");
    }

    @Test
    void testDealerStandsHard17() {
        dealer.hand = new Hand(new Card('H', "10"), new Card('S', "7"), 0); // Hard 17
        stackDeckBackwards(new Card('C', "2")); // Shouldn't be drawn

        int finalScore = dealer.play();

        assertEquals(17, finalScore, "Dealer should stand on hard 17");
        assertFalse(dealer.deck.getDeck().isEmpty(), "Deck should not be empty, dealer stood");
    }

    @Test
    void testHasBlackjack() {
        dealer.hand = new Hand(new Card('H', "A"), new Card('S', "K"), 0);
        assertTrue(dealer.hasBlackjack(), "A + K is Blackjack");

        dealer.hand = new Hand(new Card('H', "10"), new Card('S', "10"), 0);
        assertFalse(dealer.hasBlackjack(), "10 + 10 is 20, not Blackjack");
    }

    @Test
    void testHoleCardNotCountedUntilRevealedAndBetsUsePreDealCount() {
        // Dealer upcard: 2 (+1), Dealer hole: K (-1), Player cards: 3 (+1), 4 (+1)
        stackDeckBackwards(
                new Card('H', "2"), new Card('S', "K"),
                new Card('C', "3"), new Card('D', "4")
        );
        // Add 52 neutral 8s underneath so true count = runningCount / ~1 deck
        for (int i = 0; i < 52; i++) {
            dealer.deck.getDeck().addFirst(new Card('C', "8"));
        }

        dealer.runningCount = 0;
        dealer.deal();

        // Pre-deal TC was 0, so player bet must be 25
        assertEquals(25, players.getFirst().getBet(), "Player must size bet before round cards are dealt");
        // Visible cards: Dealer 2 (+1) + Player 3 (+1) + Player 4 (+1) = +3 (Dealer hole K must NOT be counted yet)
        assertEquals(3, dealer.runningCount, "Unrevealed dealer hole card must not be included in runningCount");

        dealer.revealHoleCard();
        assertEquals(2, dealer.runningCount, "Revealing dealer hole card K (-1) updates runningCount to +2");
    }

    @Test
    void testTrueCountUsesFloatingPointDecksRemaining() {
        dealer.deck.getDeck().clear();
        // 103 cards remaining (~1.98 decks) with runningCount = +3 -> +3 / 1.98 = +1.51 -> floor = 1 (not +3!)
        for (int i = 0; i < 103; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = 3;
        assertEquals(1, dealer.getTrueCount(), "103 cards (~1.98 decks) with RC +3 should yield TC 1, not 3");

        // 26 cards remaining (0.5 decks) with runningCount = +3 -> +3 / 0.5 = +6 (not +3!)
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 26; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = 3;
        assertEquals(6, dealer.getTrueCount(), "26 cards (0.5 decks) with RC +3 should yield TC 6");
    }

    @Test
    void testEarlySurrenderedPlayerDoesNotTakeInsurance() {
        GameConfig earlySurrConfig = new GameConfig(1, 0, 0, 1, 1, true, false, true);
        BlackjackStrategyLoader.initialize(earlySurrConfig);
        BlackjackBot bot = new BlackjackBot(1);
        ArrayList<BlackjackBot> list = new ArrayList<>();
        list.add(bot);
        Dealer d = new Dealer(list, earlySurrConfig);

        d.deck.getDeck().clear();
        for (int i = 0; i < 48; i++) {
            d.deck.getDeck().add(new Card('C', "8"));
        }
        // High count on exactly 52 cards (1.0 deck) -> TC = +10, bet = 1000
        d.runningCount = 10;
        // Drawn from end: Dealer up A, Dealer hole 5 (no BJ), Player 10, Player 6 (Hard 16 vs A -> Early Surrender)
        d.deck.getDeck().add(new Card('D', "6"));
        d.deck.getDeck().add(new Card('S', "10"));
        d.deck.getDeck().add(new Card('C', "5"));
        d.deck.getDeck().add(new Card('H', "A"));

        d.deal();

        // Bet at TC +10 is 1000; early surrender loses 500. Insurance must NOT deduct another 500!
        assertEquals(-500.0, bot.getWinnings(), 1e-9, "Early surrendered player must not buy or lose insurance");
    }

    // =========================================================================
    // Soft 17 Rule: S17 vs H17
    // =========================================================================

    @Test
    void testDealerStandsOnSoft17WhenS17Configured() {
        GameConfig s17Config = new GameConfig(1, 0, 0, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(s17Config);
        Dealer s17Dealer = new Dealer(players, s17Config);

        // Initial Soft 17 (A + 6)
        s17Dealer.hand = new Hand(new Card('H', "A"), new Card('S', "6"), 0);
        s17Dealer.deck.getDeck().clear();
        s17Dealer.deck.getDeck().add(new Card('C', "2")); // Must not be drawn

        int finalScore = s17Dealer.play();
        assertEquals(17, finalScore, "S17 dealer must stand on initial Soft 17");
        assertEquals(1, s17Dealer.deck.getDeck().size(), "S17 dealer must not draw a card on Soft 17");

        // Multi-card Soft 17 reached by hitting Soft 16 (A + 5 + A = Soft 17)
        s17Dealer.hand = new Hand(new Card('H', "A"), new Card('S', "5"), 0);
        s17Dealer.deck.getDeck().clear();
        s17Dealer.deck.getDeck().add(new Card('D', "3")); // Must not be drawn after hitting to Soft 17
        s17Dealer.deck.getDeck().add(new Card('C', "A")); // Drawn first: A + 5 + A = Soft 17

        int hitToSoft17Score = s17Dealer.play();
        assertEquals(17, hitToSoft17Score, "S17 dealer hitting Soft 16 to Soft 17 must stand");
        assertTrue(s17Dealer.isSoft(), "A + 5 + A is still Soft 17");
        assertEquals(1, s17Dealer.deck.getDeck().size(), "Only one card should have been drawn");
    }

    @Test
    void testDealerHitsSoft17MultipleTimesWhenH17Configured() {
        // H17 is true in setUp config: Soft 17 (A + 6) hits 5 -> Hard 12 -> hits 7 -> Hard 19
        dealer.hand = new Hand(new Card('H', "A"), new Card('S', "6"), 0);
        stackDeckBackwards(new Card('C', "5"), new Card('D', "7"));

        int finalScore = dealer.play();
        assertEquals(19, finalScore, "H17 dealer must hit Soft 17, convert to Hard 12, and hit to 19");
        assertFalse(dealer.isSoft(), "Final hand A + 6 + 5 + 7 is Hard 19");
        assertTrue(dealer.deck.getDeck().isEmpty(), "Both stacked cards should have been drawn");
    }

    // =========================================================================
    // Insurance Phase
    // =========================================================================

    @Test
    void testWinningInsurancePaysFullBetAndImmediatelyRevealsHoleCard() {
        // Pre-deal: 52 cards (48 neutral 8s + 4 dealt cards), runningCount = 4 -> preDeal TC = 4 -> bet = 400
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 48; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        // Deal order (from end): Dealer A (-1), Dealer K (-1, BJ!), Player 5 (+1), Player 6 (+1)
        dealer.deck.getDeck().add(new Card('D', "6"));
        dealer.deck.getDeck().add(new Card('S', "5"));
        dealer.deck.getDeck().add(new Card('C', "K"));
        dealer.deck.getDeck().add(new Card('H', "A"));
        dealer.runningCount = 4;

        dealer.deal();

        BlackjackBot bot = players.getFirst();
        assertEquals(400, bot.getBet(), "Pre-deal TC +4 sets bet to 400");
        // At insurance check: 48 cards left (~0.923 decks), RC = 4 - 1 (Dealer A) + 1 + 1 (Player 5,6) = +5 -> TC = +5 >= 3
        assertEquals(400.0, bot.getWinnings(), 1e-9, "Winning insurance against dealer Blackjack pays +1.0 * bet");
        assertTrue(dealer.hasBlackjack(), "Dealer has A + K Blackjack");

        // Dealer hole card K (-1) must ALREADY be revealed and counted at the end of deal()
        assertEquals(4, dealer.runningCount, "Dealer hole card K (-1) must be immediately counted when dealer has Blackjack");
        dealer.revealHoleCard();
        assertEquals(4, dealer.runningCount, "Subsequent revealHoleCard() must not double-count hole card");
    }

    @Test
    void testLosingInsuranceDeductsHalfBetIncludingFractionalAmountOnMinimumBet() {
        // Pre-deal: 13 neutral 8s + 4 dealt cards = 17 cards, runningCount = 0 -> preDeal TC = 0 -> bet = $25
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 13; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        // Deal order (from end): Dealer A (-1), Dealer 5 (+1, Soft 16 - NO BJ), Player 2 (+1), Player 3 (+1)
        dealer.deck.getDeck().add(new Card('D', "3"));
        dealer.deck.getDeck().add(new Card('S', "2"));
        dealer.deck.getDeck().add(new Card('C', "5"));
        dealer.deck.getDeck().add(new Card('H', "A"));
        dealer.runningCount = 0;

        dealer.deal();

        BlackjackBot bot = players.getFirst();
        assertEquals(25, bot.getBet(), "Pre-deal TC 0 must produce $25 minimum bet");
        // At insurance check: 13 cards left (0.25 decks), RC = 0 - 1 (Dealer A) + 1 + 1 (Player 2,3) = +1 -> TC = +4 >= 3
        assertFalse(dealer.hasBlackjack(), "Dealer A + 5 is Soft 16, not Blackjack");
        assertEquals(-12.5, bot.getWinnings(), 1e-9, "Losing insurance on $25 bet must deduct exact fractional $12.50");

        // Because dealer lacks Blackjack, hole card 5 (+1) is NOT counted yet
        assertEquals(1, dealer.runningCount, "Hole card must remain uncounted when dealer lacks Blackjack");
        dealer.revealHoleCard();
        assertEquals(2, dealer.runningCount, "Revealing hole card 5 (+1) increments runningCount to +2");
    }

    @Test
    void testDecliningInsuranceWhenTrueCountBelowThree() {
        // 48 neutral 8s + 4 dealt cards = 52 cards; RC = 2 -> preDeal TC = 2 -> bet = 200
        // Deal: Dealer A (-1), Dealer K (-1, BJ), Player 6 (+1), Player 8 (0) -> post-deal RC = 2, 48 cards -> TC = floor(2 / 0.923) = 2 (< 3)
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 48; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.deck.getDeck().add(new Card('D', "8"));
        dealer.deck.getDeck().add(new Card('S', "6"));
        dealer.deck.getDeck().add(new Card('C', "K"));
        dealer.deck.getDeck().add(new Card('H', "A"));
        dealer.runningCount = 2;

        dealer.deal();

        BlackjackBot bot = players.getFirst();
        assertEquals(200, bot.getBet());
        assertTrue(dealer.hasBlackjack());
        assertEquals(0.0, bot.getWinnings(), 1e-9, "Bot must decline insurance when TC < 3 even if dealer has Blackjack");
    }

    @Test
    void testDealerTenUpBlackjackDoesNotOfferInsuranceButStillRevealsHoleAce() {
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 48; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        // Dealer 10 (-1), Dealer A (-1, BJ), Player 5 (+1), Player 6 (+1), high count TC = +6
        dealer.deck.getDeck().add(new Card('D', "6"));
        dealer.deck.getDeck().add(new Card('S', "5"));
        dealer.deck.getDeck().add(new Card('C', "A"));
        dealer.deck.getDeck().add(new Card('H', "10"));
        dealer.runningCount = 6;

        dealer.deal();

        assertEquals(0.0, players.getFirst().getWinnings(), 1e-9, "Insurance is never offered on a 10 upcard");
        assertTrue(dealer.hasBlackjack(), "10 + A is still dealer Blackjack");
        // RC: 6 - 1 (Dealer 10) + 1 + 1 (Player 5,6) - 1 (Dealer hole A revealed) = 6
        assertEquals(6, dealer.runningCount, "Dealer hole Ace must be revealed immediately on 10-up Blackjack");
    }

    // =========================================================================
    // Late Surrender Phase
    // =========================================================================

    @Test
    void testProcessLateSurrenderPhaseTriggersWhenEnabledAndDealerLacksBlackjack() {
        // Default config has lateSurrender = true, earlySurrender = false
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "7"), // Dealer: 17 (no BJ)
                new Card('S', "10"), new Card('D', "6")  // Player: Hard 16 vs 10 -> Surrender
        );

        dealer.deal();
        BlackjackBot bot = players.getFirst();
        assertEquals(1, bot.getHands().size(), "Hand is not surrendered during deal() when earlySurrender is false");

        dealer.processLateSurrenderPhase();

        assertTrue(bot.getHands().isEmpty(), "Late surrender must forfeit player hand when dealer lacks Blackjack");
        assertEquals(-12.5, bot.getWinnings(), 1e-9, "Surrendering $25 bet forfeits $12.50");
    }

    @Test
    void testProcessLateSurrenderPhaseBlockedWhenDealerHasBlackjack() {
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "A"), // Dealer: Blackjack!
                new Card('S', "10"), new Card('D', "6")  // Player: Hard 16 vs 10
        );

        dealer.deal();
        dealer.processLateSurrenderPhase();

        BlackjackBot bot = players.getFirst();
        assertEquals(1, bot.getHands().size(), "Late surrender must NOT trigger when dealer has Blackjack");
        assertEquals(0.0, bot.getWinnings(), 1e-9, "No surrender deduction should occur during late surrender phase against BJ");
    }

    @Test
    void testProcessLateSurrenderPhaseNoOpWhenLateSurrenderDisabled() {
        GameConfig noSurrConfig = new GameConfig(1, 0, 0, 1, 1, false, false, true);
        BlackjackStrategyLoader.initialize(noSurrConfig);
        BlackjackBot bot = new BlackjackBot(1);
        ArrayList<BlackjackBot> list = new ArrayList<>();
        list.add(bot);
        Dealer noSurrDealer = new Dealer(list, noSurrConfig);

        noSurrDealer.deck.getDeck().clear();
        noSurrDealer.deck.getDeck().add(new Card('D', "6"));
        noSurrDealer.deck.getDeck().add(new Card('S', "10"));
        noSurrDealer.deck.getDeck().add(new Card('C', "7"));
        noSurrDealer.deck.getDeck().add(new Card('H', "10"));

        noSurrDealer.deal();
        noSurrDealer.processLateSurrenderPhase();

        assertEquals(1, bot.getHands().size(), "Late surrender must not trigger when lateSurrender is false");
        assertEquals(0.0, bot.getWinnings(), 1e-9);
    }

    // =========================================================================
    // Empty Shoe, Insufficient Cards, True Count Floors & Idempotency
    // =========================================================================

    @Test
    void testDealWithEmptyOrInsufficientCardsHandlesGracefully() {
        // 1. Completely empty shoe (0 cards)
        dealer.deck.getDeck().clear();
        dealer.deal();
        assertNull(dealer.hand, "Dealer hand should be null when shoe has 0 cards");
        assertTrue(players.getFirst().getHands().isEmpty(), "Player should have no hands when shoe is empty");

        // 2. Only 1 card in shoe (dealer hole card missing)
        stackDeckBackwards(new Card('H', "10"));
        dealer.deal();
        assertNull(dealer.hand, "Dealer hand should be null when shoe has only 1 card");
        assertTrue(players.getFirst().getHands().isEmpty());

        // 3. Only 3 cards in shoe (dealer gets 2 cards, player only has 1 card available -> breaks cleanly)
        stackDeckBackwards(new Card('H', "10"), new Card('C', "7"), new Card('S', "8"));
        dealer.deal();
        assertNotNull(dealer.hand, "Dealer should receive valid 2-card hand");
        assertEquals(17, dealer.hand.getScore());
        assertTrue(players.getFirst().getHands().isEmpty(), "Player should not receive an incomplete hand");
    }

    @Test
    void testPlayAndTakeCardOnEmptyShoe() {
        dealer.deck.getDeck().clear();
        dealer.runningCount = 5;

        assertNull(dealer.takeCard(), "takeCard() on empty deck must return null");
        assertEquals(5, dealer.runningCount, "takeCard() on empty deck must not change runningCount");

        // Dealer has Hard 14 and tries to hit on an empty shoe -> terminates loop cleanly
        dealer.hand = new Hand(new Card('H', "10"), new Card('C', "4"), 0);
        int score = dealer.play();
        assertEquals(14, score, "Dealer play() must terminate cleanly if shoe runs out mid-hand");
    }

    @Test
    void testGetTrueCountEdgeCasesZeroCardsQuarterDeckFloorAndNegativeFloor() {
        // 1. 0 cards remaining -> returns runningCount directly
        dealer.deck.getDeck().clear();
        dealer.runningCount = 7;
        assertEquals(7, dealer.getTrueCount(), "0 cards remaining should return positive runningCount directly");
        dealer.runningCount = -4;
        assertEquals(-4, dealer.getTrueCount(), "0 cards remaining should return negative runningCount directly");

        // 2. Fewer than 13 cards remaining -> floored at 0.25 decks (multiplier of 4x, not 52/N)
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 5; i++) {
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = 2;
        assertEquals(8, dealer.getTrueCount(), "5 cards remaining uses 0.25-deck floor: 2 / 0.25 = 8");
        dealer.runningCount = -1;
        assertEquals(-4, dealer.getTrueCount(), "5 cards remaining with RC -1 uses 0.25-deck floor: -1 / 0.25 = -4");

        // 3. Negative running counts floor toward negative infinity (not truncated toward 0)
        dealer.deck.getDeck().clear();
        for (int i = 0; i < 104; i++) { // 2.0 decks
            dealer.deck.getDeck().add(new Card('C', "8"));
        }
        dealer.runningCount = -1; // -1 / 2.0 = -0.5 -> Math.floor(-0.5) = -1
        assertEquals(-1, dealer.getTrueCount(), "RC -1 over 2.0 decks (-0.5) must floor to -1, not 0");

        dealer.runningCount = -3; // -3 / 2.0 = -1.5 -> Math.floor(-1.5) = -2
        assertEquals(-2, dealer.getTrueCount(), "RC -3 over 2.0 decks (-1.5) must floor to -2, not -1");
    }

    @Test
    void testRevealHoleCardIdempotencyAndAccessors() {
        // Calling revealHoleCard when hand is null is a safe no-op
        dealer.hand = null;
        dealer.runningCount = 0;
        assertDoesNotThrow(() -> dealer.revealHoleCard());
        assertFalse(dealer.isSoft(), "isSoft() should be false when dealer hand is null");
        assertFalse(dealer.hasBlackjack(), "hasBlackjack() should be false when dealer hand is null");

        // Deal a round and call revealHoleCard() multiple times
        stackDeckBackwards(
                new Card('H', "6"), new Card('C', "K"), // Dealer: up 6 (+1), hole K (-1)
                new Card('S', "8"), new Card('D', "9")  // Player: 8 (0), 9 (0)
        );
        dealer.runningCount = 0;
        dealer.deal();

        assertEquals(6, dealer.upCard(), "upCard() must return the dealer face-up card rank");
        assertSame(players, dealer.getPlayers(), "getPlayers() must return the table player list");
        assertEquals(1, dealer.runningCount, "Before reveal, only upcard 6 (+1) is counted");

        dealer.revealHoleCard();
        assertEquals(0, dealer.runningCount, "First revealHoleCard() counts hole K (-1) -> RC = 0");

        dealer.revealHoleCard();
        dealer.revealHoleCard();
        assertEquals(0, dealer.runningCount, "Repeated revealHoleCard() calls must be idempotent");

        // 3-card 21 is NOT Blackjack
        dealer.hand = new Hand(new Card('H', "7"), new Card('C', "7"), 0);
        dealer.hand.hit(new Card('D', "7"));
        assertEquals(21, dealer.hand.getScore());
        assertFalse(dealer.hasBlackjack(), "3-card 21 must not be treated as natural Blackjack");
    }

    // =========================================================================
    // Multi-Player Surrender & Insurance Mixes, Deck Boundaries & Dealer 18+
    // =========================================================================

    @Test
    void testMultiPlayerEarlySurrenderAndInsuranceMixWithDealerBlackjackAndNoBlackjack() {
        GameConfig earlySurrConfig = new GameConfig(2, 1, 0, 1, 1, true, false, true);
        BlackjackStrategyLoader.initialize(earlySurrConfig);

        BlackjackBot surrenderingBot = new BlackjackBot(1);
        BlackjackBot insuredBot = new BlackjackBot(2);
        DummyBot uninsuredDummy = new DummyBot(-1, new Random(1L), 0.0); // Never takes insurance

        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(surrenderingBot);
        table.add(insuredBot);
        table.add(uninsuredDummy);
        Dealer multiDealer = new Dealer(table, earlySurrConfig);

        // Case 1: Dealer has Ace + K (Blackjack).
        // Setup 52 cards total before deal with RC = 4 -> preDeal TC = 4 -> bots bet 400 each.
        // Cards dealt (8 total, 44 left):
        // Dealer: A (-1), K (-1) [hole K not yet counted at insurance time!]
        // Player 1 (surrenderingBot): 10 (-1), 6 (+1) -> Hard 16 vs A -> Early Surrender (-200), skips insurance
        // Player 2 (insuredBot): 2 (+1), 3 (+1) -> kept, post-deal RC = 4 - 1 - 1 + 1 + 1 + 1 = +5, 44 cards -> TC = 5 >= 3 -> buys insurance (+400)
        // Player 3 (uninsuredDummy): 5 (+1), 4 (+1) -> kept, declines insurance (0)
        multiDealer.deck.getDeck().clear();
        for (int i = 0; i < 44; i++) {
            multiDealer.deck.getDeck().add(new Card('C', "8"));
        }
        multiDealer.deck.getDeck().add(new Card('D', "4"));
        multiDealer.deck.getDeck().add(new Card('S', "5"));
        multiDealer.deck.getDeck().add(new Card('D', "3"));
        multiDealer.deck.getDeck().add(new Card('S', "2"));
        multiDealer.deck.getDeck().add(new Card('D', "6"));
        multiDealer.deck.getDeck().add(new Card('S', "10"));
        multiDealer.deck.getDeck().add(new Card('C', "K"));
        multiDealer.deck.getDeck().add(new Card('H', "A"));
        multiDealer.runningCount = 4;

        multiDealer.deal();

        assertTrue(surrenderingBot.getHands().isEmpty(), "Surrendering bot forfeits hand during early surrender");
        assertEquals(-200.0, surrenderingBot.getWinnings(), 1e-9, "Early surrender on $400 bet loses $200 and skips insurance");
        assertEquals(1, insuredBot.getHands().size(), "Non-surrendering counter keeps hand");
        assertEquals(400.0, insuredBot.getWinnings(), 1e-9, "Insured bot wins +400 on dealer Blackjack");
        assertEquals(1, uninsuredDummy.getHands().size());
        assertEquals(0.0, uninsuredDummy.getWinnings(), 1e-9, "Uninsured dummy neither pays nor wins insurance");

        // Case 2: Dealer has Ace + 5 (NO Blackjack).
        surrenderingBot.finishRound();
        insuredBot.finishRound();
        uninsuredDummy.finishRound();
        surrenderingBot.winnings = 0;
        insuredBot.winnings = 0;
        uninsuredDummy.winnings = 0;

        multiDealer.deck.getDeck().clear();
        for (int i = 0; i < 44; i++) {
            multiDealer.deck.getDeck().add(new Card('C', "8"));
        }
        multiDealer.deck.getDeck().add(new Card('D', "4"));
        multiDealer.deck.getDeck().add(new Card('S', "5"));
        multiDealer.deck.getDeck().add(new Card('D', "3"));
        multiDealer.deck.getDeck().add(new Card('S', "2"));
        multiDealer.deck.getDeck().add(new Card('D', "6"));
        multiDealer.deck.getDeck().add(new Card('S', "10"));
        multiDealer.deck.getDeck().add(new Card('C', "5"));
        multiDealer.deck.getDeck().add(new Card('H', "A"));
        multiDealer.runningCount = 4;

        multiDealer.deal();

        assertTrue(surrenderingBot.getHands().isEmpty());
        assertEquals(-200.0, surrenderingBot.getWinnings(), 1e-9, "Early surrendered player does not lose extra insurance");
        assertEquals(-200.0, insuredBot.getWinnings(), 1e-9, "Insured player loses 0.5x bet when dealer lacks Blackjack");
        assertEquals(0.0, uninsuredDummy.getWinnings(), 1e-9, "Uninsured player loses nothing on insurance");
    }

    @Test
    void testMultiPlayerLateSurrenderMixAndAceUpNoInsuranceNoBlackjack() {
        GameConfig lateSurrConfig = new GameConfig(2, 1, 0, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(lateSurrConfig);

        BlackjackBot surrenderBot = new BlackjackBot(1);
        BlackjackBot splitPairBot = new BlackjackBot(2);
        Random declineInsuranceSkipSurrender = new Random(1L) {
            private int doubleCalls = 0;

            @Override
            public double nextDouble() {
                // 1st call is takeInsurance() (>= 0.5 declines); subsequent calls are checkSurrender() (< 1.0 skips)
                return (doubleCalls++ == 0) ? 0.9 : 0.1;
            }
        };
        DummyBot nonSurrenderDummy = new DummyBot(-1, declineInsuranceSkipSurrender, 1.0); // Declines insurance, skips surrender

        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(surrenderBot);
        table.add(splitPairBot);
        table.add(nonSurrenderDummy);
        Dealer multiDealer = new Dealer(table, lateSurrConfig);

        // Dealer has Ace + 6 (Soft 17, NO BJ) at low count so NO ONE takes insurance (!hasBlackjack() && insured.isEmpty())
        multiDealer.deck.getDeck().clear();
        for (int i = 0; i < 44; i++) {
            multiDealer.deck.getDeck().add(new Card('C', "8"));
        }
        multiDealer.deck.getDeck().add(new Card('D', "6"));  // Dummy: 10 + 6 (16 vs A, skipped due to prob 1.0)
        multiDealer.deck.getDeck().add(new Card('S', "10"));
        multiDealer.deck.getDeck().add(new Card('D', "8"));  // Bot 2: 8 + 8 (split priority, must NOT surrender)
        multiDealer.deck.getDeck().add(new Card('S', "8"));
        multiDealer.deck.getDeck().add(new Card('D', "6"));  // Bot 1: 10 + 6 (Hard 16 vs A -> surrenders)
        multiDealer.deck.getDeck().add(new Card('S', "10"));
        multiDealer.deck.getDeck().add(new Card('C', "6"));  // Dealer hole: 6 (no BJ)
        multiDealer.deck.getDeck().add(new Card('H', "A"));  // Dealer up: A
        multiDealer.runningCount = 0;

        multiDealer.deal();
        assertEquals(0.0, surrenderBot.getWinnings(), 1e-9, "No insurance bought when TC < 3");
        assertEquals(0.0, splitPairBot.getWinnings(), 1e-9);
        assertEquals(0.0, nonSurrenderDummy.getWinnings(), 1e-9, "DummyBot declines insurance so insured list stays empty");

        multiDealer.processLateSurrenderPhase();

        assertTrue(surrenderBot.getHands().isEmpty(), "Hard 16 vs A must late-surrender");
        assertEquals(-12.5, surrenderBot.getWinnings(), 1e-9);
        assertEquals(1, splitPairBot.getHands().size(), "Pair of 8s must NOT late-surrender");
        assertEquals(0.0, splitPairBot.getWinnings(), 1e-9);
        assertEquals(1, nonSurrenderDummy.getHands().size(), "DummyBot with prob 1.0 skips late-surrender");
        assertEquals(0.0, nonSurrenderDummy.getWinnings(), 1e-9);
    }

    @Test
    void testDealerStandsAbove17AndPartialMultiPlayerDealBreaksCleanly() {
        // 1. Dealer stands immediately on Hard 18 and Soft 18 even under H17
        dealer.hand = new Hand(new Card('H', "10"), new Card('S', "8"), 0);
        stackDeckBackwards(new Card('C', "2"));
        assertEquals(18, dealer.play(), "Dealer must stand on Hard 18");
        assertEquals(1, dealer.deck.getDeck().size());

        dealer.hand = new Hand(new Card('H', "A"), new Card('S', "7"), 0);
        assertEquals(18, dealer.play(), "H17 dealer must stand on Soft 18");
        assertEquals(1, dealer.deck.getDeck().size());

        // 2. Partial deal with 2 players: 4 cards in shoe -> dealer gets 2, player 1 gets 2, player 2 gets 0 (card == null break)
        BlackjackBot p2 = new BlackjackBot(2);
        players.add(p2);
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "7"),
                new Card('S', "9"), new Card('D', "9")
        );
        dealer.deal();
        assertNotNull(dealer.hand);
        assertEquals(1, players.get(0).getHands().size());
        assertTrue(players.get(1).getHands().isEmpty(), "Second player must receive no hand when shoe runs dry");

        // 3. Verify Hi-Lo counts for remaining card ranks: J(-1), Q(-1), 7(0), 9(0), 3(+1), 4(+1), 5(+1)
        dealer.deck.getDeck().clear();
        dealer.runningCount = 0;
        stackDeckBackwards(
                new Card('H', "J"), new Card('S', "Q"),
                new Card('C', "7"), new Card('D', "9"),
                new Card('H', "3"), new Card('S', "4"), new Card('C', "5")
        );
        while (!dealer.deck.getDeck().isEmpty()) {
            dealer.takeCard();
        }
        // -1 - 1 + 0 + 0 + 1 + 1 + 1 = +1
        assertEquals(1, dealer.runningCount);
    }

    @Test
    void testBurnCardsRemovesUnseenCardsWithoutChangingRunningCount() {
        GameConfig burnConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 3, false);
        BlackjackStrategyLoader.initialize(burnConfig);
        Dealer burnDealer = new Dealer(players, burnConfig);

        assertEquals(101, burnDealer.deck.getDeck().size(), "2-deck shoe (104) minus 3 burn cards must have 101 cards");
        assertEquals(0, burnDealer.runningCount, "Burned cards are unseen and must not alter runningCount");

        // Resetting shoe for CSM also re-burns 3 cards and resets runningCount
        burnDealer.runningCount = 5;
        burnDealer.resetShoeForCsm();
        assertEquals(101, burnDealer.deck.getDeck().size());
        assertEquals(0, burnDealer.runningCount);
    }
}