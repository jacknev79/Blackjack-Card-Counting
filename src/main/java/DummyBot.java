import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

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

    private final RandomGenerator random;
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
    public DummyBot(int id, RandomGenerator random, double randomPlayProbability) {
        // Ensure botId is always negative so Game.printFinalStats() excludes dummy bots
        super(id < 0 ? id : (id == 0 ? -1 : -id));
        if (randomPlayProbability < 0.0 || randomPlayProbability > 1.0) {
            throw new IllegalArgumentException("randomPlayProbability must be between 0.0 and 1.0");
        }
        this.random = random;
        this.randomPlayProbability = randomPlayProbability;
        this.name = "DummyBot" + getBotId();
    }

    private RandomGenerator rng() {
        return random != null ? random : ThreadLocalRandom.current();
    }

    private boolean shouldPlayRandomly() {
        return rng().nextDouble() < randomPlayProbability;
    }

    @Override
    public void play(Dealer dealer) {
        int upcard = dealer.upCard();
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
                    byte randomAction = chooseRandomMove(hand, dealer);
                    if (randomAction == BlackjackStrategyLoader.ACTION_SPLIT) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        hand = hands.get(i);
                        continue;
                    }
                    if (!executeMove(hand, dealer, randomAction)) {
                        break;
                    }
                    continue;
                }

                // Basic strategy ONLY — never consults strategy.getDeviationStrategies()
                if (canSplit(hand, dealer) && strategy.shouldSplitFast(upcard, hand.getCard().getRank())) {
                    split(hand, dealer.takeCard(), dealer.takeCard());
                    hand = hands.get(i);
                    continue;
                }

                byte action = lookupBasicStrategyMove(hand, upcard);
                if (!executeMove(hand, dealer, action)) {
                    break;
                }
            }
        }
    }

    private byte chooseRandomMove(Hand hand, Dealer dealer) {
        boolean canDouble = canDoubleHand(hand, dealer.getConfig());
        boolean canSplitNow = canSplit(hand, dealer);
        int count = 2 + (canDouble ? 1 : 0) + (canSplitNow ? 1 : 0);
        int choice = rng().nextInt(count);
        if (choice == 0) return BlackjackStrategyLoader.ACTION_HIT;
        if (choice == 1) return BlackjackStrategyLoader.ACTION_STAND;
        if (choice == 2) return canDouble ? BlackjackStrategyLoader.ACTION_DOUBLE : BlackjackStrategyLoader.ACTION_SPLIT;
        return BlackjackStrategyLoader.ACTION_SPLIT;
    }

    private byte lookupBasicStrategyMove(Hand hand, int upcard) {
        byte action = BlackjackStrategyLoader.ACTION_NONE;

        if (isSoft(hand)) {
            int scoreWithoutFirstAce = getScoresExceptFirstAce(hand);
            if (scoreWithoutFirstAce == 1) {
                action = BlackjackStrategyLoader.ACTION_HIT;
            } else if (scoreWithoutFirstAce >= 2 && scoreWithoutFirstAce <= 9) {
                action = strategy.lookupSoftFast(upcard, scoreWithoutFirstAce);
            }
        } else {
            action = strategy.lookupHardFast(upcard, hand.getScore());
        }

        if (action == BlackjackStrategyLoader.ACTION_NONE) {
            action = (hand.getScore() >= 17) ? BlackjackStrategyLoader.ACTION_STAND : BlackjackStrategyLoader.ACTION_HIT;
        }
        return action;
    }

    /**
     * Executes Hit, Stand, or Double.
     *
     * @return true if the hand should continue taking actions, false if the turn for this hand ends.
     */
    private boolean executeMove(Hand hand, Dealer dealer, byte action) {
        if (action == BlackjackStrategyLoader.ACTION_STAND) {
            return false;
        } else if (action == BlackjackStrategyLoader.ACTION_HIT) {
            Card card = dealer.takeCard();
            if (card == null) {
                return false;
            }
            hand.hit(card);
            return true;
        } else if (action == BlackjackStrategyLoader.ACTION_DOUBLE) {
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
