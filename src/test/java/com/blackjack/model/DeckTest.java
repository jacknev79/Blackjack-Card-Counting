package com.blackjack.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class DeckTest {

    private static final char[] EXPECTED_SUITS = {'C', 'D', 'S', 'H'};
    private static final String[] EXPECTED_RANKS = {
            "A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"
    };

    private void assertShoeComposition(int shoeSize) {
        Deck deck = new Deck(shoeSize);
        List<Card> cards = deck.getDeck();

        assertEquals(52 * shoeSize, cards.size(),
                "Shoe size " + shoeSize + " should contain " + (52 * shoeSize) + " cards");

        Map<Character, Integer> suitCounts = new HashMap<>();
        Map<String, Integer> rankCounts = new HashMap<>();
        Map<Card, Integer> cardCounts = new HashMap<>();

        for (Card c : cards) {
            assertNotNull(c);
            suitCounts.merge(c.getSuit(), 1, Integer::sum);
            rankCounts.merge(c.getRankLabel(), 1, Integer::sum);
            cardCounts.merge(c, 1, Integer::sum);
        }

        if (shoeSize == 0) {
            assertTrue(cards.isEmpty());
            return;
        }

        assertEquals(4, suitCounts.size(), "Exactly 4 distinct suits should exist");
        for (char suit : EXPECTED_SUITS) {
            assertEquals(13 * shoeSize, suitCounts.getOrDefault(suit, 0),
                    "Suit " + suit + " should appear " + (13 * shoeSize) + " times");
        }

        assertEquals(13, rankCounts.size(), "Exactly 13 distinct ranks should exist");
        for (String rank : EXPECTED_RANKS) {
            assertEquals(4 * shoeSize, rankCounts.getOrDefault(rank, 0),
                    "Rank " + rank + " should appear " + (4 * shoeSize) + " times");
        }

        assertEquals(52, cardCounts.size(), "Exactly 52 unique (suit, rank) combinations should exist");
        for (char suit : EXPECTED_SUITS) {
            for (String rank : EXPECTED_RANKS) {
                Card expected = new Card(suit, rank);
                assertEquals(shoeSize, cardCounts.getOrDefault(expected, 0),
                        "Card " + expected + " should appear " + shoeSize + " times");
            }
        }
    }

    @Test
    void testShoeSizesZeroOneTwoAndSixDecks() {
        assertShoeComposition(0);
        assertShoeComposition(1);
        assertShoeComposition(2);
        assertShoeComposition(6);
    }

    @Test
    void testTakeCardFollowsLifoOrderAndReturnsNullWhenEmpty() {
        Deck deck = new Deck(1);
        List<Card> snapshot = new ArrayList<>(deck.getDeck());
        assertEquals(52, snapshot.size());

        for (int i = snapshot.size() - 1; i >= 0; i--) {
            Card drawn = deck.takeCard();
            assertEquals(snapshot.get(i), drawn, "takeCard() must remove and return the last card (LIFO)");
            assertEquals(i, deck.size(), "Deck size should decrement by 1 after each draw");
        }

        assertTrue(deck.isEmpty());
        assertNull(deck.takeCard(), "takeCard() on an empty deck must return null");
        assertNull(deck.takeCard(), "Repeated takeCard() calls on an empty deck must remain null");
    }

    @Test
    void testCustomStackedDeckTakeCardOrder() {
        Card first = new Card('C', "2");
        Card second = new Card('H', "A");
        Deck deck = Deck.ofCards(List.of(first, second));

        assertEquals(second, deck.takeCard());
        assertEquals(first, deck.takeCard());
        assertNull(deck.takeCard());
    }

    @Test
    void testShuffleProducesNonSortedOrderWhilePreservingCards() {
        List<Card> canonicalOrder = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            for (char suit : EXPECTED_SUITS) {
                for (String rank : EXPECTED_RANKS) {
                    canonicalOrder.add(new Card(suit, rank));
                }
            }
        }

        Deck sixDeckShoe = new Deck(6);
        assertNotEquals(canonicalOrder, sixDeckShoe.getDeck(),
                "Newly constructed 6-deck shoe should be shuffled out of canonical creation order");

        // Package-private shuffle() tested directly without reflection
        List<Card> ordered52 = canonicalOrder.subList(0, 52);
        Deck singleDeck = Deck.ofCards(ordered52);
        singleDeck.shuffle();

        assertEquals(52, singleDeck.size());
        assertEquals(new HashSet<>(ordered52), new HashSet<>(singleDeck.getDeck()),
                "Shuffling must preserve all 52 unique cards");
        assertNotEquals(ordered52, singleDeck.getDeck(),
                "Shuffling 52 ordered cards should produce a non-sorted permutation");
    }

    @Test
    void testGetDeckIsUnmodifiableAndToString() {
        Deck emptyDeck = new Deck(0);
        assertNotNull(emptyDeck.getDeck());
        assertEquals("[]", emptyDeck.toString());
        assertThrows(UnsupportedOperationException.class, () -> emptyDeck.getDeck().add(new Card('S', "A")),
                "getDeck() must return an unmodifiable view");

        emptyDeck.resetWithCards(List.of(new Card('S', "A"), new Card('D', "10")));
        assertEquals("[AS, 10D]", emptyDeck.toString());
        assertThrows(UnsupportedOperationException.class, () -> emptyDeck.getDeck().clear(),
                "External callers must not be able to clear the shoe via getDeck()");

        Set<Card> uniqueCards = new HashSet<>(new Deck(1).getDeck());
        assertEquals(52, uniqueCards.size());
    }

    @Test
    void testSeededDeckProducesDeterministicShuffleOrder() {
        Deck d1 = new Deck(2, new Random(42L));
        Deck d2 = new Deck(2, new Random(42L));
        assertEquals(d1.getDeck(), d2.getDeck(), "Decks initialized with identical Random seeds must match exactly");
    }
}
