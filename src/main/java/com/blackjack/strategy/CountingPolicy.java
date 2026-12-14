package com.blackjack.strategy;

import com.blackjack.config.GameConfig;

/**
 * Card-counting betting policy using {@link GameConfig.BetSpread}, {@link GameConfig.CoverRules},
 * and table-max clamping, taking insurance at {@code trueCount >= 3}.
 */
public final class CountingPolicy implements BettingPolicy {
    /** Shared stateless singleton instance. */
    public static final CountingPolicy INSTANCE = new CountingPolicy();

    private CountingPolicy() {}

    @Override
    public int chooseBet(GameConfig config, int trueCount, int lastRoundBet, double lastRoundNet) {
        int targetBet = config.betSpread().betForTrueCount(trueCount);
        int coveredBet = config.coverRules().applyBetCover(targetBet, lastRoundBet, lastRoundNet);
        return config.applyTableMax(coveredBet);
    }

    @Override
    public boolean takeInsurance(GameConfig config, int trueCount) {
        if (config.coverRules().noInsurance()) {
            return false;
        }
        return config.deviations().shouldTakeInsurance(config.hitSoft17(), trueCount);
    }
}
