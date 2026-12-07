import java.util.ArrayList;

/**
 * Represents a single Blackjack hand, tracking its cards, wager, optimal score,
 * and split origin flags ({@code fromSplit} and {@code splitAces}).
 */
public class Hand {
    ArrayList<Card> hand = new ArrayList<>();
    Card card;
    Card hole;
    int bet;
    int score;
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
        if (card != null) {
            hand.add(card);
        }
        if (hole != null) {
            hand.add(hole);
        }
        recalculateScore();
    }

    void hit(Card card) {
        if (card == null) return;
        hand.add(card);
        recalculateScore();
    }

    private void recalculateScore() {
        int sum = 0;
        boolean ace = false;
        for (int i = 0; i != hand.size(); i++){
            Card c = hand.get(i);
            if (c == null) continue;
            int num = c.getRank();
            if (num == 1) {
                ace = true;
            }
            sum += num;
        }
        if (ace && sum <= 11) sum += 10;
        score = sum;
    }

    /**
     * Checks whether this hand is currently soft (contains an Ace valued at {@code 11}
     * without exceeding {@code 21}).
     *
     * @return {@code true} if the hand is soft
     */
    public boolean isSoft() {
        int hardSum = 0;
        boolean hasAce = false;
        for (Card c : hand) {
            if (c == null) continue;
            int num = c.getRank();
            if (num == 1) {
                hasAce = true;
            }
            hardSum += num;
        }
        return hasAce && hardSum <= 11;
    }

    /**
     * Returns the highest valid Blackjack score for this hand (or bust total if over {@code 21}).
     *
     * @return hand score
     */
    public int getScore() {
        return score;
    }

    Card getHole() {
        return hole;
    }

    void replaceHoleCard(Card newCard){
        this.hole = newCard;
        this.hand.clear();
        if (this.card != null) {
            this.hand.add(this.card);
        }
        if (newCard != null) {
            this.hand.add(newCard);
        }
        recalculateScore();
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
