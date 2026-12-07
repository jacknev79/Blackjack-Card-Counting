import java.util.ArrayList;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Non-counting Blackjack bot that simulates casual players at the table.
 * Plays basic strategy most of the time with pseudo-random deviations,
 * never consults count-based deviation tables, and varies its bet size
 * pseudo-randomly independent of the true count.
 */
public class DummyBot extends BlackjackBot {
    private static final double DEFAULT_RANDOM_PLAY_PROBABILITY = 0.25;
    private static final int MAX_SPLIT_HANDS = 4;
    private static final int[] BET_OPTIONS = {25, 25, 50, 50, 75, 100, 150};

    private final Random random;
    private final double randomPlayProbability;

    /**
     * Creates a dummy bot with default ID {@code -1} and {@code 25%} random-play probability.
     */
    public DummyBot() {
        this(-1, null, DEFAULT_RANDOM_PLAY_PROBABILITY);
    }

    /**
     * Creates a dummy bot with the given ID (normalized to negative) and {@code 25%} random-play probability.
     *
     * @param id bot identifier (converted to negative if {@code >= 0})
     */
    public DummyBot(int id) {
        this(id, null, DEFAULT_RANDOM_PLAY_PROBABILITY);
    }

    /**
     * Creates a dummy bot with the given ID and custom random-play probability.
     *
     * @param id                    bot identifier (converted to negative if {@code >= 0})
     * @param randomPlayProbability probability in {@code [0.0, 1.0]} of deviating randomly from basic strategy
     */
    public DummyBot(int id, double randomPlayProbability) {
        this(id, null, randomPlayProbability);
    }

    /**
     * Creates a dummy bot with a custom RNG and random-play probability.
     *
     * @param id                    bot identifier (converted to negative if {@code >= 0})
     * @param random                optional RNG instance; uses {@link ThreadLocalRandom#current()} if {@code null}
     * @param randomPlayProbability probability in {@code [0.0, 1.0]} of deviating randomly from basic strategy
     * @throws IllegalArgumentException if {@code randomPlayProbability} is outside {@code [0.0, 1.0]}
     */
    public DummyBot(int id, Random random, double randomPlayProbability) {
        // Ensure botId is always negative so Game.printFinalStats() excludes dummy bots
        super(id < 0 ? id : (id == 0 ? -1 : -id));
        if (randomPlayProbability < 0.0 || randomPlayProbability > 1.0) {
            throw new IllegalArgumentException("randomPlayProbability must be between 0.0 and 1.0");
        }
        this.random = random;
        this.randomPlayProbability = randomPlayProbability;
        this.name = "DummyBot" + getBotId();
    }

    private Random rng() {
        return random != null ? random : ThreadLocalRandom.current();
    }

    private boolean shouldPlayRandomly() {
        return rng().nextDouble() < randomPlayProbability;
    }

    @Override
    public void play(Dealer dealer) {
        String upcardKey = String.valueOf(dealer.upCard());
        GameConfig config = dealer.getConfig();

        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);

            while (hand.getScore() < 21) {
                if (hand.isSplitAces() && !config.hitSplitAces()) {
                    if (config.resplitAces() && canSplit(hand, dealer)) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        hand = hands.get(i);
                        continue;
                    }
                    break;
                }

