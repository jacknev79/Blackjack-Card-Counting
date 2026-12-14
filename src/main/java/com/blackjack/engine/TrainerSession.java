package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Card;
import com.blackjack.model.Hand;
import com.blackjack.strategy.BlackjackStrategyLoader;
import com.blackjack.strategy.StrategyEngine;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;
import java.util.Scanner;

/**
 * Interactive CLI card-counting trainer ({@code train} / {@code --train}).
 * Uses an isolated {@link BlackjackStrategyLoader#forConfig(GameConfig)} and
 * delegates optimal-play evaluation to {@link StrategyEngine}.
 */
public final class TrainerSession {
    private final GameConfig config;
    private final Scanner in;
    private final PrintStream out;
    private final BlackjackStrategyLoader strategy;

    private int totalDecisions;
    private int correctDecisions;
    private int countQuizzes;
    private int correctCountQuizzes;
    private double netWinnings;
    private int roundsPlayed;

    public TrainerSession(GameConfig config, Scanner in, PrintStream out) {
        this(config, BlackjackStrategyLoader.forConfig(config), in, out);
    }

    public TrainerSession(GameConfig config, BlackjackStrategyLoader strategy, Scanner in, PrintStream out) {
        this.config = config;
        this.strategy = strategy;
        this.in = in;
        this.out = out;
    }

    public void run() {
        Random deckRng = config.seed() != null ? new Random(config.seed()) : null;
        Dealer dealer = new Dealer(new ArrayList<>(), config, deckRng);
        int cutCard = config.cutCardThreshold();

        out.println("=== Interactive Card Counting Trainer ===");
        out.println("Counting System: " + config.countingSystem().cliName().toUpperCase(Locale.ROOT)
                + " | Deviations: " + config.deviations().describe(config.hitSoft17())
                + " | Shoe: " + config.shoeSize() + "D | H17: " + (config.hitSoft17() ? "on" : "off")
                + " | DAS: " + (config.doubleAfterSplit() ? "on" : "off"));
        out.println("Commands: hit (h), stand (s), double (d), split (sp), surrender (surr), quit (q)");

        while (dealer.getCardsRemaining() > cutCard && dealer.getCardsRemaining() >= 6) {
            out.println();
            out.print("Enter bet (or 'q' to quit) [recommended $"
                    + config.applyTableMax(config.betSpread().betForTrueCount(dealer.getTrueCount())) + "]: ");
            if (!in.hasNext()) {
                break;
            }
            String betToken = in.next().trim();
            if (betToken.equalsIgnoreCase("q") || betToken.equalsIgnoreCase("quit")) {
                break;
            }
            int bet;
            try {
                bet = Integer.parseInt(betToken);
                if (bet <= 0) {
                    out.println("Bet must be positive.");
                    continue;
                }
            } catch (NumberFormatException e) {
                out.println("Invalid bet. Enter a positive integer or 'q'.");
                continue;
            }

            Card dealerUp = dealer.takeCard();
            Card dealerHole = dealer.drawUnseenCard();
            Card pCard1 = dealer.takeCard();
            Card pCard2 = dealer.takeCard();
            if (dealerUp == null || dealerHole == null || pCard1 == null || pCard2 == null) {
                break;
            }

            dealer.setHandWithUnrevealedHole(dealerUp, dealerHole);
            Player user = new Player("Trainer");
            Hand initialHand = new Hand(pCard1, pCard2, bet);
            user.addHand(initialHand);

            out.println("Dealer upcard: " + dealerUp + " | Your hand: " + initialHand + " (Score: " + initialHand.getScore() + ")");

            boolean dealerBj = dealer.hasBlackjack();
            boolean userBj = user.hasBlackjack(initialHand);

            if (dealerBj || userBj) {
                dealer.revealHoleCard();
                out.println("Dealer reveals hole card: " + dealerHole + " (Score: " + dealer.getHand().getScore() + ")");
                if (userBj && dealerBj) {
                    out.println("Push (both Blackjack).");
                } else if (userBj) {
                    double win = config.blackjackPayout().multiplier() * bet;
                    netWinnings += win;
                    out.printf(Locale.US, "Blackjack! You win $%.2f%n", win);
                } else {
                    netWinnings -= bet;
                    out.printf(Locale.US, "Dealer Blackjack. You lose $%.2f%n", (double) bet);
                }
                roundsPlayed++;
                quizCountIfPrompted(dealer);
                continue;
            }

            playUserHands(user, dealer);

            dealer.revealHoleCard();
            int dealerScore = dealer.play();
            out.println("Dealer final hand: " + dealer.getHand().getHand() + " (Score: " + dealerScore + ")");

            double roundNet = resolveTrainerHands(user, dealerScore, dealerBj);
            netWinnings += roundNet;
            out.printf(Locale.US, "Round net: $%.2f | Total net: $%.2f%n", roundNet, netWinnings);
            roundsPlayed++;
            quizCountIfPrompted(dealer);
        }

        printSummary();
    }

