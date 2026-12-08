import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;
import java.util.Scanner;

/**
 * Interactive CLI card-counting trainer ({@code --train}).
 * <p>
 * Deals real shoes using {@link Dealer} and {@link GameConfig#countingSystem()},
 * compares each user playing decision against optimal Basic Strategy and count deviations,
 * quizzes Running/True Count after rounds, and tracks session accuracy and net winnings.
 */
public class TrainerSession {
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

    /**
     * Creates a trainer session bound to the supplied input/output streams.
     *
     * @param config active table rules and counting system configuration
     * @param in     input scanner for user commands
     * @param out    output stream for prompts and feedback
     */
    public TrainerSession(GameConfig config, Scanner in, PrintStream out) {
        this.config = config;
        this.in = in;
        this.out = out;
        BlackjackStrategyLoader.initialize(config);
        this.strategy = BlackjackStrategyLoader.getInstance();
    }

    /**
     * Runs the interactive training loop until the shoe reaches the cut card or the user enters {@code q}.
     */
    public void run() {
        Random deckRng = config.seed() != null ? new Random(config.seed()) : null;
        Dealer dealer = new Dealer(new ArrayList<>(), config, deckRng);
        int cutCard = config.cutCardThreshold();

        out.println("=== Interactive Card Counting Trainer ===");
        out.println("Counting System: " + config.countingSystem().cliName().toUpperCase(Locale.ROOT)
                + " | Shoe: " + config.shoeSize() + "D | H17: " + (config.hitSoft17() ? "on" : "off")
                + " | DAS: " + (config.doubleAfterSplit() ? "on" : "off"));
        out.println("Commands: hit (h), stand (s), double (d), split (sp), surrender (surr), quit (q)");

        while (dealer.deck.getDeck().size() > cutCard && dealer.deck.getDeck().size() >= 6) {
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
            Card dealerHole = dealer.deck.takeCard(); // Hidden until dealer reveals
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
                out.println("Dealer reveals hole card: " + dealerHole + " (Score: " + dealer.hand.getScore() + ")");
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
            out.println("Dealer final hand: " + dealer.hand.getHand() + " (Score: " + dealerScore + ")");

            double roundNet = resolveTrainerHands(user, dealerScore, dealerBj);
            netWinnings += roundNet;
            out.printf(Locale.US, "Round net: $%.2f | Total net: $%.2f%n", roundNet, netWinnings);
            roundsPlayed++;
            quizCountIfPrompted(dealer);
        }

        printSummary();
    }

    private void playUserHands(Player user, Dealer dealer) {
        String upcardKey = String.valueOf(dealer.upCard());
        ArrayList<Hand> hands = user.getHands();

        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);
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

