import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;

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
        assertEquals("10", dealer.hand.getCard().rank, "Dealer upcard should be 10");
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
}