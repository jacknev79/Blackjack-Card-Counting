import java.util.ArrayList;
import java.util.random.RandomGenerator;

/**
 * Manages the Blackjack shoe, running/true count tracking, card dealing,
 * early/late surrender triggers, insurance resolution, and dealer drawing rules ({@code S17}/{@code H17}).
 */
public class Dealer {
    Deck deck;
    Hand hand;
    ArrayList<BlackjackBot> players;
    final GameConfig config;
    private final RandomGenerator shuffleRandom;
    int shoeSize;
    int runningCount;
    boolean h17;

    // Surrender Flags
    boolean earlySurrender;
    boolean lateSurrender;
    private boolean holeCardCounted;

    /**
     * Constructs a dealer with an unseeded {@link Deck} for the given players and table configuration.
     *
     * @param players seated bots at the table
     * @param config  active table and simulation configuration
     */
    public Dealer(ArrayList<BlackjackBot> players, GameConfig config) {
        this(players, config, null);
    }

    /**
     * Constructs a dealer with an optionally seeded {@link Deck} and burns initial unseen cards.
     *
     * @param players       seated bots at the table
     * @param config        active table and simulation configuration
     * @param shuffleRandom optional RNG for deterministic shoe shuffling
     */
    public Dealer(ArrayList<BlackjackBot> players, GameConfig config, RandomGenerator shuffleRandom) {
        this.players = players;
        this.config = config;
        this.shuffleRandom = shuffleRandom;
        this.shoeSize = config.shoeSize();
        this.runningCount = config.countingSystem().initialRunningCount(this.shoeSize);
        this.h17 = config.hitSoft17();
        this.holeCardCounted = true;

        // Initialize flags from config
        this.earlySurrender = config.earlySurrender();
        this.lateSurrender = config.lateSurrender();

        this.deck = new Deck(this.shoeSize, this.shuffleRandom);
        burnCards(config.burnCards());
    }

    private void burnCards(int count) {
        for (int i = 0; i < count; i++) {
            if (this.deck.takeCard() == null) {
                break;
            }
        }
    }

    /**
     * Reshuffles the existing shoe in-place, burns configured cards, and resets the count to the
     * {@link CountingSystem}'s initial running count for Continuous Shuffling Machine ({@code --csm}) mode.
     */
    public void resetShoeForCsm() {
        this.deck.reset(this.shoeSize, this.shuffleRandom);
        burnCards(this.config.burnCards());
        this.runningCount = config.countingSystem().initialRunningCount(this.shoeSize);
        this.holeCardCounted = true;
    }

    /**
     * Sets the dealer's hand from manually drawn upcard and uncounted hole card
     * (used by interactive sessions like {@link TrainerSession}) and marks the hole card
     * as unrevealed so {@link #revealHoleCard()} counts it exactly once.
     *
     * @param dealerUp   already-counted face-up dealer card
     * @param dealerHole hidden uncounted dealer hole card
     */
    public void setHandWithUnrevealedHole(Card dealerUp, Card dealerHole) {
        this.hand = new Hand(dealerUp, dealerHole, 0);
        this.holeCardCounted = false;
    }

    /**
     * Returns the active {@link GameConfig} for this table.
     *
     * @return active {@link GameConfig}
     */
    public GameConfig getConfig() {
        return config;
    }

    void deal() {
        // 0. All active players place their bets BEFORE any cards in this round are dealt or counted
        int preDealTrueCount = getTrueCount();
        for (BlackjackBot player : this.players) {
            if (player.updateWongStatus(preDealTrueCount)) {
                player.setBet(0);
            } else {
                int bet = config.applyTableMax(player.enterBet(preDealTrueCount));
                player.setBet(bet);
            }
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
            if (player.isSittingOut()) {
                continue;
            }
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

    /**
     * Reveals the dealer's hole card and adds its Hi-Lo value to {@code runningCount}
     * once per round (idempotent).
     */
    public void revealHoleCard() {
        if (!this.holeCardCounted && this.hand != null && this.hand.getHole() != null) {
            this.runningCount += cardCount(this.hand.getHole());
            this.holeCardCounted = true;
        }
    }

    /**
     * Triggers the Late Surrender phase for all players when late surrender is enabled
     * and the dealer does not hold a natural Blackjack.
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
        revealHoleCard();
        // Keep hitting if total is under 17, OR if it's a soft 17 and H17 rule is active
        while (this.hand.getScore() < 17 || (this.hand.getScore() == 17 && this.h17 && isSoft())) {
            Card card = takeCard();
            if (card == null) break;
            this.hand.hit(card);
        }
        return this.hand.getScore();
    }

    boolean hasBlackjack() {
        // FIXED: Universal Blackjack check. Hand size must be exactly 2 and score exactly 21.
        return this.hand != null && this.hand.getScore() == 21 && this.hand.getHand().size() == 2;
    }

    /**
     * Draws a card from the shoe and updates the Hi-Lo {@code runningCount}.
     *
     * @return the drawn {@link Card}, or {@code null} if the shoe is empty
     */
    public Card takeCard() {
        Card card = this.deck.takeCard();
        if (card == null) return null;
        this.runningCount += cardCount(card);
        return card;
    }

    private int cardCount(Card c) {
        return config.countingSystem().tag(c);
    }

    /**
     * Computes the floored true count (or running count for unbalanced systems like {@link CountingSystem#KO})
     * using {@link GameConfig#countingSystem()}.
     *
     * @return effective true count
     */
    public int getTrueCount() {
        return config.countingSystem().trueCount(runningCount, this.deck.getDeck().size());
    }

    /**
     * Checks whether the dealer's current hand is soft.
     *
     * @return {@code true} if the dealer's hand is non-null and soft
     */
    public boolean isSoft() {
        return this.hand != null && this.hand.isSoft();
    }

    /**
     * Returns the list of bots seated at this table.
     *
     * @return seated {@link BlackjackBot} list
     */
    public ArrayList<BlackjackBot> getPlayers() {
        return players;
    }

    /**
     * Returns the Blackjack point rank ({@code 1}–{@code 10}) of the dealer's face-up card.
     *
     * @return dealer upcard rank
     * @throws IllegalStateException if the dealer has no active hand or face-up card
     */
    public int upCard() {
        if (this.hand == null || this.hand.getCard() == null) {
            throw new IllegalStateException("Dealer has no active hand or upcard.");
        }
        return this.hand.getCard().getRank();
    }
}