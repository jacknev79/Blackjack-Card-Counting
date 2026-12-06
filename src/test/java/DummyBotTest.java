import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class DummyBotTest {
    private Dealer dealer;
    private GameConfig config;

    @BeforeEach
    void setUp() {
        config = new GameConfig(1, 1, 10, 2, 1, false, false, true);
        BlackjackStrategyLoader.initialize(config);

        ArrayList<BlackjackBot> players = new ArrayList<>();
        players.add(new DummyBot(1));
        dealer = new Dealer(players, config);
    }

    @Test
    void testInheritsFromBlackjackBotAndUsesNegativeBotId() {
        DummyBot defaultDummy = new DummyBot();
        DummyBot positiveArgDummy = new DummyBot(2);
        DummyBot negativeArgDummy = new DummyBot(-3);

        assertInstanceOf(BlackjackBot.class, defaultDummy);
        assertTrue(defaultDummy.getBotId() < 0, "Default DummyBot ID should be negative");
        assertEquals(-2, positiveArgDummy.getBotId(), "Positive ID should be converted to negative so Game skips dummy winnings");
        assertEquals(-3, negativeArgDummy.getBotId(), "Negative ID should be preserved");
    }

    @Test
    void testEnterBetIgnoresTrueCountAndVariesPseudoRandomly() {
        DummyBot lowCountBot = new DummyBot(1, new Random(12345L), 0.25);
        DummyBot highCountBot = new DummyBot(2, new Random(12345L), 0.25);

        Set<Integer> observedBets = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            int betAtNegativeCount = lowCountBot.enterBet(-5);
            int betAtHighCount = highCountBot.enterBet(10);

            assertEquals(betAtNegativeCount, betAtHighCount,
                    "With identical RNG seeds, DummyBot bet must be identical regardless of trueCount");
            assertTrue(betAtNegativeCount > 0, "Bet must be positive");
            observedBets.add(betAtNegativeCount);
        }

        assertTrue(observedBets.size() > 1, "DummyBot should vary its bet size pseudo-randomly across hands");
    }

    @Test
    void testNeverUsesDeviationStrategiesEvenAtHighTrueCount() {
        // Set randomPlayProbability = 0.0 to isolate strategy lookup behavior.
        // At True Count +5, BlackjackBot deviates on 16 vs 10 (Stands instead of Basic Strategy Hit).
        DummyBot dummyBot = new DummyBot(1, new Random(1L), 0.0);
        dealer.runningCount = 20; // High positive count (TC >= 5 on <4 decks)

        Hand hand = new Hand(new Card('H', "10"), new Card('C', "6"), 50); // Hard 16
        dummyBot.addHand(hand);
        dealer.hand = new Hand(new Card('S', "10"), new Card('D', "7"), 0); // Upcard 10

        dealer.deck.getDeck().clear();
        // Add >= 52 cards so getTrueCount() stays high (+5), with top card = 3 (16 + 3 = 19 -> Stand)
        for (int i = 0; i < 60; i++) {
            dealer.deck.getDeck().add(new Card('C', "2"));
        }
        dealer.deck.getDeck().add(new Card('D', "3")); // Top of deck (drawn via removeLast)

        assertTrue(dealer.getTrueCount() >= 5, "Precondition: True count should be high enough to trigger deviations in BlackjackBot");

        dummyBot.play(dealer);

        assertEquals(3, dummyBot.getHands().getFirst().getHand().size(),
                "DummyBot must follow Basic Strategy (Hit 16 vs 10) and NEVER use TC>=0 Stand deviation");
        assertEquals(19, dummyBot.getHands().getFirst().getScore());
    }

    @Test
    void testRandomDeviationsFromBasicStrategyOccur() {
        // On Hard 20 (10 + K) vs Dealer 6, basic strategy ALWAYS stands (2 cards).
        // With randomPlayProbability = 1.0, DummyBot should sometimes Hit, Double, or Split.
        boolean deviatedFromStand = false;
        Random seeded = new Random(42L);

        for (int trial = 0; trial < 25; trial++) {
            DummyBot dummyBot = new DummyBot(1, seeded, 1.0);
            Hand hand = new Hand(new Card('H', "10"), new Card('D', "K"), 50);
            dummyBot.addHand(hand);
            dealer.hand = new Hand(new Card('S', "6"), new Card('C', "10"), 0);

            dealer.deck.getDeck().clear();
            for (int c = 0; c < 10; c++) {
                dealer.deck.getDeck().add(new Card('C', "2"));
            }

            dummyBot.play(dealer);

            if (dummyBot.getHands().size() > 1 || dummyBot.getHands().getFirst().getHand().size() > 2) {
                deviatedFromStand = true;
                break;
            }
        }

        assertTrue(deviatedFromStand, "DummyBot should deviate from basic strategy pseudo-randomly");
    }

    @Test
    void testTakeInsuranceIgnoresTrueCount() {
        DummyBot basicDummy = new DummyBot(1, new Random(99L), 0.0);
        assertFalse(basicDummy.takeInsurance(10), "DummyBot with 0 random probability should not take insurance even at TC=10");

        DummyBot countNegBot = new DummyBot(1, new Random(777L), 0.5);
        DummyBot countPosBot = new DummyBot(2, new Random(777L), 0.5);
        for (int i = 0; i < 20; i++) {
            assertEquals(countNegBot.takeInsurance(-4), countPosBot.takeInsurance(8),
                    "Insurance decision must not depend on trueCount");
        }
    }

    @Test
    void testPlaysAlongsideCountingBotsInFullGameWithoutExcludingCountingWinnings() {
        ArrayList<BlackjackBot> tablePlayers = new ArrayList<>();
        BlackjackBot counter = new BlackjackBot(1);
        DummyBot dummy1 = new DummyBot(1);
        DummyBot dummy2 = new DummyBot(2);
        tablePlayers.add(counter);
        tablePlayers.add(dummy1);
        tablePlayers.add(dummy2);

        GameConfig simConfig = new GameConfig(1, 2, 15, 2, 1, false, false, true);
        Game game = new Game(0, tablePlayers, simConfig);

        assertDoesNotThrow(game::runSimulation);
        assertEquals(counter.getWinnings(), game.getWinnings(),
                "Game totalWinnings should only reflect card-counting bots (botId >= 0), not DummyBots");
    }
}
