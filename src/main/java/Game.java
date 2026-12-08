import java.util.ArrayList;
import java.util.random.RandomGenerator;

/**
 * Simulates a single Blackjack shoe (or fixed-round {@code --csm} session) on a worker thread,
 * coordinating dealing, surrender, player turns, dealer play, payout resolution, and per-round statistics.
 */
public class Game implements Runnable {
    /** Fixed number of rounds simulated per game when Continuous Shuffling Machine ({@code --csm}) is enabled. */
    public static final int CSM_ROUNDS_PER_GAME = 50;

    private Dealer dealer;
    private ArrayList<BlackjackBot> players;
    private final GameConfig config;
    private final SimulationStats stats;
    private int gameId; // Added to identify which game thread is printing
    private double totalWinnings;
    private double dummyWinnings;
    private int totalHands;
    private int totalDummyHands;
    private double hoursSpentCounting;
    private int DECK_PENETRATION;
    private int NUM_PLAYERS;

    /**
     * Constructs a simulation game with an unseeded {@link Dealer}.
     *
     * @param gameId  unique game index
     * @param players seated bots (counting and/or dummy)
     * @param config  active table and simulation configuration
     */
    public Game(int gameId, ArrayList<BlackjackBot> players, GameConfig config) {
        this(gameId, players, config, null);
    }

    /**
     * Constructs a simulation game with an optional deterministic shuffle RNG.
     *
     * @param gameId        unique game index
     * @param players       seated bots (counting and/or dummy)
     * @param config        active table and simulation configuration
     * @param shuffleRandom optional RNG for deterministic shoe shuffling
     */
    public Game(int gameId, ArrayList<BlackjackBot> players, GameConfig config, RandomGenerator shuffleRandom) {
        this.gameId = gameId;
        this.players = players;
        this.config = config;
        this.stats = new SimulationStats();
        // Connect the players to the dealer
        this.dealer = new Dealer(players, config, shuffleRandom);
        this.totalHands = 0;
        this.totalDummyHands = 0;
        this.hoursSpentCounting = 0;
        this.NUM_PLAYERS = config.numPlayers();
        this.DECK_PENETRATION = config.cutCardThreshold();
    }

    /**
     * Executes {@link #runSimulation()} when invoked on an executor thread.
     */
    @Override
    public void run() {
        runSimulation();
    }

    /**
     * Checks whether the given hand's score exceeds {@code 21}.
     *
     * @param hand the hand to check
     * @return {@code true} if the hand has busted
     */
    public boolean isBust(Hand hand) {
        return hand.getScore() > 21;
    }

