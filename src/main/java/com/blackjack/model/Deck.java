package com.blackjack.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Represents a multi-deck Blackjack shoe containing {@code shoeSize * 52} shuffled {@link Card}s.
 * Populates shoes from the immutable 52-card flyweight pool in {@link Card} to avoid per-shoe
 * card allocation overhead while keeping the internal card list strongly encapsulated.
 */
public final class Deck {
    private final ArrayList<Card> deck;
    private final List<Card> unmodifiableView;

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

    /**
     * Returns {@code true} if no cards remain in the shoe.
     *
     * @return {@code true} when empty
     */
    public boolean isEmpty() {
        return deck.isEmpty();
    }

    void shuffle() {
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
        this.unmodifiableView = Collections.unmodifiableList(this.deck);
        populateAndShuffle(shoeSize, random);
    }

    private Deck(List<Card> initialCards) {
        this.deck = new ArrayList<>(initialCards.size());
        this.unmodifiableView = Collections.unmodifiableList(this.deck);
        for (Card c : initialCards) {
            this.deck.add(Objects.requireNonNull(c, "Deck cards must not contain null"));
        }
    }

    /**
     * Creates a shoe initialized with a defensive copy of {@code cards} (without shuffling).
     * Cards are drawn in LIFO order from the end of the list.
     *
     * @param cards non-null list of non-null cards
     * @return new {@link Deck} containing a copy of {@code cards}
     */
    public static Deck ofCards(List<Card> cards) {
        Objects.requireNonNull(cards, "cards must not be null");
        return new Deck(cards);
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

    /**
     * Replaces the remaining cards in this shoe with a defensive copy of {@code cards}
     * (rejecting {@code null} lists or {@code null} elements).
     *
     * @param cards replacement cards (drawn LIFO from the end of the list)
     */
    public void resetWithCards(List<Card> cards) {
        Objects.requireNonNull(cards, "cards must not be null");
        ArrayList<Card> validated = new ArrayList<>(cards.size());
        for (Card c : cards) {
            validated.add(Objects.requireNonNull(c, "Deck cards must not contain null"));
        }
        this.deck.clear();
        this.deck.addAll(validated);
    }

    private void populateAndShuffle(int shoeSize, RandomGenerator random) {
        for (int i = 0; i < shoeSize; i++) {
            Card.copyStandardDeckInto(deck);
        }
        shuffle(random);
    }

    /**
     * Returns an unmodifiable view of the remaining cards in the shoe.
     *
     * @return unmodifiable list of remaining {@link Card}s
     */
    public List<Card> getDeck() {
        return unmodifiableView;
    }
}
