package com.blackjack.model;

import java.util.List;
import java.util.Objects;

/**
 * Immutable representation of a single playing card with a suit and rank.
 * <p>
 * Aces are assigned a base rank value of {@code 1}; when evaluating a hand,
 * {@link Hand} promotes one Ace by {@code +10} when the total does not exceed {@code 21}.
 */
public final class Card {
    private static final char[] SUITS = {'C', 'D', 'S', 'H'};
    private static final String[] RANKS = {"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"};

    /** Pre-allocated immutable flyweight instances of all 52 standard playing cards. */
    private static final Card[] STANDARD_DECK = buildStandardDeck();

    private static Card[] buildStandardDeck() {
        Card[] cards = new Card[52];
        int idx = 0;
        for (char s : SUITS) {
            for (String r : RANKS) {
                cards[idx++] = new Card(s, r);
            }
        }
        return cards;
    }

    /**
     * Appends all 52 immutable standard flyweight cards into {@code target} without exposing the internal array.
     */
    static void copyStandardDeckInto(List<Card> target) {
        for (Card c : STANDARD_DECK) {
            target.add(c);
        }
    }

    private final char suit;
    private final String rank;
    private final int rankValue;

    /**
     * Returns the compact string representation of this card (e.g., {@code "AS"} or {@code "10H"}).
     *
     * @return the rank concatenated with the suit
     */
    @Override
    public String toString() {
        return rank + suit;
    }

    /**
     * Compares this card to another object for equality based on both suit and rank.
     *
     * @param o the object to compare with
     * @return {@code true} if {@code o} is a {@link Card} with the same suit and rank
     */
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Card card)) return false;
        return suit == card.suit && Objects.equals(rank, card.rank);
    }

    /**
     * Computes a hash code consistent with {@link #equals(Object)}.
     *
     * @return hash code derived from suit and rank
     */
    @Override
    public int hashCode() {
        return Objects.hash(suit, rank);
    }

    /**
     * Creates a new playing card with the given suit and rank.
     *
     * @param suit single-character suit identifier
     * @param rank card rank string
     */
    public Card(char suit, String rank) {
        this.suit = suit;
        this.rank = rank;
        this.rankValue = computeRankValue(rank);
    }

    private static int computeRankValue(String rank) {
        if (rank == null) {
            return -1;
        }
        return switch (rank) {
            case "10", "J", "Q", "K" -> 10;
            case "2" -> 2;
            case "3" -> 3;
            case "4" -> 4;
            case "5" -> 5;
            case "6" -> 6;
            case "7" -> 7;
            case "8" -> 8;
            case "9" -> 9;
            case "A" -> 1;
            default -> 0;
        };
    }

    /**
     * Returns the precomputed Blackjack point value of this card's rank.
     * Ten-value cards ({@code "10"}, {@code "J"}, {@code "Q"}, {@code "K"}) return {@code 10},
     * Aces ({@code "A"}) return {@code 1}, numeric cards return their face value, and
     * unrecognized ranks return {@code 0}.
     *
     * @return Blackjack rank value ({@code 1}–{@code 10}, or {@code 0} if unknown)
     */
    public int getRank() {
        if (this.rankValue < 0) {
            throw new NullPointerException("Card rank is null");
        }
        return this.rankValue;
    }

    /**
     * Returns the face rank label string (e.g., {@code "A"}, {@code "10"}, {@code "K"}).
     *
     * @return rank label string
     */
    public String getRankLabel() {
        return rank;
    }

    /**
     * Returns the suit character of this card.
     *
     * @return the suit character
     */
    public char getSuit() {
        return suit;
    }
}
