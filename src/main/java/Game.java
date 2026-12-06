import java.util.ArrayList;

public class Game implements Runnable {
    private Dealer dealer;
    private ArrayList<BlackjackBot> players;
    private int gameId; // Added to identify which game thread is printing
    private double totalWinnings;
    private double dummyWinnings;
    private int totalHands;
    private int totalDummyHands;
    private double hoursSpentCounting;
    private int DECK_PENETRATION;
    private int NUM_PLAYERS;

    public Game(int gameId, ArrayList<BlackjackBot> players, GameConfig config) {
        this.gameId = gameId;
        this.players = players;
        // Connect the players to the dealer
        this.dealer = new Dealer(players, config);
        this.totalHands = 0;
        this.totalDummyHands = 0;
        this.hoursSpentCounting = 0;
        this.NUM_PLAYERS = config.numPlayers();
        this.DECK_PENETRATION = config.deckPenetration() * players.size();
    }

    // This method is required by the Runnable interface
    @Override
    public void run() {
        runSimulation();
    }

    public boolean isBust(Hand hand) {
        return hand.getScore() > 21;
    }

    /**
     * Runs the simulation until the deck reaches the penetration limit.
     */
    public void runSimulation() {
        int minCardsForRound = (players.size() + 1) * 2;

        while (dealer.deck.getDeck().size() > this.DECK_PENETRATION
                && dealer.deck.getDeck().size() >= minCardsForRound) {
            // 1. Dealer deals the initial 2 cards to everyone
            this.dealer.deal();
            if (dealer.hand == null) {
                break;
            }
            if (dealer.hasBlackjack()) {
                dealer.revealHoleCard();
                resolveRound(21);
                recordHandsAndFinishRound();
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

            // 6. Cleanup hands for the next round
            recordHandsAndFinishRound();
        }

        // --- END OF SIMULATION FOR THIS GAME ---
        printFinalStats();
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
            // Count at least 1 hand per seated player even if they surrendered (hands cleared)
            int handsPlayed = Math.max(1, p.getHands().size());
            if (p.getBotId() >= 0) {
                this.totalHands += handsPlayed;
            } else {
                this.totalDummyHands += handsPlayed;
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
                    p.winnings += 1.5 * h.getBet();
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
}