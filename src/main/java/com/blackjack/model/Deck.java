package com.blackjack.model;

import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Represents a multi-deck Blackjack shoe containing {@code shoeSize * 52} shuffled {@link Card}s.
 * Populates shoes from the immutable 52-card flyweight pool in {@link Card#STANDARD_DECK}
 * to avoid per-shoe card allocation overhead.
 */
public class Deck {
    final ArrayList<Card> deck;

    /**
     * Returns the string representation of all remaining cards in the shoe.
     *
     * @return string representation of the underlying card list
     */
    @Override
    public String toString() {
        return deck.toString();
    }

    /**
     * Draws and removes the next card from the top (end) of the shoe.
     *
     * @return the drawn {@link Card}, or {@code null} if the shoe is empty
     */
    public Card takeCard() {
        int size = deck.size();
        if (size == 0) return null;
        return deck.remove(size - 1);
    }

    /**
     * Returns the number of cards remaining in the shoe.
     *
     * @return remaining card count
     */
    public int size() {
        return deck.size();
    }

    private void shuffle() {
        shuffle(null);
    }

    private void shuffle(RandomGenerator random) {
        RandomGenerator rng = (random != null) ? random : ThreadLocalRandom.current();
        for (int i = deck.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            Card tmp = deck.get(i);
            deck.set(i, deck.get(j));
            deck.set(j, tmp);
        }
    }

    /**
     * Constructs and shuffles a shoe using {@link ThreadLocalRandom}.
     *
     * @param shoeSize number of standard 52-card decks in the shoe ({@code >= 0})
     */
    public Deck(int shoeSize) {
        this(shoeSize, null);
    }

    /**
     * Constructs and shuffles a shoe using the supplied {@link RandomGenerator} instance for deterministic runs.
     *
     * @param shoeSize number of standard 52-card decks in the shoe ({@code >= 0})
     * @param random   optional RNG for shuffling; falls back to {@link ThreadLocalRandom#current()} if {@code null}
     * @throws IllegalArgumentException if {@code shoeSize < 0}
     */
    public Deck(int shoeSize, RandomGenerator random) {
        if (shoeSize < 0) {
            throw new IllegalArgumentException("shoeSize must be >= 0");
        }
        this.deck = new ArrayList<>(shoeSize * 52);
        populateAndShuffle(shoeSize, random);
    }

    /**
     * Clears and refills this shoe in-place from the flyweight card pool and reshuffles,
     * avoiding object allocation in CSM or repeated-shoe loops.
     *
     * @param shoeSize number of standard 52-card decks in the shoe ({@code >= 0})
     * @param random   optional RNG for shuffling
     */
    public void reset(int shoeSize, RandomGenerator random) {
        if (shoeSize < 0) {
            throw new IllegalArgumentException("shoeSize must be >= 0");
        }
        this.deck.clear();
        this.deck.ensureCapacity(shoeSize * 52);
        populateAndShuffle(shoeSize, random);
    }

    private void populateAndShuffle(int shoeSize, RandomGenerator random) {
        Card[] standard = Card.STANDARD_DECK;
        for (int i = 0; i < shoeSize; i++) {
            for (int c = 0; c < 52; c++) {
                deck.add(standard[c]);
            }
        }
        shuffle(random);
    }

    /**
     * Returns the mutable backing list of remaining cards in the shoe.
     *
     * @return list of remaining {@link Card}s
     */
    public ArrayList<Card> getDeck() {
        return deck;
    }
}
