package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.*;

public class PlayerTest {

    private Scanner originalInp;
    private PrintStream originalOut;
    private ByteArrayOutputStream capturedOut;
    private Dealer dealer;

    @BeforeEach
    void setUp() {
        originalInp = Player.inp;
        originalOut = System.out;
        capturedOut = new ByteArrayOutputStream();
        System.setOut(new PrintStream(capturedOut, true, StandardCharsets.UTF_8));

        GameConfig config = new GameConfig(0, 0, 10, 1, 1, false, false, false);
        dealer = new Dealer(new ArrayList<>(), config);
    }

    @AfterEach
    void tearDown() {
        Player.inp = originalInp;
        System.setOut(originalOut);
    }

    private void provideInput(String data) {
        Player.inp = new Scanner(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
    }

    private void stackDeckInDrawOrder(Card... cards) {
        dealer.deck.getDeck().clear();
        for (int i = cards.length - 1; i >= 0; i--) {
            dealer.deck.getDeck().add(cards[i]);
        }
    }

    @Test
    void testConstructorGettersSettersFinishRoundAndToString() {
        Player player = new Player("Alice");

        assertEquals("Alice", player.getName());
        assertEquals(0.0, player.getWinnings(), 1e-9);
        assertEquals(0, player.getBet());
        assertTrue(player.getHands().isEmpty());

        player.setBet(75);
        assertEquals(75, player.getBet());

        Hand hand = new Hand(new Card('S', "10"), new Card('H', "9"), 75);
        player.addHand(hand);
        assertEquals(1, player.getHands().size());
        assertEquals("Player{name='Alice', winnings=0.0, hand=[Hand{hand=[10S, 9H]}Bet:75]}", player.toString());

        player.finishRound();
        assertTrue(player.getHands().isEmpty(), "finishRound() should clear all player hands");
    }

    @Test
    void testEnterBetAndTakeInsuranceReadFromScanner() {
        Player player = new Player("Bob");
        provideInput("250\ny\nY\nn\nno\n");

        assertEquals(250, player.enterBet(3));
        assertTrue(player.takeInsurance(0), "Lowercase 'y' should accept insurance");
        assertTrue(player.takeInsurance(-2), "Uppercase 'Y' should accept insurance");
        assertFalse(player.takeInsurance(5), "'n' should decline insurance");
        assertFalse(player.takeInsurance(5), "Non-'y' token should decline insurance");
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Would you like Insurance? y/n"));
    }

    @Test
    void testHasBlackjackDistinguishesNaturalFromMultiCardAndSplit21() {
        Player player = new Player("Charlie");

        Hand naturalBj = new Hand(new Card('S', "A"), new Card('H', "K"), 100);
        assertTrue(player.hasBlackjack(naturalBj), "2-card unsplit 21 is a natural Blackjack");

        Hand twenty = new Hand(new Card('S', "10"), new Card('H', "Q"), 100);
        assertFalse(player.hasBlackjack(twenty), "2-card 20 is not Blackjack");

        Hand threeCard21 = new Hand(new Card('S', "7"), new Card('H', "7"), 100);
        threeCard21.hit(new Card('D', "7"));
        assertEquals(21, threeCard21.getScore());
        assertFalse(player.hasBlackjack(threeCard21), "3-card 21 is not a natural Blackjack");

        Hand split21 = new Hand(new Card('S', "A"), new Card('D', "Q"), 100);
        split21.setFromSplit(true);
        assertEquals(21, split21.getScore());
        assertFalse(player.hasBlackjack(split21), "2-card 21 after split is not a natural Blackjack");
    }

    @Test
    void testSplitHandlesNullCardsAndMarksSplitFlags() {
        Player player = new Player("Dana");
        Hand pairEights = new Hand(new Card('H', "8"), new Card('D', "8"), 50);
        player.addHand(pairEights);

        // Null drawn cards must safely no-op
        player.split(pairEights, null, new Card('C', "2"));
        assertEquals(1, player.getHands().size());
        assertFalse(pairEights.isFromSplit());

        player.split(pairEights, new Card('C', "2"), null);
        assertEquals(1, player.getHands().size());
        assertFalse(pairEights.isFromSplit());

        // Valid non-Ace split
        player.split(pairEights, new Card('S', "10"), new Card('C', "3"));
        assertEquals(2, player.getHands().size());
        assertEquals(11, player.getHands().get(0).getScore());
        assertEquals(18, player.getHands().get(1).getScore());
        assertTrue(player.getHands().get(0).isFromSplit());
        assertTrue(player.getHands().get(1).isFromSplit());
        assertFalse(player.getHands().get(0).isSplitAces());
        assertFalse(player.getHands().get(1).isSplitAces());

        // Null primary card edge case in split()
        Hand missingFirst = new Hand(null, new Card('H', "A"), 25);
        player.finishRound();
        player.addHand(missingFirst);
        player.split(missingFirst, new Card('C', "5"), new Card('D', "6"));
        assertEquals(2, player.getHands().size());
        assertFalse(missingFirst.isSplitAces());
    }

    @Test
    void testPlayNaturalBlackjackReturnsImmediatelyWithoutModifyingWinningsOrDrawing() {
        Player player = new Player("Eve");
        player.addHand(new Hand(new Card('S', "A"), new Card('H', "K"), 100));
        provideInput(""); // Must not prompt for input on natural Blackjack

        int initialDeckSize = dealer.deck.getDeck().size();
        player.play(dealer);

        assertEquals(0.0, player.getWinnings(), 1e-9, "play() must not pre-pay Blackjack winnings");
        assertEquals(initialDeckSize, dealer.deck.getDeck().size(), "No cards should be drawn");
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("BlackJack! Hand wins!"));
    }

