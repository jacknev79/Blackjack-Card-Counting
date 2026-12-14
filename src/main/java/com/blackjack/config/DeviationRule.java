package com.blackjack.config;

import java.util.Locale;

/**
 * Immutable representation of a single True Count (or Running Count for unbalanced systems)
 * Blackjack strategy deviation rule across hard hands, soft hands, pairs, surrender, or insurance.
 *
 * @param category     decision category ({@link HandCategory#HARD}, {@link HandCategory#SOFT},
 *                     {@link HandCategory#PAIR}, {@link HandCategory#SURRENDER}, or {@link HandCategory#INSURANCE})
 * @param playerKey    category-specific player key: hard total ({@code 4..21}), soft non-Ace total ({@code 2..9}),
 *                     pair rank ({@code 1..10}), surrender hard total ({@code 4..20}), or {@code 0} for insurance
 * @param dealerUpcard dealer upcard rank ({@code 1..10}, where {@code 1} represents Ace)
 * @param comparison   threshold comparison direction ({@link Comparison#AT_OR_ABOVE} or {@link Comparison#AT_OR_BELOW})
 * @param threshold    signed integer count threshold
 * @param action       deviated action to take when {@code comparison.matches(trueCount)} holds
 * @param ruleScope    table soft-17 rule scope ({@link RuleScope#ANY}, {@link RuleScope#S17_ONLY}, or {@link RuleScope#H17_ONLY})
 */