                if (shouldPlayRandomly()) {
                    String randomMove = chooseRandomMove(hand, dealer);
                    if ("split".equals(randomMove)) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        hand = hands.get(i);
                        continue;
                    }
                    if (!executeMove(hand, dealer, randomMove)) {
                        break;
                    }
                    continue;
                }

                // Basic strategy ONLY — never consults strategy.getDeviationStrategies()
                if (canSplit(hand, dealer)) {
                    String pairKey = String.valueOf(hand.getCard().getRank());
                    if (strategy.getSplitStrategy().get(upcardKey) != null) {
                        String decision = strategy.getSplitStrategy().get(upcardKey).get(pairKey);
                        if ("split".equalsIgnoreCase(decision)) {
                            split(hand, dealer.takeCard(), dealer.takeCard());
                            hand = hands.get(i);
                            continue;
                        }
                    }
                }

                String move = lookupBasicStrategyMove(hand, upcardKey);
                if (!executeMove(hand, dealer, move)) {
                    break;
                }
            }
        }
    }

    private String chooseRandomMove(Hand hand, Dealer dealer) {
        ArrayList<String> legalMoves = new ArrayList<>(4);
        legalMoves.add("H");
        legalMoves.add("S");
        if (canDoubleHand(hand, dealer.getConfig())) {
            legalMoves.add("D");
        }
        if (canSplit(hand, dealer)) {
            legalMoves.add("split");
        }
        return legalMoves.get(rng().nextInt(legalMoves.size()));
    }

    private String lookupBasicStrategyMove(Hand hand, String upcardKey) {
        String move = null;
        int scoreWithoutFirstAce = getScoresExceptFirstAce(hand);

        if (isSoft(hand)) {
            if (scoreWithoutFirstAce == 1) {
                move = "H";
            } else if (scoreWithoutFirstAce >= 2 && scoreWithoutFirstAce <= 9
                    && strategy.getSoftStrategy().get(upcardKey) != null) {
                move = strategy.getSoftStrategy().get(upcardKey).get(String.valueOf(scoreWithoutFirstAce));
            }
        } else {
            String scoreKey = String.valueOf(hand.getScore());
            if (strategy.getHardStrategy().get(upcardKey) != null) {
                move = strategy.getHardStrategy().get(upcardKey).get(scoreKey);
            }
        }

        if (move == null) {
            move = (hand.getScore() >= 17) ? "S" : "H";
        }
        return move;
    }

    /**
     * Executes Hit ("H"), Stand ("S"), or Double ("D").
     *
     * @return true if the hand should continue taking actions, false if the turn for this hand ends.
     */
    private boolean executeMove(Hand hand, Dealer dealer, String move) {
        if ("S".equals(move)) {
            return false;
        } else if ("H".equals(move)) {
            Card card = dealer.takeCard();
            if (card == null) {
                return false;
            }
            hand.hit(card);
            return true;
        } else if ("D".equals(move)) {
            if (canDoubleHand(hand, dealer.getConfig())) {
                Card card = dealer.takeCard();
                if (card == null) {
                    return false;
                }
                hand.hit(card);
                hand.bet *= 2;
                return false;
            } else if (hand.getScore() >= 18) {
                return false;
            } else {
                Card card = dealer.takeCard();
                if (card == null) {
                    return false;
                }
                hand.hit(card);
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean canSplit(Hand hand, Dealer dealer) {
        GameConfig config = dealer.getConfig();
        int effectiveMaxSplits = (config.maxSplits() > 0)
                ? Math.min(MAX_SPLIT_HANDS, config.maxSplits())
                : MAX_SPLIT_HANDS;
        return isSplittable(hand, config)
                && hands.size() < effectiveMaxSplits
                && dealer.deck.getDeck().size() >= 2;
    }

    @Override
    public int enterBet(int trueCount) {
        // Bet size is chosen pseudo-randomly and never depends on trueCount; capped by tableMax if configured
        int rawBet = BET_OPTIONS[rng().nextInt(BET_OPTIONS.length)];
        return strategy.getConfig().applyTableMax(rawBet);
    }

    @Override
    public boolean takeInsurance(int trueCount) {
        // Non-counting bot ignores trueCount; occasionally takes insurance pseudo-randomly
        return rng().nextDouble() < (randomPlayProbability * 0.5);
    }

    @Override
    public void checkSurrender(Dealer dealer) {
        if (hands.isEmpty()) return;
        if (shouldPlayRandomly()) {
            return;
        }
        super.checkSurrender(dealer);
    }
}
