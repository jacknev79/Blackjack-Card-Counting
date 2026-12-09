package com.blackjack.model;

import java.util.ArrayList;

/**
 * Represents a single Blackjack hand, tracking its cards, wager, optimal score,
 * and split origin flags ({@code fromSplit} and {@code splitAces}).
 */
public class Hand {
    private final ArrayList<Card> hand = new ArrayList<>(4);
    private final Card card;
    private Card hole;
    private int bet;
    private int score;
    private int hardSum;
    private boolean hasAce;
    private boolean soft;
    private boolean fromSplit;
    private boolean splitAces;

    /**
     * Returns a string summary containing the cards and current bet of this hand.
     *
     * @return formatted hand description
     */
    @Override
    public String toString() {
        return "Hand{" +
                "hand=" + hand +
                '}' + "Bet:" + bet;
    }

    /**
     * Constructs a two-card Blackjack hand with the specified wager and calculates its initial score.
     *
     * @param card first dealt card (upcard for dealer)
     * @param hole second dealt card (hole card for dealer)
     * @param bet  initial wager placed on this hand
     */
    public Hand(Card card, Card hole, int bet) {
        this.card = card;
        this.hole = hole;
        this.bet = bet;
        this.fromSplit = false;
        this.splitAces = false;
        this.hardSum = 0;
        this.hasAce = false;
        if (card != null) {
            hand.add(card);
            addCardToScore(card);
        }
        if (hole != null) {
            hand.add(hole);
            addCardToScore(hole);
        }
        updateDerivedScore();
    }

    /**
     * Adds a drawn card to this hand and updates the cached score and softness in {@code O(1)}.
     *
     * @param card drawn card (ignored if {@code null})
     */
    public void hit(Card card) {
        if (card == null) return;
        hand.add(card);
        addCardToScore(card);
        updateDerivedScore();
    }

    private void addCardToScore(Card c) {
        int num = c.getRank();
        if (num == 1) {
            hasAce = true;
        }
        hardSum += num;
    }

    private void updateDerivedScore() {
        soft = hasAce && hardSum <= 11;
        score = soft ? hardSum + 10 : hardSum;
    }

    /**
     * Checks whether this hand is currently soft (contains an Ace valued at {@code 11}
     * without exceeding {@code 21}).
     *
     * @return {@code true} if the hand is soft
     */
    public boolean isSoft() {
        return soft;
    }

    /**
     * Returns the highest valid Blackjack score for this hand (or bust total if over {@code 21}).
     *
     * @return hand score
     */
    public int getScore() {
        return score;
    }

    /**
     * Returns the second (hole) card dealt to this hand.
     *
     * @return second {@link Card}
     */
    public Card getHole() {
        return hole;
    }

    /**
     * Replaces the hole card (used when splitting a pair) and recalculates the hand score.
     *
     * @param newCard replacement second card
     */
    public void replaceHoleCard(Card newCard) {
        this.hole = newCard;
        this.hand.clear();
        this.hardSum = 0;
        this.hasAce = false;
        if (this.card != null) {
            this.hand.add(this.card);
            addCardToScore(this.card);
        }
        if (newCard != null) {
            this.hand.add(newCard);
            addCardToScore(newCard);
        }
        updateDerivedScore();
    }

    /**
     * Doubles the wager on this hand (used when doubling down).
     */
    public void doubleBet() {
        this.bet *= 2;
    }

    /**
     * Returns whether this hand originated from splitting a pair.
     *
     * @return {@code true} if this hand was created or modified by a split
     */
    public boolean isFromSplit() {
        return fromSplit;
    }

    /**
     * Marks whether this hand originated from splitting a pair.
     *
     * @param fromSplit {@code true} if this hand came from a split
     */
    public void setFromSplit(boolean fromSplit) {
        this.fromSplit = fromSplit;
    }

    /**
     * Returns whether this hand originated from splitting a pair of Aces.
     *
     * @return {@code true} if this hand came from split Aces
     */
    public boolean isSplitAces() {
        return splitAces;
    }

    /**
     * Marks whether this hand originated from splitting a pair of Aces.
     *
     * @param splitAces {@code true} if this hand came from split Aces
     */
    public void setSplitAces(boolean splitAces) {
        this.splitAces = splitAces;
    }

    /**
     * Returns the first card dealt to this hand.
     *
     * @return first {@link Card}
     */
    public Card getCard() {
        return card;
    }

    /**
     * Returns the current wager on this hand (doubled when doubled down).
     *
     * @return current hand bet
     */
    public int getBet() {
        return bet;
    }

    /**
     * Returns the list of all cards currently in this hand.
     *
     * @return list of {@link Card}s in the hand
     */
    public ArrayList<Card> getHand() {
        return hand;
    }
}
