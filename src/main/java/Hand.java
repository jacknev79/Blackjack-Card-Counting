import java.util.ArrayList;
public class Hand {
    ArrayList<Card> hand = new ArrayList<>();
    Card card;
    Card hole;
    int bet;
    int score;
    private boolean fromSplit;
    private boolean splitAces;

    @Override
    public String toString() {
        return "Hand{" +
                "hand=" + hand +
                '}' + "Bet:" + bet;
    }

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

    public boolean isFromSplit() {
        return fromSplit;
    }

    public void setFromSplit(boolean fromSplit) {
        this.fromSplit = fromSplit;
    }

    public boolean isSplitAces() {
        return splitAces;
    }

    public void setSplitAces(boolean splitAces) {
        this.splitAces = splitAces;
    }

    public Card getCard() {
        return card;
    }

    public int getBet() {
        return bet;
    }

    public ArrayList<Card> getHand() {
        return hand;
    }
}