    @Test
    void testPlayEmptyHandsNoOps() {
        Player player = new Player("Empty");
        provideInput("");
        assertDoesNotThrow(() -> player.play(dealer));
    }

    @Test
    void testPlayStandStickAndHitUpdateScoreAndDealerRunningCount() {
        // 1. "STAND" (case-insensitive)
        Player standPlayer = new Player("Frank");
        standPlayer.addHand(new Hand(new Card('S', "10"), new Card('H', "6"), 50));
        provideInput("STAND\n");
        dealer.runningCount = 0;
        standPlayer.play(dealer);
        assertEquals(16, standPlayer.getHands().getFirst().getScore());
        assertEquals(0, dealer.runningCount);

        // 2. "hit" (low card +1) followed by "Stick"
        Player hitStickPlayer = new Player("Grace");
        hitStickPlayer.addHand(new Hand(new Card('S', "8"), new Card('H', "4"), 50)); // 12
        stackDeckInDrawOrder(new Card('D', "5")); // +1 Hi-Lo count -> score 17
        dealer.runningCount = 0;
        provideInput("hit\nStick\n");

        hitStickPlayer.play(dealer);
        assertEquals(17, hitStickPlayer.getHands().getFirst().getScore());
        assertEquals(3, hitStickPlayer.getHands().getFirst().getHand().size());
        assertEquals(1, dealer.runningCount, "Player hit via dealer.takeCard() must update runningCount");

        // 3. "hit" to 21 exits loop automatically without requiring another move
        Player hitTo21Player = new Player("Hank");
        hitTo21Player.addHand(new Hand(new Card('S', "10"), new Card('H', "5"), 50)); // 15
        stackDeckInDrawOrder(new Card('C', "6")); // 15 + 6 = 21
        provideInput("hit\n"); // No subsequent "stand" needed
        hitTo21Player.play(dealer);
        assertEquals(21, hitTo21Player.getHands().getFirst().getScore());

        // 4. "hit" to bust (> 21) exits loop automatically without requiring another move
        Player bustPlayer = new Player("HankBust");
        bustPlayer.addHand(new Hand(new Card('S', "10"), new Card('H', "5"), 50)); // 15
        stackDeckInDrawOrder(new Card('C', "10")); // 15 + 10 = 25
        provideInput("hit\n");
        bustPlayer.play(dealer);
        assertEquals(25, bustPlayer.getHands().getFirst().getScore());

        // 5. Starting play() with a non-blackjack 21 (3-card 21) skips while loop without prompting
        Player already21Player = new Player("Already21");
        Hand threeCard21 = new Hand(new Card('S', "7"), new Card('H', "7"), 50);
        threeCard21.hit(new Card('D', "7"));
        already21Player.addHand(threeCard21);
        provideInput(""); // Must not prompt for move when score >= 21
        already21Player.play(dealer);
        assertEquals(21, already21Player.getHands().getFirst().getScore());
    }

