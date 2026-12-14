package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Card;
import com.blackjack.model.Deck;
import com.blackjack.model.Hand;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * Manages the Blackjack shoe, running/true count tracking, card dealing,
 * early/late surrender triggers, insurance resolution, and dealer drawing rules ({@code S17}/{@code H17}).
 */
public final class Dealer {
    private final Deck deck;
    private Hand hand;
    private final List<BlackjackBot> players;
    private final GameConfig config;
    private final RandomGenerator shuffleRandom;
    private final int shoeSize;
    private int runningCount;
    private final boolean h17;
    private final boolean earlySurrender;
    private final boolean lateSurrender;
    private boolean holeCardCounted;

    public Dealer(List<BlackjackBot> players, GameConfig config) {
        this(players, config, null);
    }

    public Dealer(List<BlackjackBot> players, GameConfig config, RandomGenerator shuffleRandom) {
        Objects.requireNonNull(players, "players must not be null");
        Objects.requireNonNull(config, "config must not be null");
        this.players = List.copyOf(players);
        this.config = config;
        this.shuffleRandom = shuffleRandom;
        this.shoeSize = config.shoeSize();
        this.runningCount = config.countingSystem().initialRunningCount(this.shoeSize);
        this.h17 = config.hitSoft17();
        this.holeCardCounted = true;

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

    public void resetShoeForCsm() {
        this.deck.reset(this.shoeSize, this.shuffleRandom);
        burnCards(this.config.burnCards());
        this.runningCount = config.countingSystem().initialRunningCount(this.shoeSize);
        this.holeCardCounted = true;
    }

    public void setHandWithUnrevealedHole(Card dealerUp, Card dealerHole) {
        this.hand = new Hand(dealerUp, dealerHole, 0);
        this.holeCardCounted = false;
    }

    void setHand(Hand hand) {
        this.hand = hand;
    }

    void setRunningCount(int runningCount) {
        this.runningCount = runningCount;
    }

    void clearDeck() {
        this.deck.resetWithCards(List.of());
    }

    void setDeckCards(List<Card> cards) {
        this.deck.resetWithCards(cards);
    }

    void stackDeck(Card... cardsInDrawOrder) {
        ArrayList<Card> reversed = new ArrayList<>(cardsInDrawOrder.length);
        for (int i = cardsInDrawOrder.length - 1; i >= 0; i--) {
            reversed.add(cardsInDrawOrder[i]);
        }
        this.deck.resetWithCards(reversed);
    }

    void stackDeckWithFiller(int fillerCount, Card fillerCard, Card... topCardsInDrawOrder) {
        ArrayList<Card> cards = new ArrayList<>(fillerCount + topCardsInDrawOrder.length);
        for (int i = 0; i < fillerCount; i++) {
            cards.add(fillerCard);
        }
        for (int i = topCardsInDrawOrder.length - 1; i >= 0; i--) {
            cards.add(topCardsInDrawOrder[i]);
        }
        this.deck.resetWithCards(cards);
    }

    public GameConfig getConfig() {
        return config;
    }

    public Deck getDeck() {
        return deck;
    }

    public int getCardsRemaining() {
        return deck.size();
    }

    public Card drawUnseenCard() {
        return deck.takeCard();
    }

    public Hand getHand() {
        return hand;
    }

    public int getRunningCount() {
        return runningCount;
    }

    void deal() {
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

        if (this.earlySurrender) {
            processSurrenderPhase();
        }

        if (this.hand.getCard().getRank() == 1) {
            ArrayList<BlackjackBot> insured = new ArrayList<>();
            int insuranceTrueCount = getTrueCount();
            for (BlackjackBot player : this.players) {
                if (player.getHandCount() == 0) {
                    continue;
                }
                if (player.takeInsurance(insuranceTrueCount)) {
                    insured.add(player);
                }
            }
            if (!hasBlackjack() && !insured.isEmpty()) {
                for (BlackjackBot player : insured) {
                    player.adjustWinnings(-0.5 * player.getBet());
                }
            } else if (hasBlackjack() && !insured.isEmpty()) {
                for (BlackjackBot player : insured) {
                    player.adjustWinnings(player.getBet());
                }
            }
        }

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

    public void processLateSurrenderPhase() {
        if (this.lateSurrender && !hasBlackjack()) {
            processSurrenderPhase();
        }
    }

    private void processSurrenderPhase() {
        for (BlackjackBot player : this.players) {
            player.checkSurrender(this);
        }
    }

    int play() {
        revealHoleCard();
        while (this.hand.getScore() < 17 || (this.hand.getScore() == 17 && this.h17 && isSoft())) {
            Card card = takeCard();
            if (card == null) break;
            this.hand.hit(card);
        }
        return this.hand.getScore();
    }

    boolean hasBlackjack() {
        return this.hand != null && this.hand.getScore() == 21 && this.hand.size() == 2;
    }

    public Card takeCard() {
        Card card = this.deck.takeCard();
        if (card == null) return null;
        this.runningCount += cardCount(card);
        return card;
    }

    private int cardCount(Card c) {
        return config.countingSystem().tag(c);
    }

    public int getTrueCount() {
        return config.countingSystem().trueCount(runningCount, this.deck.size());
    }

    public boolean isSoft() {
        return this.hand != null && this.hand.isSoft();
    }

    /**
     * Returns an unmodifiable view of the players seated at this table.
     *
     * @return unmodifiable list of {@link BlackjackBot}s
     */
    public List<BlackjackBot> getPlayers() {
        return players;
    }

    public int upCard() {
        if (this.hand == null || this.hand.getCard() == null) {
            throw new IllegalStateException("Dealer has no active hand or upcard.");
        }
        return this.hand.getCard().getRank();
    }
}
