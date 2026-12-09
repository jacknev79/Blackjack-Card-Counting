package com.blackjack.strategy;

import com.blackjack.config.GameConfig;

/**
 * Pluggable wagering and insurance policy composed into automated table seats.
 */
public interface BettingPolicy {
    /**
     * Computes the pre-deal wager for the upcoming round.
     *
     * @param config       active table configuration
     * @param trueCount    current pre-deal true count
     * @param lastRoundBet wager placed in the previous round ({@code 0} if first round)
     * @param lastRoundNet net profit/loss from the previous round
     * @return clamped wager amount
     */
    int chooseBet(GameConfig config, int trueCount, int lastRoundBet, double lastRoundNet);

    /**
     * Decides whether to purchase Insurance when the dealer shows an Ace.
     *
     * @param config    active table configuration
     * @param trueCount current true count
     * @return {@code true} to take insurance
     */
    boolean takeInsurance(GameConfig config, int trueCount);
}