    @Test
    void testPlayDoubleAllowedOnTwoCardUnsplitHandAndRejectedOnThreeCardOrSplitHand() {
        // Allowed on 2-card unsplit hand: doubles bet, draws 1 card, and ends turn immediately
        Player doubler = new Player("Ivy");
        doubler.addHand(new Hand(new Card('S', "6"), new Card('H', "5"), 50)); // 11
        stackDeckInDrawOrder(new Card('D', "4"), new Card('C', "5"));
        dealer.runningCount = 0;
        provideInput("double\n"); // Loop must break after 1 card even though 11 + 4 = 15 < 21

        doubler.play(dealer);
        Hand doubledHand = doubler.getHands().getFirst();
        assertEquals(100, doubledHand.getBet(), "Bet must double from 50 to 100");
        assertEquals(15, doubledHand.getScore(), "Should draw exactly one card (4) and stop");
        assertEquals(1, dealer.runningCount);

        // Rejected on 3-card hand (after a hit), then stands
        Player threeCardPlayer = new Player("Jack");
        Hand threeCardHand = new Hand(new Card('S', "4"), new Card('H', "3"), 50);
        threeCardHand.hit(new Card('D', "4")); // 3-card 11
        threeCardPlayer.addHand(threeCardHand);
        capturedOut.reset();
        provideInput("double\nstand\n");

        threeCardPlayer.play(dealer);
        assertEquals(50, threeCardHand.getBet(), "3-card hand must not be allowed to double");
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));

        // Rejected on 2-card post-split hand (NDAS), then stands
        Player splitHandPlayer = new Player("Kate");
        Hand postSplitEleven = new Hand(new Card('S', "8"), new Card('H', "3"), 50);
        postSplitEleven.setFromSplit(true);
        splitHandPlayer.addHand(postSplitEleven);
        capturedOut.reset();
        provideInput("double\nstand\n");

        splitHandPlayer.play(dealer);
        assertEquals(50, postSplitEleven.getBet(), "Post-split hand must not be allowed to double");
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));
    }

    @Test
    void testPlaySplitEqualRankPairSplitAcesOneCardRuleAndInvalidMoveRetry() {
        // 1. Equal-rank pair ("10" and "K" both have getRank() == 10) splits and plays both hands
        Player splitter = new Player("Leo");
        splitter.addHand(new Hand(new Card('H', "10"), new Card('D', "K"), 60));
        // 1st takeCard -> newHand (KD + 8S = 18), 2nd takeCard -> first hand replacement hole (10H + 7C = 17)
        stackDeckInDrawOrder(new Card('S', "8"), new Card('C', "7"));
        provideInput("invalidmove\nsplit\nstand\nstick\n");

        splitter.play(dealer);
        assertEquals(2, splitter.getHands().size());
        assertEquals(17, splitter.getHands().get(0).getScore());
        assertEquals(18, splitter.getHands().get(1).getScore());
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));

        // 2. Unequal-rank pair cannot split; insufficient deck (<2 cards) cannot split
        Player invalidSplitPlayer = new Player("Mia");
        invalidSplitPlayer.addHand(new Hand(new Card('H', "8"), new Card('D', "9"), 40));
        capturedOut.reset();
        provideInput("split\nstand\n");
        invalidSplitPlayer.play(dealer);
        assertEquals(1, invalidSplitPlayer.getHands().size());
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));

        Player lowDeckSplitPlayer = new Player("Noah");
        lowDeckSplitPlayer.addHand(new Hand(new Card('H', "8"), new Card('D', "8"), 40));
        stackDeckInDrawOrder(new Card('S', "5")); // Only 1 card in deck (< 2 required for split)
        capturedOut.reset();
        provideInput("split\nstand\n");
        lowDeckSplitPlayer.play(dealer);
        assertEquals(1, lowDeckSplitPlayer.getHands().size(), "Must reject split when deck has fewer than 2 cards");

        // 3. Split Aces receive 1 card each and exit immediately without further prompts
        Player aceSplitter = new Player("Olivia");
        aceSplitter.addHand(new Hand(new Card('H', "A"), new Card('D', "A"), 100));
        stackDeckInDrawOrder(new Card('S', "2"), new Card('C', "3"));
        provideInput("split\n"); // No extra stand inputs — split Aces must auto-complete!

        aceSplitter.play(dealer);
        assertEquals(2, aceSplitter.getHands().size());
        assertTrue(aceSplitter.getHands().get(0).isSplitAces());
        assertTrue(aceSplitter.getHands().get(1).isSplitAces());
        assertEquals(14, aceSplitter.getHands().get(0).getScore(), "AH + 3C = Soft 14, 1 card only");
        assertEquals(13, aceSplitter.getHands().get(1).getScore(), "AD + 2S = Soft 13, 1 card only");

        // 4. Guard branches on "split": null card, null hole, and 3-card hand must reject split
        Player nullCardPlayer = new Player("NullCard");
        nullCardPlayer.addHand(new Hand(null, new Card('D', "8"), 40));
        stackDeckInDrawOrder(new Card('S', "2"), new Card('C', "3"));
        capturedOut.reset();
        provideInput("split\nstand\n");
        nullCardPlayer.play(dealer);
        assertEquals(1, nullCardPlayer.getHands().size());
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));

        Player nullHolePlayer = new Player("NullHole");
        nullHolePlayer.addHand(new Hand(new Card('H', "8"), null, 40));
        stackDeckInDrawOrder(new Card('S', "2"), new Card('C', "3"));
        capturedOut.reset();
        provideInput("split\nstand\n");
        nullHolePlayer.play(dealer);
        assertEquals(1, nullHolePlayer.getHands().size());
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));

        Player threeCardPairPlayer = new Player("ThreeCardPair");
        Hand threeCardPair = new Hand(new Card('H', "5"), new Card('D', "5"), 40);
        threeCardPair.hit(new Card('C', "2")); // 3-card hand whose first two cards are an equal-rank pair
        threeCardPairPlayer.addHand(threeCardPair);
        stackDeckInDrawOrder(new Card('S', "4"), new Card('C', "6"));
        capturedOut.reset();
        provideInput("split\nstand\n");
        threeCardPairPlayer.play(dealer);
        assertEquals(1, threeCardPairPlayer.getHands().size(), "Must reject split on a 3-card hand");
        assertTrue(capturedOut.toString(StandardCharsets.UTF_8).contains("Please enter a valid move!"));
    }

    @Test
    void testPlayEmptyDeckNullCardSafetyOnHitAndDouble() {
        // Empty deck on "hit" breaks out cleanly without NPE or infinite loop
        Player hitEmptyPlayer = new Player("Paul");
        hitEmptyPlayer.addHand(new Hand(new Card('S', "5"), new Card('H', "4"), 50));
        dealer.deck.getDeck().clear();
        provideInput("hit\n");

        assertDoesNotThrow(() -> hitEmptyPlayer.play(dealer));
        assertEquals(9, hitEmptyPlayer.getHands().getFirst().getScore());

        // Empty deck on "double" breaks out cleanly without doubling bet
        Player doubleEmptyPlayer = new Player("Quinn");
        doubleEmptyPlayer.addHand(new Hand(new Card('S', "6"), new Card('H', "5"), 50));
        dealer.deck.getDeck().clear();
        provideInput("double\n");

        assertDoesNotThrow(() -> doubleEmptyPlayer.play(dealer));
        assertEquals(50, doubleEmptyPlayer.getHands().getFirst().getBet(),
                "Bet must not double if empty deck prevents drawing the double-down card");
        assertEquals(11, doubleEmptyPlayer.getHands().getFirst().getScore());
    }
}
