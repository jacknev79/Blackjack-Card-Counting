package com.blackjack.model;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class HandTest {

    @Test
    void testTwoCardHardTotals() {
        Hand five = new Hand(new Card('C', "2"), new Card('D', "3"), 25);
        assertEquals(5, five.getScore());
        assertFalse(five.isSoft());

        Hand seventeen = new Hand(new Card('H', "10"), new Card('S', "7"), 50);
        assertEquals(17, seventeen.getScore());
        assertFalse(seventeen.isSoft());

        Hand twenty = new Hand(new Card('D', "K"), new Card('C', "Q"), 100);
        assertEquals(20, twenty.getScore());
        assertFalse(twenty.isSoft());
    }

    @Test
    void testTwoCardSoftTotalsFromSoft12ToBlackjack() {
        // Pair of Aces = Soft 12
        Hand twoAces = new Hand(new Card('S', "A"), new Card('H', "A"), 50);
        assertEquals(12, twoAces.getScore(), "A + A must score as Soft 12");
        assertTrue(twoAces.isSoft(), "A + A must be soft");

        // A + 2..9 = Soft 13..20
        for (int n = 2; n <= 9; n++) {
            Hand aceFirst = new Hand(new Card('S', "A"), new Card('H', String.valueOf(n)), 25);
            assertEquals(11 + n, aceFirst.getScore(), "A + " + n + " should equal " + (11 + n));
            assertTrue(aceFirst.isSoft(), "A + " + n + " should be soft");

            Hand aceSecond = new Hand(new Card('D', String.valueOf(n)), new Card('C', "A"), 25);
            assertEquals(11 + n, aceSecond.getScore(), n + " + A should equal " + (11 + n));
            assertTrue(aceSecond.isSoft(), n + " + A should be soft");
        }

        // A + 10/J/Q/K = Soft 21 (Blackjack)
        for (String tenRank : new String[]{"10", "J", "Q", "K"}) {
            Hand bj = new Hand(new Card('S', "A"), new Card('D', tenRank), 100);
            assertEquals(21, bj.getScore());
            assertTrue(bj.isSoft());
        }
    }

    @Test
    void testConstructorNullCardTolerance() {
        Hand onlyFirst = new Hand(new Card('H', "A"), null, 40);
        assertEquals(1, onlyFirst.getHand().size());
        assertEquals(11, onlyFirst.getScore());
        assertTrue(onlyFirst.isSoft());
        assertEquals(new Card('H', "A"), onlyFirst.getCard());
        assertNull(onlyFirst.getHole());

        Hand onlyHole = new Hand(null, new Card('C', "9"), 40);
        assertEquals(1, onlyHole.getHand().size());
        assertEquals(9, onlyHole.getScore());
        assertFalse(onlyHole.isSoft());
        assertNull(onlyHole.getCard());
        assertEquals(new Card('C', "9"), onlyHole.getHole());

        Hand bothNull = new Hand(null, null, 10);
        assertTrue(bothNull.getHand().isEmpty());
        assertEquals(0, bothNull.getScore());
        assertFalse(bothNull.isSoft());
    }

    @Test
    void testHitNullCardIsNoOpAndHandViewIsUnmodifiable() {
        Hand hand = new Hand(new Card('S', "6"), new Card('H', "5"), 50);
        hand.hit(null);
        assertEquals(2, hand.getHand().size());
        assertEquals(11, hand.getScore());

        assertThrows(UnsupportedOperationException.class, () -> hand.getHand().add(new Card('D', "A")),
                "getHand() must return an unmodifiable view to protect cached score invariants");
        assertThrows(UnsupportedOperationException.class, () -> hand.getHand().clear());
        assertThrows(IllegalArgumentException.class, () -> new Hand(null, null, -1),
                "Negative bet must be rejected");

        hand.hit(new Card('D', "A"));
        assertEquals(12, hand.getScore());
        assertFalse(hand.isSoft());
    }

    @Test
    void testThreeCardSoft21WhenHardSumEqualsEleven() {
        // 5 + 5 + A -> hard sum 11 with Ace -> Soft 21
        Hand fiveFiveAce = new Hand(new Card('S', "5"), new Card('H', "5"), 100);
        assertFalse(fiveFiveAce.isSoft());
        fiveFiveAce.hit(new Card('D', "A"));
        assertEquals(21, fiveFiveAce.getScore(), "5 + 5 + A must score as 21");
        assertTrue(fiveFiveAce.isSoft(), "5 + 5 + A must be soft");

        // A + 4 + 6 -> hard sum 11 with Ace -> Soft 21
        Hand aceFourSix = new Hand(new Card('C', "A"), new Card('D', "4"), 100);
        assertEquals(15, aceFourSix.getScore());
        assertTrue(aceFourSix.isSoft());
        aceFourSix.hit(new Card('H', "6"));
        assertEquals(21, aceFourSix.getScore(), "A + 4 + 6 must score as 21");
        assertTrue(aceFourSix.isSoft(), "A + 4 + 6 must be soft");
    }

    @Test
    void testSoftToHardTransitionAndMultipleAces() {
        // A + 6 (Soft 17) + 10 -> Hard 17
        Hand softToHard17 = new Hand(new Card('H', "A"), new Card('S', "6"), 50);
        assertEquals(17, softToHard17.getScore());
        assertTrue(softToHard17.isSoft());

        softToHard17.hit(new Card('D', "10"));
        assertEquals(17, softToHard17.getScore(), "A + 6 + 10 must transition to Hard 17");
        assertFalse(softToHard17.isSoft(), "A + 6 + 10 must not be soft");

        // Soft-to-hard exact boundary: hardSum == 12 with Ace -> Hard 12 (not soft)
        Hand exactTwelveBoundary = new Hand(new Card('H', "A"), new Card('S', "6"), 50);
        exactTwelveBoundary.hit(new Card('D', "5"));
        assertEquals(12, exactTwelveBoundary.getScore(), "A + 6 + 5 must transition to Hard 12");
        assertFalse(exactTwelveBoundary.isSoft(), "Hard sum 12 with Ace must not be soft");

        // Busting after hard transition: 17 + 8 = 25
        softToHard17.hit(new Card('C', "8"));
        assertEquals(25, softToHard17.getScore());
        assertFalse(softToHard17.isSoft(), "Bust hand with Ace must not be soft");

        // Multiple Aces: A + A = Soft 12 -> + 9 = Soft 21 -> + 10 = Hard 21
        Hand multiAce = new Hand(new Card('S', "A"), new Card('D', "A"), 75);
        assertEquals(12, multiAce.getScore());
        assertTrue(multiAce.isSoft());

        multiAce.hit(new Card('H', "9"));
        assertEquals(21, multiAce.getScore(), "A + A + 9 must score as Soft 21");
        assertTrue(multiAce.isSoft(), "A + A + 9 has hard sum 11 so one Ace still counts as 11");

        multiAce.hit(new Card('C', "10"));
        assertEquals(21, multiAce.getScore(), "A + A + 9 + 10 must score as Hard 21");
        assertFalse(multiAce.isSoft(), "A + A + 9 + 10 has hard sum 21 so all Aces count as 1");
    }

    @Test
    void testReplaceHoleCardUpdatesHoleListAndScore() {
        Card first = new Card('S', "8");
        Card oldHole = new Card('D', "8");
        Card newHole = new Card('H', "A");

        Hand hand = new Hand(first, oldHole, 100);
        hand.hit(new Card('C', "2")); // 3 cards before replaceHoleCard
        assertEquals(18, hand.getScore());

        hand.replaceHoleCard(newHole);
        assertEquals(first, hand.getCard(), "Primary card should remain unchanged");
        assertEquals(newHole, hand.getHole(), "Hole card should be updated to newCard");
        assertEquals(2, hand.getHand().size(), "replaceHoleCard should reset hand to [card, newHole]");
        assertEquals(19, hand.getScore(), "8 + A should recalculate to Soft 19");
        assertTrue(hand.isSoft());

        // Replacing hole card with null
        hand.replaceHoleCard(null);
        assertNull(hand.getHole());
        assertEquals(1, hand.getHand().size());
        assertEquals(8, hand.getScore());
        assertFalse(hand.isSoft());

        // Replacing hole card when initial card was null
        Hand nullFirstHand = new Hand(null, oldHole, 50);
        nullFirstHand.replaceHoleCard(new Card('C', "K"));
        assertNull(nullFirstHand.getCard());
        assertEquals(new Card('C', "K"), nullFirstHand.getHole());
        assertEquals(1, nullFirstHand.getHand().size());
        assertEquals(10, nullFirstHand.getScore());

        // Replacing hole card with null when initial card is also null
        nullFirstHand.replaceHoleCard(null);
        assertNull(nullFirstHand.getHole());
        assertTrue(nullFirstHand.getHand().isEmpty());
        assertEquals(0, nullFirstHand.getScore());
        assertFalse(nullFirstHand.isSoft());
    }

    @Test
    void testSplitFlagsGettersAndToString() {
        Card c1 = new Card('H', "A");
        Card c2 = new Card('D', "K");
        Hand hand = new Hand(c1, c2, 150);

        assertFalse(hand.isFromSplit(), "fromSplit should default to false");
        assertFalse(hand.isSplitAces(), "splitAces should default to false");
        assertEquals(c1, hand.getCard());
        assertEquals(c2, hand.getHole());
        assertEquals(150, hand.getBet());

        hand.setFromSplit(true);
        hand.setSplitAces(true);
        assertTrue(hand.isFromSplit());
        assertTrue(hand.isSplitAces());

        hand.setFromSplit(false);
        hand.setSplitAces(false);
        assertFalse(hand.isFromSplit());
        assertFalse(hand.isSplitAces());

        assertEquals("Hand{hand=[AH, KD]}Bet:150", hand.toString());
    }
}
