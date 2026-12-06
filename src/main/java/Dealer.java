import java.util.ArrayList;

public class Dealer {
    Deck deck;
    Hand hand;
    ArrayList<BlackjackBot> players;
    int shoeSize;
    int runningCount;
    int trueCount;
    boolean h17;

    // Surrender Flags
    boolean earlySurrender;
    boolean lateSurrender;
    private boolean holeCardCounted;

    public Dealer(ArrayList<BlackjackBot> players, GameConfig config) {
        this.players = players;
        this.shoeSize = config.shoeSize();
        this.runningCount = 0;
        this.trueCount = 0;
        this.h17 = config.hitSoft17();
        this.holeCardCounted = true;

        // Initialize flags from config
        this.earlySurrender = config.earlySurrender();
        this.lateSurrender = config.lateSurrender();

        this.deck = new Deck(this.shoeSize);
    }

    void deal() {
        // 0. All players place their bets BEFORE any cards in this round are dealt or counted
        int preDealTrueCount = getTrueCount();
        for (BlackjackBot player : this.players) {
            int bet = player.enterBet(preDealTrueCount);
            player.setBet(bet);
        }

        Card dcard = this.deck.takeCard();
        Card dhole = this.deck.takeCard();
        if (dcard == null || dhole == null) {
            this.hand = null;
            return;
        }
        this.hand = new Hand(dcard, dhole, 0);
        // Only the dealer's face-up card is visible to counters at deal time
        this.runningCount += cardCount(dcard);
        this.holeCardCounted = false;

        for (BlackjackBot player : this.players) {
            Card card = this.deck.takeCard();
            Card hole = this.deck.takeCard();
            if (card == null || hole == null) {
                break;
            }
            Hand phand = new Hand(card, hole, player.getBet());
            this.runningCount += cardCount(card) + cardCount(hole);
            player.addHand(phand);
        }

        // 1. EARLY SURRENDER PHASE
        // Happens immediately after cards are dealt, BEFORE insurance or Blackjack checks.
        if (this.earlySurrender) {
            processSurrenderPhase();
        }

        // 2. INSURANCE PHASE
        if (this.hand.card.getRank() == 1) {
            ArrayList<BlackjackBot> insured = new ArrayList<>();
            int insuranceTrueCount = getTrueCount();
            for (BlackjackBot player : this.players) {
                if (player.getHands().isEmpty()) {
                    continue; // Already forfeited hand via early surrender
                }
                boolean check = player.takeInsurance(insuranceTrueCount);
                if (check) insured.add(player);
            }
            if (!hasBlackjack() && !insured.isEmpty()) {
                for (BlackjackBot player : insured) {
                    player.winnings -= 0.5 * player.getBet();
                }
            } else if (hasBlackjack() && !insured.isEmpty()) {
                for (BlackjackBot player : insured) {
                    player.winnings += player.getBet();
                }
            }
        }

        // If dealer has Blackjack, the hole card is immediately revealed
        if (hasBlackjack()) {
            revealHoleCard();
        }
    }

    public void revealHoleCard() {
        if (!this.holeCardCounted && this.hand != null && this.hand.getHole() != null) {
            this.runningCount += cardCount(this.hand.getHole());
            this.holeCardCounted = true;
        }
    }

    /**
     * LATE SURRENDER PHASE
     * This is separate from deal() because standard Late Surrender can ONLY occur
     * after the dealer checks the hole card and confirms they DO NOT have Blackjack.
     */
    public void processLateSurrenderPhase() {
        if (this.lateSurrender && !hasBlackjack()) {
            processSurrenderPhase();
        }
    }

    /**
     * Helper method to trigger the surrender check for players/bots.
     */
    private void processSurrenderPhase() {
        for (BlackjackBot player : this.players) {
            // Ideally, add checkSurrender(Dealer dealer) to the base Player class.
            // For now, we cast to BlackjackBot to hit the strategy logic.
            if (player instanceof BlackjackBot bot) {
                bot.checkSurrender(this);
            }
        }
    }

    int play() {
        // Keep hitting if total is under 17, OR if it's a soft 17 and H17 rule is active
        while (this.hand.getScore() < 17 || (this.hand.getScore() == 17 && this.h17 && isSoft())) {
            Card card = this.deck.takeCard();
            if (card == null) break;
            this.hand.hit(card);
            this.runningCount += cardCount(card);
        }
        return this.hand.getScore();
    }

    boolean hasBlackjack() {
        // FIXED: Universal Blackjack check. Hand size must be exactly 2 and score exactly 21.
        return this.hand.getScore() == 21 && this.hand.getHand().size() == 2;
    }

    public Card takeCard() {
        if (this.deck.getDeck().isEmpty()) return null;
        Card card = this.deck.takeCard();
        this.runningCount += cardCount(card);
        return card;
    }

    private int cardCount(Card c) {
        if (c.getRank() == 1 || c.getRank() == 10) return -1;
        if (c.getRank() < 7) return 1;
        return 0;
    }

    public int getTrueCount() {
        if (this.deck.getDeck().size() < 52) return runningCount;
        return runningCount / (this.deck.getDeck().size() / 52);
    }

    public boolean isSoft() {
        int hardScore = 0;
        boolean hasAce = false;

        for (Card card : this.hand.getHand()) {
            if (card.getRank() == 1) {
                hasAce = true;
                hardScore += 1;
            } else {
                hardScore += card.getRank();
            }
        }
        return hasAce && (hardScore + 10 <= 21);
    }

    public ArrayList<BlackjackBot> getPlayers() {
        return players;
    }

    public int upCard() {
        return this.hand.getCard().getRank();
    }
}