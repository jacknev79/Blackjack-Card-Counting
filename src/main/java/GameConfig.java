public record GameConfig(
        int numPlayers,
        int numDummy,
        double deckPenetrationPct,
        int shoeSize,
        int numGames,
        boolean earlySurrender,
        boolean lateSurrender,
        boolean hitSoft17,
        boolean doubleAfterSplit,
        int maxSplits,
        boolean resplitAces,
        boolean hitSplitAces,
        boolean strictRankSplit,
        DoubleRule doubleRule,
        BlackjackPayout blackjackPayout,
        int burnCards,
        boolean csm
) {
    public enum DoubleRule {
        ANY("any"),
        NINE_TO_ELEVEN("9-11"),
        TEN_TO_ELEVEN("10-11");

        private final String cliValue;

        DoubleRule(String cliValue) {
            this.cliValue = cliValue;
        }

        public String cliValue() {
            return cliValue;
        }

        public boolean isAllowed(Hand hand) {
            if (hand == null) return false;
            return switch (this) {
                case ANY -> true;
                case NINE_TO_ELEVEN -> !hand.isSoft() && hand.getScore() >= 9 && hand.getScore() <= 11;
                case TEN_TO_ELEVEN -> !hand.isSoft() && (hand.getScore() == 10 || hand.getScore() == 11);
            };
        }

        public static DoubleRule fromCli(String value) {
            if (value == null) {
                throw new IllegalArgumentException("Double rule must not be null");
            }
            return switch (value.trim().toLowerCase()) {
                case "any" -> ANY;
                case "9-11" -> NINE_TO_ELEVEN;
                case "10-11" -> TEN_TO_ELEVEN;
                default -> throw new IllegalArgumentException("Invalid --double-on value: " + value + " (expected any, 9-11, or 10-11)");
            };
        }
    }

    public enum BlackjackPayout {
        THREE_TO_TWO(1.5, "3:2"),
        SIX_TO_FIVE(1.2, "6:5"),
        ONE_TO_ONE(1.0, "1:1");

        private final double multiplier;
        private final String label;

        BlackjackPayout(double multiplier, String label) {
            this.multiplier = multiplier;
            this.label = label;
        }

        public double multiplier() {
            return multiplier;
        }

        public String label() {
            return label;
        }

        public static BlackjackPayout fromCli(String value) {
            if (value == null) {
                throw new IllegalArgumentException("Blackjack payout must not be null");
            }
            return switch (value.trim()) {
                case "3:2" -> THREE_TO_TWO;
                case "6:5" -> SIX_TO_FIVE;
                case "1:1" -> ONE_TO_ONE;
                default -> throw new IllegalArgumentException("Invalid --bj-payout value: " + value + " (expected 3:2, 6:5, or 1:1)");
            };
        }
    }

    public GameConfig {
        if (doubleRule == null) {
            doubleRule = DoubleRule.ANY;
        }
        if (blackjackPayout == null) {
            blackjackPayout = BlackjackPayout.THREE_TO_TWO;
        }
    }

    public GameConfig(
            int numPlayers,
            int numDummy,
            double deckPenetrationPct,
            int shoeSize,
            int numGames,
            boolean earlySurrender,
            boolean lateSurrender,
            boolean hitSoft17
    ) {
        this(
                numPlayers,
                numDummy,
                deckPenetrationPct,
                shoeSize,
                numGames,
                earlySurrender,
                lateSurrender,
                hitSoft17,
                false,
                0,
                false,
                false,
                false,
                DoubleRule.ANY,
                BlackjackPayout.THREE_TO_TWO,
                0,
                false
        );
    }

    /**
     * Number of remaining cards at which the cut card stops further rounds.
     * For example, 75% penetration on a 6-deck shoe (312 cards) leaves a 78-card cut card.
     */
    public int cutCardThreshold() {
        int totalCards = shoeSize * 52;
        double clampedPct = Math.max(0.0, Math.min(100.0, deckPenetrationPct));
        return (int) Math.round(totalCards * (1.0 - clampedPct / 100.0));
    }
}