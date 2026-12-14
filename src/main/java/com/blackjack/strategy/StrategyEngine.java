package com.blackjack.strategy;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Card;
import com.blackjack.model.Hand;

import java.util.ArrayList;

/**
 * Unified, stateless Blackjack decision engine shared by counting bots, casual bots,
 * and the interactive trainer. Consolidates pair-splitting, surrender, soft/hard basic strategy,
 * and True Count / Running Count deviation logic into a single authoritative implementation.
 */
public final class StrategyEngine {

    private StrategyEngine() {}

    /**
     * Sums the rank values of all cards in {@code hand} except the first Ace,
     * used as the lookup key in the soft-hand strategy table.
     *
     * @param hand soft hand to evaluate
     * @return total point value excluding the first Ace
     */
    public static int scoresExceptFirstAce(Hand hand) {
        boolean aceSkipped = false;
        int score = 0;
        ArrayList<Card> cards = hand.getHand();
        for (int i = 0; i < cards.size(); i++) {
            int rank = cards.get(i).getRank();
            if (rank == 1 && !aceSkipped) {
                aceSkipped = true;
                continue;
            }
            score += rank;
        }
        return score;
    }

    /**
     * Evaluates whether a splittable pair of {@code pairRank} against {@code upcard} should split,
     * accounting for pair deviations (both {@code SPLIT} and {@code NOSPLIT}) when {@code useDeviations} is enabled.
     */
    public static boolean shouldSplitPair(
            BlackjackStrategyLoader strategy,
            int upcard,
            int pairRank,
            int trueCount,
            boolean useDeviations
    ) {
        if (useDeviations) {
            byte pairDev = strategy.lookupPairDeviationFast(upcard, pairRank, trueCount);
            if (pairDev == BlackjackStrategyLoader.ACTION_SPLIT) {
                return true;
            }
            if (pairDev == BlackjackStrategyLoader.ACTION_DONT_SPLIT) {
                return false;
            }
        }
        return strategy.shouldSplitFast(upcard, pairRank);
    }

    /**
     * Checks whether a two-card initial hard hand should surrender under Basic Strategy only.
     */
    public static boolean shouldSurrender(
            BlackjackStrategyLoader strategy,
            Hand hand,
            int numHands,
            int upcard,
            boolean isSplittable
    ) {
        return shouldSurrender(strategy, hand, numHands, upcard, 0, isSplittable, false);
    }

    /**
     * Checks whether a two-card initial hard hand should surrender under {@code strategy},
     * optionally applying True Count surrender deviations (such as the Fabulous 4) and pair-split deviations.
     * Never surrenders soft hands, natural Blackjacks, post-split hands, or pairs scheduled to split.
     */
    public static boolean shouldSurrender(
            BlackjackStrategyLoader strategy,
            Hand hand,
            int numHands,
            int upcard,
            int trueCount,
            boolean isSplittable,
            boolean useDeviations
    ) {
        if (hand == null || numHands != 1 || hand.getHand().size() != 2
                || hand.isFromSplit() || hand.getScore() >= 21 || hand.isSoft()) {
            return false;
        }
        if (isSplittable && hand.getCard() != null
                && shouldSplitPair(strategy, upcard, hand.getCard().getRank(), trueCount, useDeviations)) {
            return false;
        }
        if (useDeviations) {
            byte surrDev = strategy.lookupSurrenderDeviationFast(upcard, hand.getScore(), trueCount);
            if (surrDev == BlackjackStrategyLoader.SURR_DEV_SURRENDER) {
                return true;
            }
            if (surrDev == BlackjackStrategyLoader.SURR_DEV_DONT_SURRENDER) {
                return false;
            }
        }
        return strategy.shouldSurrenderFast(upcard, hand.getScore());
    }

    /**
     * Recommends the next primitive action code ({@link BlackjackStrategyLoader#ACTION_HIT},
     * {@link BlackjackStrategyLoader#ACTION_STAND}, {@link BlackjackStrategyLoader#ACTION_DOUBLE},
     * {@link BlackjackStrategyLoader#ACTION_SPLIT}, or {@link BlackjackStrategyLoader#ACTION_UNKNOWN})
     * for {@code hand} using {@code strategy}.
     */
    public static byte recommendAction(
            BlackjackStrategyLoader strategy,
            Hand hand,
            int upcard,
            int trueCount,
            boolean canSplit,
            boolean useDeviations
    ) {
        int score = hand.getScore();

        // 1. Pair splitting (with optional True Count pair deviations like 10,10 vs 5/6 or NOSPLIT)
        if (canSplit && hand.getCard() != null
                && shouldSplitPair(strategy, upcard, hand.getCard().getRank(), trueCount, useDeviations)) {
            return BlackjackStrategyLoader.ACTION_SPLIT;
        }

        // 2. Soft or Hard strategy
        byte action = BlackjackStrategyLoader.ACTION_NONE;
        if (hand.isSoft()) {
            int nonAce = scoresExceptFirstAce(hand);
            if (nonAce == 1) {
                action = BlackjackStrategyLoader.ACTION_HIT;
            } else if (nonAce >= 2 && nonAce <= 9) {
                if (useDeviations) {
                    action = strategy.lookupSoftDeviationFast(upcard, nonAce, trueCount);
                }
                if (action == BlackjackStrategyLoader.ACTION_NONE) {
                    action = strategy.lookupSoftFast(upcard, nonAce);
                }
            }
        } else {
            if (useDeviations) {
                action = strategy.lookupHardDeviationFast(upcard, score, trueCount);
            }
            if (action == BlackjackStrategyLoader.ACTION_NONE) {
                action = strategy.lookupHardFast(upcard, score);
            }
        }

        // 3. Failsafe when table entry is absent
        if (action == BlackjackStrategyLoader.ACTION_NONE) {
            action = (score >= 17) ? BlackjackStrategyLoader.ACTION_STAND : BlackjackStrategyLoader.ACTION_HIT;
        }
        return action;
    }

    /**
     * Recommends the optimal human-readable action ({@code "SURR"}, {@code "SPLIT"}, {@code "H"},
     * {@code "S"}, or {@code "D"}) for the interactive trainer, accounting for surrender rules,
     * split rules, doubling restrictions, and configured True Count deviations.
     */
    public static String recommendOptimalMove(
            BlackjackStrategyLoader strategy,
            GameConfig config,
            Hand hand,
            int numHands,
            int upcard,
            int trueCount,
            int cardsLeft
    ) {
        boolean matchesPair = hand.getCard() != null && hand.getHole() != null
                && (config.strictRankSplit()
                    ? hand.getCard().getRankLabel().equals(hand.getHole().getRankLabel())
                    : hand.getCard().getRank() == hand.getHole().getRank());
        boolean isSplittable = hand.getHand().size() == 2
                && matchesPair
                && (!hand.isSplitAces() || config.resplitAces());
        boolean canSplit = isSplittable
                && (config.maxSplits() <= 0 || numHands < config.maxSplits())
                && cardsLeft >= 2;

        if ((config.earlySurrender() || config.lateSurrender())
                && shouldSurrender(strategy, hand, numHands, upcard, trueCount, canSplit, true)) {
            return "SURR";
        }

        byte action = recommendAction(strategy, hand, upcard, trueCount, canSplit, true);
        if (action == BlackjackStrategyLoader.ACTION_SPLIT) {
            return "SPLIT";
        }
        int score = hand.getScore();
        if (action == BlackjackStrategyLoader.ACTION_UNKNOWN) {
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
        String decoded = BlackjackStrategyLoader.decodeAction(action);
        return decoded != null ? decoded : (score >= 17 ? "S" : "H");
    }
}