                String optimal = recommendOptimalMove(hand, hands.size(), upcardKey, dealer.getTrueCount(), dealer.deck.getDeck().size());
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
                        hand.bet *= 2;
                        break;
                    }
                    out.println("Doubling is not permitted here; treating as Hit.");
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                } else if ("SPLIT".equals(normalized)) {
                    if (user.canSplitPair(hand, config) && dealer.deck.getDeck().size() >= 2) {
                        user.split(hand, dealer.takeCard(), dealer.takeCard());
                    } else {
                        out.println("Splitting is not permitted here.");
                    }
                } else if ("SURR".equals(normalized)) {
                    if ((config.earlySurrender() || config.lateSurrender())
                            && hands.size() == 1 && hand.getHand().size() == 2 && !hand.isFromSplit()) {
                        netWinnings -= 0.5 * hand.getBet();
                        hands.clear();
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

    /**
     * Determines the optimal move ({@code "H"}, {@code "S"}, {@code "D"}, {@code "SPLIT"}, or {@code "SURR"})
     * for the given hand using the active {@link BlackjackStrategyLoader} and {@link GameConfig}.
     *
     * @param hand          current player hand
     * @param numHands      total hands currently held by the player
     * @param upcardKey     dealer upcard rank string ({@code "1"}–{@code "10"})
     * @param trueCount     current true count
     * @param cardsLeft     cards remaining in the shoe
     * @return optimal action code
     */
    public String recommendOptimalMove(Hand hand, int numHands, String upcardKey, int trueCount, int cardsLeft) {
        int upcard;
        try {
            upcard = Integer.parseInt(upcardKey);
        } catch (NumberFormatException e) {
            upcard = 0;
        }
        int score = hand.getScore();

        boolean canSplit = hand.getHand().size() == 2
                && hand.getCard() != null && hand.getHole() != null
                && (config.strictRankSplit()
                    ? hand.getCard().rank.equals(hand.getHole().rank)
                    : hand.getCard().getRank() == hand.getHole().getRank())
                && (!hand.isSplitAces() || config.resplitAces())
                && (config.maxSplits() <= 0 || numHands < config.maxSplits())
                && cardsLeft >= 2;

        // 1. Surrender (never surrender a pair scheduled to split)
        if ((config.earlySurrender() || config.lateSurrender())
                && numHands == 1 && hand.getHand().size() == 2 && !hand.isFromSplit() && !hand.isSoft()) {
            boolean scheduledToSplit = canSplit && strategy.shouldSplitFast(upcard, hand.getCard().getRank());
            if (!scheduledToSplit && strategy.shouldSurrenderFast(upcard, score)) {
                return "SURR";
            }
        }

        // 2. Pair splitting (including True Count split deviations like 10,10 vs 5/6)
        if (canSplit) {
            byte splitDev = strategy.lookupDeviationFast(upcard, score, trueCount);
            if (splitDev == BlackjackStrategyLoader.ACTION_SPLIT
                    || strategy.shouldSplitFast(upcard, hand.getCard().getRank())) {
                return "SPLIT";
            }
        }

        // 3. Soft or Hard strategy (with True Count deviations for hard totals)
        byte action = BlackjackStrategyLoader.ACTION_NONE;
        if (hand.isSoft()) {
            int nonAce = 0;
            boolean skipped = false;
            for (Card c : hand.getHand()) {
                if (c.getRank() == 1 && !skipped) {
                    skipped = true;
                    continue;
                }
                nonAce += c.getRank();
            }
            if (nonAce == 1) {
                action = BlackjackStrategyLoader.ACTION_HIT;
            } else {
                action = strategy.lookupSoftFast(upcard, nonAce);
            }
        } else {
            action = strategy.lookupDeviationFast(upcard, score, trueCount);
            if (action == BlackjackStrategyLoader.ACTION_SPLIT) {
                action = BlackjackStrategyLoader.ACTION_STAND;
            }
            if (action == BlackjackStrategyLoader.ACTION_NONE) {
                action = strategy.lookupHardFast(upcard, score);
            }
        }

        if (action == BlackjackStrategyLoader.ACTION_NONE || action == BlackjackStrategyLoader.ACTION_UNKNOWN) {
            action = (score >= 17) ? BlackjackStrategyLoader.ACTION_STAND : BlackjackStrategyLoader.ACTION_HIT;
        }
        if (action == BlackjackStrategyLoader.ACTION_DOUBLE) {
            boolean canDouble = hand.getHand().size() == 2
                    && (!hand.isFromSplit() || config.doubleAfterSplit())
                    && (!hand.isSplitAces() || config.hitSplitAces())
                    && config.doubleRule().isAllowed(hand);
            if (!canDouble) {
                action = (score >= 18) ? BlackjackStrategyLoader.ACTION_STAND : BlackjackStrategyLoader.ACTION_HIT;
            }
        }
        String move = BlackjackStrategyLoader.decodeAction(action);
        return move != null ? move : (score >= 17 ? "S" : "H");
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
            if (guessedRc == dealer.runningCount) {
                correctCountQuizzes++;
                out.println("Exact Running Count! (" + dealer.runningCount + ", TC: " + dealer.getTrueCount() + ")");
            } else {
                out.println("Actual Running Count: " + dealer.runningCount + " (TC: " + dealer.getTrueCount() + ")");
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

    /**
     * Returns total playing decisions evaluated during the session.
     *
     * @return total playing decisions evaluated during the session
     */
    public int getTotalDecisions() { return totalDecisions; }

    /**
     * Returns number of optimal playing decisions made.
     *
     * @return number of optimal playing decisions made
     */
    public int getCorrectDecisions() { return correctDecisions; }

    /**
     * Returns total running-count quizzes answered.
     *
     * @return total running-count quizzes answered
     */
    public int getCountQuizzes() { return countQuizzes; }

    /**
     * Returns number of exact running-count quiz answers.
     *
     * @return number of exact running-count quiz answers
     */
    public int getCorrectCountQuizzes() { return correctCountQuizzes; }

    /**
     * Returns cumulative net winnings from the training session.
     *
     * @return cumulative net winnings from the training session
     */
    public double getNetWinnings() { return netWinnings; }

    /**
     * Returns total rounds completed in the session.
     *
     * @return total rounds completed in the session
     */
    public int getRoundsPlayed() { return roundsPlayed; }
}