    /**
     * Runs the simulation until the deck reaches the penetration limit (or fixed CSM rounds).
     */
    public void runSimulation() {
        int minCardsForRound = (players.size() + 1) * 2;
        int roundsPlayed = 0;
        double[] preRoundWinnings = new double[players.size()];

        while (shouldContinueShoe(roundsPlayed, minCardsForRound)) {
            int preDealTrueCount = this.dealer.getTrueCount();
            for (int i = 0; i < players.size(); i++) {
                preRoundWinnings[i] = players.get(i).getWinnings();
            }

            // 1. Dealer deals the initial 2 cards to everyone
            this.dealer.deal();
            if (dealer.hand == null) {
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

            // 2. Process Late Surrender after confirming dealer does not have Blackjack
            this.dealer.processLateSurrenderPhase();

            // 3. Each player/bot plays their turn
            for (Player p : players) {
                p.play(this.dealer);
            }

            // 4. Dealer reveals hole card, and plays hand if any live non-Blackjack player hand remains
            this.dealer.revealHoleCard();
            int dealerScore;
            if (hasLiveHandRequiringDealerPlay()) {
                dealerScore = this.dealer.play();
            } else {
                dealerScore = this.dealer.hand.getScore();
            }
            // System.out.println("Game " + gameId + " | Dealer score: " + dealerScore);

            // 5. Resolve winnings
            resolveRound(dealerScore);

            // 6. Record per-round variance & TC bucket stats, then cleanup hands
            recordRoundStats(preDealTrueCount, preRoundWinnings);
            recordHandsAndFinishRound();
            roundsPlayed++;
            if (config.csm()) {
                this.dealer.resetShoeForCsm();
            }
        }

        // --- END OF SIMULATION FOR THIS GAME ---
        printFinalStats();
    }

    private void recordRoundStats(int preDealTrueCount, double[] preRoundWinnings) {
        double tableCountingNet = 0.0;
        boolean hasActiveCountingSeat = false;
        for (int i = 0; i < players.size(); i++) {
            BlackjackBot p = players.get(i);
            if (p.getBotId() >= 0 && !p.isSittingOut()) {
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
        if (dealer.deck.getDeck().size() < minCardsForRound) {
            return false;
        }
        if (config.csm()) {
            return roundsPlayed < CSM_ROUNDS_PER_GAME;
        }
        return dealer.deck.getDeck().size() > this.DECK_PENETRATION;
    }

    private boolean hasLiveHandRequiringDealerPlay() {
        for (Player p : players) {
            for (Hand h : p.getHands()) {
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
                // Count at least 1 hand per active seated player even if they surrendered (hands cleared)
                int handsPlayed = Math.max(1, p.getHands().size());
                if (p.getBotId() >= 0) {
                    this.totalHands += handsPlayed;
                } else {
                    this.totalDummyHands += handsPlayed;
                }
            }
            p.finishRound();
        }
    }

    private void printFinalStats() {
        //System.out.println("--- Game " + gameId + " Ended: Deck low ---");
        double HANDS_PER_HOUR = Math.max(20.0, 200.0 - (20.0 * players.size()));
        double countingWinnings = 0;
        double nonCountingWinnings = 0;

        for (BlackjackBot p : players) {
            //System.out.println("Game " + gameId + " | " + p.getName() + " Final Winnings: " + p.winnings);
            if (p.getBotId() < 0) {
                nonCountingWinnings += p.winnings;
            } else {
                countingWinnings += p.winnings;
            }
        }
        this.totalWinnings = countingWinnings;
        this.dummyWinnings = nonCountingWinnings;

        if (NUM_PLAYERS > 0) {
            this.hoursSpentCounting = (this.totalHands / HANDS_PER_HOUR) / NUM_PLAYERS;
        } else if (!players.isEmpty()) {
            this.hoursSpentCounting = (this.totalDummyHands / HANDS_PER_HOUR) / players.size();
        } else {
            this.hoursSpentCounting = 0;
        }
    }

    private void resolveRound(int dealerScore) {
        boolean dealerBust = isBust(this.dealer.hand);
        boolean dealerBlackJack = false;
        if (dealerScore == 21 && dealer.hand.getHand().size() == 2) dealerBlackJack = true;

        for (Player p : players) {
            for (Hand h : p.getHands()) {
                if (isBust(h)) {
                    // System.out.println(p.getName() + " Bust! Hand: " + h.getScore());
                    p.winnings -= h.getBet();
                }
                else if (p.hasBlackjack(h) && h.getHand().size() == 2){
                    if (dealerBlackJack) {
                        continue;
                    }
                    p.winnings += config.blackjackPayout().multiplier() * h.getBet();
                }
                else if (dealerBlackJack){
                    p.winnings -= h.getBet();
                }
                else if (dealerBust) {
                    // System.out.println(p.getName() + " Won (Dealer Bust)! Hand: " + h.getScore());
                    p.winnings += h.getBet();
                }
                else if (h.getScore() > dealerScore) {
                    // System.out.println(p.getName() + " Won! Hand: " + h.getScore());
                    p.winnings += h.getBet();
                }
                else if (h.getScore() < dealerScore) {
                    // System.out.println(p.getName() + " Lost! Hand: " + h.getScore());
                    p.winnings -= h.getBet();
                }
                else {
                    // System.out.println(p.getName() + " Push! Hand: " + h.getScore());
                    // Winnings remain unchanged for push
                }
            }
        }
    }

    /**
     * Returns this game's unique identifier.
     *
     * @return game ID
     */
    public int getId() {
        return gameId;
    }

    /**
     * Returns the combined net winnings of all counting bots ({@code botId >= 0}) in this game.
     *
     * @return counting-bot table winnings
     */
    public double getWinnings() {
        return totalWinnings;
    }

    /**
     * Returns the combined net winnings of all {@link DummyBot}s ({@code botId < 0}) in this game.
     *
     * @return dummy-bot table winnings
     */
    public double getDummyWinnings() {
        return dummyWinnings;
    }

    /**
     * Returns the simulated table-hours spent playing this game.
     *
     * @return simulated hours
     */
    public double getHoursSpentCounting() {
        return hoursSpentCounting;
    }

    /**
     * Returns the per-round variance and True Count bucket statistics collected during this game.
     *
     * @return {@link SimulationStats} for this game
     */
    public SimulationStats getStats() {
        return stats;
    }
}