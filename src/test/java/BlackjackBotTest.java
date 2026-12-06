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
}