    private void playUserHands(Player user, Dealer dealer) {
        int upcard = dealer.upCard();

        for (int i = 0; i < user.getHandCount(); i++) {
            Hand hand = user.getHand(i);
            while (hand.getScore() < 21) {
                if (hand.isSplitAces() && !config.hitSplitAces()) {
                    break;
                }
                out.print("Hand " + (i + 1) + " " + hand.getHand() + " (Score: " + hand.getScore() + ") -> Move? ");
                if (!in.hasNext()) {
                    return;
                }
                String rawMove = in.next().trim().toLowerCase(Locale.ROOT);
                String normalized = normalizeUserMove(rawMove);
                if ("QUIT".equals(normalized)) {
                    return;
                }
                if (normalized == null) {
                    out.println("Unknown move. Use hit (h), stand (s), double (d), split (sp), or surrender (surr).");
                    continue;
                }

                String optimal = StrategyEngine.recommendOptimalMove(
                        strategy, config, hand, user.getHandCount(), upcard, dealer.getTrueCount(), dealer.getCardsRemaining());
                totalDecisions++;
                if (normalized.equals(optimal)) {
                    correctDecisions++;
                    out.println("Correct! (" + optimal + ")");
                } else {
                    out.println("Suboptimal: optimal play is " + optimal + " (you chose " + normalized + ").");
                }

                if ("S".equals(normalized)) {
                    break;
                } else if ("H".equals(normalized)) {
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                } else if ("D".equals(normalized)) {
                    if (user.canDoubleHand(hand, config)) {
                        Card drawn = dealer.takeCard();
                        if (drawn == null) break;
                        hand.hit(drawn);
                        hand.doubleBet();
                        break;
                    }
                    out.println("Doubling is not permitted here; treating as Hit.");
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                } else if ("SPLIT".equals(normalized)) {
                    if (user.canSplitPair(hand, config) && dealer.getCardsRemaining() >= 2) {
                        user.split(hand, dealer.takeCard(), dealer.takeCard());
                    } else {
                        out.println("Splitting is not permitted here.");
                    }
                } else if ("SURR".equals(normalized)) {
                    if ((config.earlySurrender() || config.lateSurrender())
                            && user.getHandCount() == 1 && hand.size() == 2 && !hand.isFromSplit()) {
                        netWinnings -= 0.5 * hand.getBet();
                        user.finishRound();
                        return;
                    }
                    out.println("Surrender is not permitted here.");
                }
            }
        }
    }

    private String normalizeUserMove(String raw) {
        return switch (raw) {
            case "h", "hit" -> "H";
            case "s", "stand", "stick" -> "S";
            case "d", "double" -> "D";
            case "sp", "split" -> "SPLIT";
            case "surr", "surrender" -> "SURR";
            case "q", "quit" -> "QUIT";
            default -> null;
        };
    }

    public String recommendOptimalMove(Hand hand, int numHands, String upcardKey, int trueCount, int cardsLeft) {
        int upcard;
        try {
            upcard = Integer.parseInt(upcardKey);
        } catch (NumberFormatException e) {
            upcard = 0;
        }
        return StrategyEngine.recommendOptimalMove(strategy, config, hand, numHands, upcard, trueCount, cardsLeft);
    }

    private double resolveTrainerHands(Player user, int dealerScore, boolean dealerBj) {
        double delta = 0.0;
        boolean dealerBust = dealerScore > 21;
        for (Hand h : user.getHands()) {
            if (h.getScore() > 21) {
                delta -= h.getBet();
            } else if (dealerBj) {
                delta -= h.getBet();
            } else if (dealerBust || h.getScore() > dealerScore) {
                delta += h.getBet();
            } else if (h.getScore() < dealerScore) {
                delta -= h.getBet();
            }
        }
        return delta;
    }

    private void quizCountIfPrompted(Dealer dealer) {
        out.print("Count quiz - Enter Running Count (or 'skip'): ");
        if (!in.hasNext()) {
            return;
        }
        String token = in.next().trim();
        if (token.equalsIgnoreCase("skip")) {
            return;
        }
        try {
            int guessedRc = Integer.parseInt(token);
            countQuizzes++;
            int actualRc = dealer.getRunningCount();
            if (guessedRc == actualRc) {
                correctCountQuizzes++;
                out.println("Exact Running Count! (" + actualRc + ", TC: " + dealer.getTrueCount() + ")");
            } else {
                out.println("Actual Running Count: " + actualRc + " (TC: " + dealer.getTrueCount() + ")");
            }
        } catch (NumberFormatException ignored) {
            out.println("Skipped count quiz.");
        }
    }

    private void printSummary() {
        out.println();
        out.println("=== Trainer Session Summary ===");
        double decisionAcc = totalDecisions > 0 ? (correctDecisions * 100.0) / totalDecisions : 0.0;
        double countAcc = countQuizzes > 0 ? (correctCountQuizzes * 100.0) / countQuizzes : 0.0;
        out.printf(Locale.US, "Rounds: %d | Decisions: %d/%d (%.1f%%) | Count Quizzes: %d/%d (%.1f%%) | Net: $%.2f%n",
                roundsPlayed, correctDecisions, totalDecisions, decisionAcc,
                correctCountQuizzes, countQuizzes, countAcc, netWinnings);
    }

    public int getTotalDecisions() { return totalDecisions; }
    public int getCorrectDecisions() { return correctDecisions; }
    public int getCountQuizzes() { return countQuizzes; }
    public int getCorrectCountQuizzes() { return correctCountQuizzes; }
    public double getNetWinnings() { return netWinnings; }
    public int getRoundsPlayed() { return roundsPlayed; }
}
