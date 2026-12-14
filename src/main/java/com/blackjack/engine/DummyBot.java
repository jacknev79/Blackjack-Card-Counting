package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Hand;
import com.blackjack.strategy.BlackjackStrategyLoader;
import com.blackjack.strategy.CasualPolicy;
import com.blackjack.strategy.StrategyEngine;

import java.util.random.RandomGenerator;

/**
 * Non-counting Blackjack bot that simulates casual players at the table.
 * Composes a {@link CasualPolicy} for pseudo-random wagering/deviations and delegates
 * basic-strategy decisions to {@link StrategyEngine} with {@code useDeviations = false}.
 */
public final class DummyBot extends BlackjackBot {
    private static final double DEFAULT_RANDOM_PLAY_PROBABILITY = 0.25;
    private static final int MAX_SPLIT_HANDS = 4;

    private final CasualPolicy casualPolicy;

    public DummyBot() {
        this(-1, null, DEFAULT_RANDOM_PLAY_PROBABILITY, BlackjackStrategyLoader.getInstance());
    }

    public DummyBot(int id) {
        this(id, null, DEFAULT_RANDOM_PLAY_PROBABILITY, BlackjackStrategyLoader.getInstance());
    }

    public DummyBot(int id, double randomPlayProbability) {
        this(id, null, randomPlayProbability, BlackjackStrategyLoader.getInstance());
    }

    public DummyBot(int id, RandomGenerator random, double randomPlayProbability) {
        this(id, random, randomPlayProbability, BlackjackStrategyLoader.getInstance());
    }

    public DummyBot(int id, RandomGenerator random, double randomPlayProbability, BlackjackStrategyLoader strategy) {
        this(normalizeId(id), validateProbability(randomPlayProbability), new CasualPolicy(random, randomPlayProbability), strategy);
    }

    private DummyBot(int normalizedId, double unusedValidatedProb, CasualPolicy policy, BlackjackStrategyLoader strategy) {
        super(normalizedId, "DummyBot" + normalizedId, strategy, policy);
        this.casualPolicy = policy;
    }

    private static int normalizeId(int id) {
        return id < 0 ? id : (id == 0 ? -1 : -id);
    }

    private static double validateProbability(double randomPlayProbability) {
        if (randomPlayProbability < 0.0 || randomPlayProbability > 1.0) {
            throw new IllegalArgumentException("randomPlayProbability must be between 0.0 and 1.0");
        }
        return randomPlayProbability;
    }

    @Override
    public boolean isCountingBot() {
        return false;
    }

    @Override
    public void play(Dealer dealer) {
        int upcard = dealer.upCard();
        GameConfig config = dealer.getConfig();

        for (int i = 0; i < getHandCount(); i++) {
            Hand hand = getHand(i);

            while (hand.getScore() < 21) {
                if (hand.isSplitAces() && !config.hitSplitAces()) {
                    if (config.resplitAces() && canSplit(hand, dealer)) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        hand = getHand(i);
                        continue;
                    }
                    break;
                }

                if (casualPolicy.shouldPlayRandomly()) {
                    byte randomAction = chooseRandomMove(hand, dealer);
                    if (randomAction == BlackjackStrategyLoader.ACTION_SPLIT) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        hand = getHand(i);
                        continue;
                    }
                    if (!executeAction(hand, dealer, randomAction, config)) {
                        break;
                    }
                    continue;
                }

                // Basic strategy ONLY — delegates to StrategyEngine with useDeviations = false
                byte action = StrategyEngine.recommendAction(
                        strategy(), hand, upcard, 0, canSplit(hand, dealer), false);
                if (action == BlackjackStrategyLoader.ACTION_SPLIT) {
                    split(hand, dealer.takeCard(), dealer.takeCard());
                    hand = getHand(i);
                    continue;
                }
                if (!executeAction(hand, dealer, action, config)) {
                    break;
                }
            }
        }
    }

    private byte chooseRandomMove(Hand hand, Dealer dealer) {
        boolean canDouble = canDoubleHand(hand, dealer.getConfig());
        boolean canSplitNow = canSplit(hand, dealer);
        int count = 2 + (canDouble ? 1 : 0) + (canSplitNow ? 1 : 0);
        int choice = casualPolicy.chooseRandomIndex(count);
        if (choice == 0) return BlackjackStrategyLoader.ACTION_HIT;
        if (choice == 1) return BlackjackStrategyLoader.ACTION_STAND;
        if (choice == 2) return canDouble ? BlackjackStrategyLoader.ACTION_DOUBLE : BlackjackStrategyLoader.ACTION_SPLIT;
        return BlackjackStrategyLoader.ACTION_SPLIT;
    }

    @Override
    protected boolean canSplit(Hand hand, Dealer dealer) {
        GameConfig config = dealer.getConfig();
        int effectiveMaxSplits = (config.maxSplits() > 0)
                ? Math.min(MAX_SPLIT_HANDS, config.maxSplits())
                : MAX_SPLIT_HANDS;
        return isSplittable(hand, config)
                && getHandCount() < effectiveMaxSplits
                && dealer.getCardsRemaining() >= 2;
    }

    @Override
    public void checkSurrender(Dealer dealer) {
        if (getHandCount() == 0) return;
        if (casualPolicy.shouldPlayRandomly()) {
            return;
        }
        super.checkSurrender(dealer);
    }
}
