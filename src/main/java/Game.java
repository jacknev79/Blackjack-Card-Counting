import java.util.ArrayList;

public class Game implements Runnable {
    private Dealer dealer;
    private ArrayList<BlackjackBot> players;
    private int gameId; // Added to identify which game thread is printing
    private double totalWinnings;
    private int totalHands;
    private double hoursSpentCounting;
    private int DECK_PENETRATION;
    private int NUM_PLAYERS;

    public Game(int gameId, ArrayList<BlackjackBot> players, GameConfig config) {
        this.gameId = gameId;
        this.players = players;
        // Connect the players to the dealer
        this.dealer = new Dealer(players, config);
        this.totalHands = 0;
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

        while (dealer.deck.getDeck().size() > this.DECK_PENETRATION) {
            // 1. Dealer deals the initial 2 cards to everyone
            this.dealer.deal();
            if (dealer.hand.getScore() == 21) {
                resolveRound(21);
                for (Player p : players) {
                    p.finishRound();
                }
                continue;
            }

            // 2. Each player/bot plays their turn
            for (Player p : players) {
                p.play(this.dealer);
            }

            // 3. Dealer plays their hand and gets final score
            int dealerScore = this.dealer.play();
            // System.out.println("Game " + gameId + " | Dealer score: " + dealerScore);

            // 4. Resolve winnings
            resolveRound(dealerScore);

            // 5. Cleanup hands for the next round
            for (BlackjackBot p : players) {
                if (p.getBotId() >= 0) {
                    this.totalHands += p.getHands().size();
                }
                p.finishRound();
            }
        }

        // --- END OF SIMULATION FOR THIS GAME ---
        printFinalStats();
    }

    private void printFinalStats() {
        //System.out.println("--- Game " + gameId + " Ended: Deck low ---");
        // something wrong here, decreasing hands per hour is increasing EV, not decreasing it.
        double HANDS_PER_HOUR = Math.max(20, 200 - (20 * players.size()));
        double totalWinnings = 0;

        for (BlackjackBot p : players) {
            //System.out.println("Game " + gameId + " | " + p.getName() + " Final Winnings: " + p.winnings);
            if (p.getBotId() < 0) continue;
            totalWinnings += p.winnings;
        }
        this.totalWinnings = totalWinnings;

        this.hoursSpentCounting = this.totalHands / HANDS_PER_HOUR;
        if (NUM_PLAYERS > 0) {
            this.hoursSpentCounting /= NUM_PLAYERS;
        }
        //double averageWinnings = totalWinnings / NUM_PLAYERS;
      /*  System.out.println("Game " + gameId + " | Average Winnings per bot: " + averageWinnings);
        System.out.println("----------------------------------------");*/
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
                    p.winnings += (int) (1.5 * h.getBet());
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

    public double getHoursSpentCounting() {
        return hoursSpentCounting;
    }
}