import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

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
        boolean csm,
        BetSpread betSpread,
        int tableMax,
        Double bankroll,
        Long seed,
        CoverRules coverRules
) {
    public record CoverRules(
            boolean noSplitTens,
            boolean noInsurance,
            double maxBetJumpMultiplier,
            boolean noRaiseAfterLoss,
            boolean noDropAfterWin
    ) {
        public static final CoverRules NONE = new CoverRules(false, false, 0.0, false, false);

        public CoverRules {
            if (Double.isNaN(maxBetJumpMultiplier) || Double.isInfinite(maxBetJumpMultiplier)
                    || maxBetJumpMultiplier < 0.0
                    || (maxBetJumpMultiplier > 0.0 && maxBetJumpMultiplier < 1.0)) {
                throw new IllegalArgumentException("--max-bet-jump must be 0 (off) or >= 1.0");
            }
        }

        public boolean anyEnabled() {
            return noSplitTens || noInsurance || maxBetJumpMultiplier > 0.0 || noRaiseAfterLoss || noDropAfterWin;
        }

        public int applyBetCover(int targetBet, int lastRoundBet, double lastRoundNet) {
            if (lastRoundBet <= 0) {
                return targetBet;
            }
            int bet = targetBet;
            if (noRaiseAfterLoss && lastRoundNet < 0.0 && bet > lastRoundBet) {
                bet = lastRoundBet;
            }
            if (noDropAfterWin && lastRoundNet > 0.0 && bet < lastRoundBet) {
                bet = lastRoundBet;
            }
            if (maxBetJumpMultiplier > 0.0) {
                int maxAllowed = Math.max(1, (int) Math.floor(lastRoundBet * maxBetJumpMultiplier));
                if (bet > maxAllowed) {
                    bet = maxAllowed;
                }
            }
            return bet;
        }

        public String describe() {
            if (!anyEnabled()) return "none";
            StringBuilder sb = new StringBuilder();
            if (noSplitTens) sb.append("no-split-tens, ");
            if (noInsurance) sb.append("no-insurance, ");
            if (maxBetJumpMultiplier > 0.0) sb.append("max-bet-jump=").append(maxBetJumpMultiplier).append("x, ");
            if (noRaiseAfterLoss) sb.append("no-raise-after-loss, ");
            if (noDropAfterWin) sb.append("no-drop-after-win, ");
            sb.setLength(sb.length() - 2);
            return sb.toString();
        }
    }
    public record BetSpread(
            int minBet,
            int betPerTc,
            int maxBet,
            NavigableMap<Integer, Integer> explicitRamp
    ) {
        public static final BetSpread DEFAULT = new BetSpread(25, 100, 0, null);

        public BetSpread {
            if (minBet <= 0) {
                throw new IllegalArgumentException("minBet must be > 0");
            }
            if (betPerTc < 0) {
                throw new IllegalArgumentException("betPerTc must be >= 0");
            }
            if (maxBet < 0) {
                throw new IllegalArgumentException("maxBet must be >= 0");
            }
            if (maxBet > 0 && maxBet < minBet) {
                throw new IllegalArgumentException("maxBet must be >= minBet when set");
            }
            if (explicitRamp != null) {
                if (explicitRamp.isEmpty()) {
                    throw new IllegalArgumentException("explicitRamp must not be empty");
                }
                TreeMap<Integer, Integer> copy = new TreeMap<>();
                for (Map.Entry<Integer, Integer> entry : explicitRamp.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                        throw new IllegalArgumentException("Ramp entries must have positive integer bets");
                    }
                    copy.put(entry.getKey(), entry.getValue());
                }
                explicitRamp = Collections.unmodifiableNavigableMap(copy);
            }
        }

        public static BetSpread linear(int minBet, int betPerTc, int maxBet) {
            return new BetSpread(minBet, betPerTc, maxBet, null);
        }

        public static BetSpread parseRamp(String rampSpec) {
            if (rampSpec == null || rampSpec.isBlank()) {
                throw new IllegalArgumentException("--ramp must not be empty (expected format e.g. \"0:25,1:100,2:200\")");
            }
            TreeMap<Integer, Integer> map = new TreeMap<>();
            String[] pairs = rampSpec.split(",");
            for (String rawPair : pairs) {
                String pair = rawPair.trim();
                String[] kv = pair.split(":");
                if (kv.length != 2) {
                    throw new IllegalArgumentException("Invalid --ramp entry: \"" + pair + "\" (expected tc:bet)");
                }
                int tc;
                int bet;
                try {
                    tc = Integer.parseInt(kv[0].trim());
                    bet = Integer.parseInt(kv[1].trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid integer in --ramp entry: \"" + pair + "\"");
                }
                if (bet <= 0) {
                    throw new IllegalArgumentException("Bet in --ramp must be > 0: \"" + pair + "\"");
                }
                map.put(tc, bet);
            }
            int minBet = map.firstEntry().getValue();
            return new BetSpread(minBet, 0, 0, map);
        }

        public int betForTrueCount(int trueCount) {
            if (explicitRamp != null) {
                Map.Entry<Integer, Integer> floor = explicitRamp.floorEntry(trueCount);
                if (floor == null) {
                    return explicitRamp.firstEntry().getValue();
                }
                return floor.getValue();
            }
            int bet = (trueCount <= 0) ? minBet : (betPerTc * trueCount);
            if (bet < minBet) {
                bet = minBet;
            }
            if (maxBet > 0 && bet > maxBet) {
                bet = maxBet;
            }
            return bet;
        }

        public String describe() {
            if (explicitRamp != null) {
                StringBuilder sb = new StringBuilder("ramp[");
                boolean first = true;
                for (Map.Entry<Integer, Integer> e : explicitRamp.entrySet()) {
                    if (!first) sb.append(",");
                    sb.append(e.getKey()).append(":").append(e.getValue());
                    first = false;
                }
                sb.append("]");
                return sb.toString();
            }
            return "min=" + minBet + ", step=" + betPerTc + "/TC, max=" + (maxBet == 0 ? "uncapped" : maxBet);
        }
    }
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
        if (betSpread == null) {
            betSpread = BetSpread.DEFAULT;
        }
        if (coverRules == null) {
            coverRules = CoverRules.NONE;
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
                false,
                BetSpread.DEFAULT,
                0,
                null,
                null,
                CoverRules.NONE
        );
    }

    public GameConfig(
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
        this(
                numPlayers,
                numDummy,
                deckPenetrationPct,
                shoeSize,
                numGames,
                earlySurrender,
                lateSurrender,
                hitSoft17,
                doubleAfterSplit,
                maxSplits,
                resplitAces,
                hitSplitAces,
                strictRankSplit,
                doubleRule,
                blackjackPayout,
                burnCards,
                csm,
                BetSpread.DEFAULT,
                0,
                null,
                null,
                CoverRules.NONE
        );
    }

    public GameConfig(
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
            boolean csm,
            BetSpread betSpread,
            int tableMax,
            Double bankroll,
            Long seed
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
                doubleAfterSplit,
                maxSplits,
                resplitAces,
                hitSplitAces,
                strictRankSplit,
                doubleRule,
                blackjackPayout,
                burnCards,
                csm,
                betSpread,
                tableMax,
                bankroll,
                seed,
                CoverRules.NONE
        );
    }

    public int applyTableMax(int bet) {
        if (tableMax > 0 && bet > tableMax) {
            return tableMax;
        }
        return bet;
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