public record DeviationRule(
        HandCategory category,
        int playerKey,
        int dealerUpcard,
        Comparison comparison,
        int threshold,
        DeviationAction action,
        RuleScope ruleScope
) {
    /**
     * Category of Blackjack decision governed by a {@link DeviationRule}.
     */
    public enum HandCategory {
        /** Hard total ({@code playerKey} in {@code 4..21}). */
        HARD,
        /** Soft hand ({@code playerKey} = non-Ace card sum in {@code 2..9}, corresponding to Soft {@code 13..20}). */
        SOFT,
        /** Two-card splittable pair ({@code playerKey} = pair card rank in {@code 1..10}). */
        PAIR,
        /** Initial two-card hard surrender decision ({@code playerKey} = hard total in {@code 4..20}). */
        SURRENDER,
        /** Dealer Ace insurance side-bet decision ({@code playerKey = 0}, {@code dealerUpcard = 1}). */
        INSURANCE
    }

    /**
     * Count comparison operator evaluated against the integer True Count (or KO Running Count).
     */
    public enum Comparison {
        /** Triggers when {@code count >= threshold}. */
        AT_OR_ABOVE(">="),
        /** Triggers when {@code count <= threshold}. */
        AT_OR_BELOW("<=");

        private final String operator;

        Comparison(String operator) {
            this.operator = operator;
        }

        public String operator() {
            return operator;
        }

        public boolean matches(int count) {
            return switch (this) {
                case AT_OR_ABOVE -> count >= thresholdFallback();
                case AT_OR_BELOW -> count <= thresholdFallback();
            };
        }

        private int thresholdFallback() {
            throw new UnsupportedOperationException("Use matches(count, threshold)");
        }

        public boolean matches(int count, int threshold) {
            return switch (this) {
                case AT_OR_ABOVE -> count >= threshold;
                case AT_OR_BELOW -> count <= threshold;
            };
        }
    }

    /**
     * Target action prescribed when a deviation rule triggers.
     */
    public enum DeviationAction {
        HIT("H"),
        STAND("S"),
        DOUBLE("D"),
        SPLIT("SPLIT"),
        DONT_SPLIT("NOSPLIT"),
        SURRENDER("SURR"),
        DONT_SURRENDER("NOSURR"),
        INSURE("INS"),
        DONT_INSURE("NOINS");

        private final String token;

        DeviationAction(String token) {
            this.token = token;
        }

        public String token() {
            return token;
        }
    }

    /**
     * Optional dealer Soft-17 rule filter determining when a deviation rule is active.
     */
    public enum RuleScope {
        /** Active under both S17 and H17 table configurations. */
        ANY,
        /** Active only when Dealer Stands on Soft 17 ({@code !config.hitSoft17()}). */
        S17_ONLY,
        /** Active only when Dealer Hits Soft 17 ({@code config.hitSoft17()}). */
        H17_ONLY;

        public boolean appliesTo(boolean hitSoft17) {
            return switch (this) {
                case ANY -> true;
                case S17_ONLY -> !hitSoft17;
                case H17_ONLY -> hitSoft17;
            };
        }
    }

    public DeviationRule {
        if (category == null) {
            throw new IllegalArgumentException("Deviation category must not be null");
        }
        if (comparison == null) {
            throw new IllegalArgumentException("Deviation comparison must not be null");
        }
        if (action == null) {
            throw new IllegalArgumentException("Deviation action must not be null");
        }
        if (ruleScope == null) {
            ruleScope = RuleScope.ANY;
        }

        switch (category) {
            case INSURANCE -> {
                if (playerKey != 0 || dealerUpcard != 1) {
                    throw new IllegalArgumentException("INSURANCE deviation requires playerKey=0 and dealerUpcard=1");
                }
                if (action != DeviationAction.INSURE && action != DeviationAction.DONT_INSURE) {
                    throw new IllegalArgumentException("INSURANCE deviation requires INSURE or DONT_INSURE action, got: " + action);
                }
            }
            case HARD -> {
                validateUpcard(dealerUpcard);
                if (playerKey < 4 || playerKey > 21) {
                    throw new IllegalArgumentException("HARD deviation player total must be in 4..21, got: " + playerKey);
                }
                if (action != DeviationAction.HIT && action != DeviationAction.STAND && action != DeviationAction.DOUBLE) {
                    throw new IllegalArgumentException("HARD deviation requires H, S, or D action, got: " + action);
                }
            }
            case SOFT -> {
                validateUpcard(dealerUpcard);
                if (playerKey < 2 || playerKey > 9) {
                    throw new IllegalArgumentException("SOFT deviation non-Ace value must be in 2..9 (Soft 13..20), got: " + playerKey);
                }
                if (action != DeviationAction.HIT && action != DeviationAction.STAND && action != DeviationAction.DOUBLE) {
                    throw new IllegalArgumentException("SOFT deviation requires H, S, or D action, got: " + action);
                }
            }
            case PAIR -> {
                validateUpcard(dealerUpcard);
                if (playerKey < 1 || playerKey > 10) {
                    throw new IllegalArgumentException("PAIR deviation rank must be in 1..10, got: " + playerKey);
                }
                if (action != DeviationAction.SPLIT && action != DeviationAction.DONT_SPLIT) {
                    throw new IllegalArgumentException("PAIR deviation requires SPLIT or NOSPLIT action, got: " + action);
                }
            }
            case SURRENDER -> {
                validateUpcard(dealerUpcard);
                if (playerKey < 4 || playerKey > 20) {
                    throw new IllegalArgumentException("SURRENDER deviation player total must be in 4..20, got: " + playerKey);
                }
                if (action != DeviationAction.SURRENDER && action != DeviationAction.DONT_SURRENDER) {
                    throw new IllegalArgumentException("SURRENDER deviation requires SURR or NOSURR action, got: " + action);
                }
            }
        }
    }

    private static void validateUpcard(int dealerUpcard) {
        if (dealerUpcard < 1 || dealerUpcard > 10) {
            throw new IllegalArgumentException("Dealer upcard must be in 1..10 (1 = Ace), got: " + dealerUpcard);
        }
    }

    /**
     * Convenience constructor defaulting {@link RuleScope} to {@link RuleScope#ANY}.
     */
    public DeviationRule(
            HandCategory category,
            int playerKey,
            int dealerUpcard,
            Comparison comparison,
            int threshold,
            DeviationAction action
    ) {
        this(category, playerKey, dealerUpcard, comparison, threshold, action, RuleScope.ANY);
    }

    /**
     * Returns {@code true} if this deviation triggers at the given integer count.
     */
    public boolean matchesCount(int trueCount) {
        return comparison.matches(trueCount, threshold);
    }

    /**
     * Formats this rule in canonical DSL syntax (e.g. {@code "16v10>=0:S"} or {@code "11vA>=1:D [S17]"}).
     */
    public String toCanonicalString() {
        String scopeSuffix = switch (ruleScope) {
            case ANY -> "";
            case S17_ONLY -> " [S17]";
            case H17_ONLY -> " [H17]";
        };
        if (category == HandCategory.INSURANCE) {
            if (action == DeviationAction.INSURE) {
                return "INS" + comparison.operator() + threshold + scopeSuffix;
            }
            return "INS" + comparison.operator() + threshold + ":" + action.token() + scopeSuffix;
        }
        String upStr = dealerUpcard == 1 ? "A" : String.valueOf(dealerUpcard);
        String handStr = switch (category) {
            case HARD, SURRENDER -> String.valueOf(playerKey);
            case SOFT -> "A," + playerKey;
            case PAIR -> {
                String r = playerKey == 1 ? "A" : String.valueOf(playerKey);
                yield r + "," + r;
            }
            case INSURANCE -> "INS";
        };
        return handStr.toUpperCase(Locale.ROOT) + "v" + upStr + comparison.operator() + threshold + ":" + action.token() + scopeSuffix;
    }
}
