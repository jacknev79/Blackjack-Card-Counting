package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Hand;

import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * Simulates a single Blackjack shoe (or fixed-round {@code --csm} session) on a worker thread,
 * coordinating dealing, surrender, player turns, dealer play, payout resolution, and per-round statistics.
 */
public final class Game implements Runnable {
    /** Fixed number of rounds simulated per game when Continuous Shuffling Machine ({@code --csm}) is enabled. */
    public static final int CSM_ROUNDS_PER_GAME = 50;

    private final Dealer dealer;
    private final List<BlackjackBot> players;
    private final GameConfig config;
    private final SimulationStats stats;
    private final int gameId;
    private double totalWinnings;
    private double dummyWinnings;
    private int totalHands;
    private int totalDummyHands;
    private double hoursSpentCounting;
    private final int deckPenetration;
    private final int numPlayers;

    public Game(int gameId, List<BlackjackBot> players, GameConfig config) {
        this(gameId, players, config, null);
    }

    public Game(int gameId, List<BlackjackBot> players, GameConfig config, RandomGenerator shuffleRandom) {
        Objects.requireNonNull(players, "players must not be null");
        Objects.requireNonNull(config, "config must not be null");
        this.gameId = gameId;
        this.players = List.copyOf(players);
        this.config = config;
        this.stats = new SimulationStats();
        this.dealer = new Dealer(this.players, config, shuffleRandom);
        this.totalHands = 0;
        this.totalDummyHands = 0;
        this.hoursSpentCounting = 0;
        this.numPlayers = config.numPlayers();
        this.deckPenetration = config.cutCardThreshold();
    }

    @Override
    public void run() {
        runSimulation();
    }

    public boolean isBust(Hand hand) {
        return hand.getScore() > 21;
    }

    public void runSimulation() {
        int minCardsForRound = (players.size() + 1) * 2;
        int roundsPlayed = 0;
        double[] preRoundWinnings = new double[players.size()];

        while (shouldContinueShoe(roundsPlayed, minCardsForRound)) {
            int preDealTrueCount = this.dealer.getTrueCount();
            for (int i = 0; i < players.size(); i++) {
                preRoundWinnings[i] = players.get(i).getWinnings();
            }

            this.dealer.deal();
            if (dealer.getHand() == null) {
                break;
            }
            if (dealer.hasBlackjack()) {
                dealer.revealHoleCard();
                resolveRound(21);
                recordRoundStats(preDealTrueCount, preRoundWinnings);
                recordHandsAndFinishRound();
                roundsPlayed++;
                if (config.csm()) {
                    this.dealer.resetShoeForCsm();
                }
                continue;
            }

            this.dealer.processLateSurrenderPhase();

            for (Player p : players) {
                p.play(this.dealer);
            }

            this.dealer.revealHoleCard();
            int dealerScore = hasLiveHandRequiringDealerPlay()
                    ? this.dealer.play()
                    : this.dealer.getHand().getScore();

            resolveRound(dealerScore);

            recordRoundStats(preDealTrueCount, preRoundWinnings);
            recordHandsAndFinishRound();
            roundsPlayed++;
            if (config.csm()) {
                this.dealer.resetShoeForCsm();
            }
        }

        printFinalStats();
    }

    private void recordRoundStats(int preDealTrueCount, double[] preRoundWinnings) {
        double tableCountingNet = 0.0;
        boolean hasActiveCountingSeat = false;
        for (int i = 0; i < players.size(); i++) {
            BlackjackBot p = players.get(i);
            if (p.isCountingBot() && !p.isSittingOut()) {
                hasActiveCountingSeat = true;
                double botNet = p.getWinnings() - preRoundWinnings[i];
                stats.recordBotRound(preDealTrueCount, p.getBet(), botNet);
                p.recordRoundOutcome(p.getBet(), botNet);
                tableCountingNet += botNet;
            }
        }
        if (hasActiveCountingSeat) {
            stats.recordTableRound(tableCountingNet);
        }
    }

    private boolean shouldContinueShoe(int roundsPlayed, int minCardsForRound) {
        if (dealer.getCardsRemaining() < minCardsForRound) {
            return false;
        }
        if (config.csm()) {
            return roundsPlayed < CSM_ROUNDS_PER_GAME;
        }
        return dealer.getCardsRemaining() > this.deckPenetration;
    }

    private boolean hasLiveHandRequiringDealerPlay() {
        for (Player p : players) {
            int count = p.getHandCount();
            for (int i = 0; i < count; i++) {
                Hand h = p.getHand(i);
                if (!isBust(h) && !p.hasBlackjack(h)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void recordHandsAndFinishRound() {
        for (BlackjackBot p : players) {
            if (!p.isSittingOut()) {
                int handsPlayed = Math.max(1, p.getHandCount());
                if (p.isCountingBot()) {
                    this.totalHands += handsPlayed;
                } else {
                    this.totalDummyHands += handsPlayed;
                }
            }
            p.finishRound();
        }
    }

    private void printFinalStats() {
        double handsPerHour = Math.max(20.0, 200.0 - (20.0 * players.size()));
        double countingWinnings = 0;
        double nonCountingWinnings = 0;

        for (BlackjackBot p : players) {
            if (p.isCountingBot()) {
                countingWinnings += p.getWinnings();
            } else {
                nonCountingWinnings += p.getWinnings();
            }
        }
        this.totalWinnings = countingWinnings;
        this.dummyWinnings = nonCountingWinnings;

        if (numPlayers > 0) {
            this.hoursSpentCounting = (this.totalHands / handsPerHour) / numPlayers;
        } else if (!players.isEmpty()) {
            this.hoursSpentCounting = (this.totalDummyHands / handsPerHour) / players.size();
        } else {
            this.hoursSpentCounting = 0;
        }
    }

    void resolveRound(int dealerScore) {
        Hand dealerHand = this.dealer.getHand();
        boolean dealerBust = isBust(dealerHand);
        boolean dealerBlackJack = dealerScore == 21 && dealerHand.size() == 2;

        for (Player p : players) {
            int count = p.getHandCount();
            for (int i = 0; i < count; i++) {
                Hand h = p.getHand(i);
                if (isBust(h)) {
                    p.adjustWinnings(-h.getBet());
                } else if (p.hasBlackjack(h) && h.size() == 2) {
                    if (dealerBlackJack) {
                        continue;
                    }
                    p.adjustWinnings(config.blackjackPayout().multiplier() * h.getBet());
                } else if (dealerBlackJack) {
                    p.adjustWinnings(-h.getBet());
                } else if (dealerBust) {
                    p.adjustWinnings(h.getBet());
                } else if (h.getScore() > dealerScore) {
                    p.adjustWinnings(h.getBet());
                } else if (h.getScore() < dealerScore) {
                    p.adjustWinnings(-h.getBet());
                }
            }
        }
    }

    Dealer getDealer() {
        return dealer;
    }

    SimulationStats statsInternal() {
        return stats;
    }

    public int getId() {
        return gameId;
    }

    public double getWinnings() {
        return totalWinnings;
    }

    public double getDummyWinnings() {
        return dummyWinnings;
    }

    public double getHoursSpentCounting() {
        return hoursSpentCounting;
    }

    /**
     * Returns a defensive copy of this game's accumulated statistics.
     */
    public SimulationStats getStats() {
        return stats.copy();
    }
}
