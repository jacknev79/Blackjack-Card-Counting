package com.blackjack.strategy;

import com.blackjack.config.GameConfig;

import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Casual non-counting betting policy that selects wagers and insurance pseudo-randomly
 * independent of the shoe's true count.
 */
public final class CasualPolicy implements BettingPolicy {
    private static final int[] BET_OPTIONS = {25, 25, 50, 50, 75, 100, 150};

    private final RandomGenerator random;
    private final double randomPlayProbability;

    public CasualPolicy(RandomGenerator random, double randomPlayProbability) {
        this.random = random;
        this.randomPlayProbability = randomPlayProbability;
    }

    public RandomGenerator rng() {
        return random != null ? random : ThreadLocalRandom.current();
    }

    public boolean shouldPlayRandomly() {
        return rng().nextDouble() < randomPlayProbability;
    }

    @Override
    public int chooseBet(GameConfig config, int trueCount, int lastRoundBet, double lastRoundNet) {
        int rawBet = BET_OPTIONS[rng().nextInt(BET_OPTIONS.length)];
        return config.applyTableMax(rawBet);
    }

    @Override
    public boolean takeInsurance(GameConfig config, int trueCount) {
        return rng().nextDouble() < (randomPlayProbability * 0.5);
    }
}
