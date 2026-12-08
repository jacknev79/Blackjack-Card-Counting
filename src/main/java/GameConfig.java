import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Immutable configuration record defining table rules, shoe parameters, bet spread,
 * anti-heat cover rules, bankroll, and optional deterministic RNG seeding.
 *
 * @param numPlayers         number of card-counting {@link BlackjackBot} seats
 * @param numDummy           number of non-counting {@link DummyBot} seats
 * @param deckPenetrationPct percentage of the shoe dealt before reshuffling ({@code (0, 100]})
 * @param shoeSize           number of 52-card decks per shoe
 * @param numGames           number of shoes (or CSM sessions) to simulate
 * @param earlySurrender     whether Early Surrender is permitted
 * @param lateSurrender      whether Late Surrender is permitted
 * @param hitSoft17          {@code true} for H17 (dealer hits Soft 17), {@code false} for S17
 * @param doubleAfterSplit   whether Double After Split (DAS) is allowed
 * @param maxSplits          maximum hands per seat after splitting ({@code 0} = unlimited)
 * @param resplitAces        whether split Aces may be resplit (RSA)
 * @param hitSplitAces       whether split Aces may receive more than one card
 * @param strictRankSplit    whether pair splitting requires identical rank strings (e.g., {@code K+K} only)
 * @param doubleRule         total restrictions for doubling down ({@code any}, {@code 9-11}, {@code 10-11})
 * @param blackjackPayout    payout ratio for natural Blackjack ({@code 3:2}, {@code 6:5}, {@code 1:1})
 * @param burnCards          number of unseen cards burned from the top of each new shoe
 * @param csm                whether Continuous Shuffling Machine mode is active
 * @param betSpread          counting-bot bet ramp configuration
 * @param tableMax           maximum single-hand wager allowed at the table ({@code 0} = uncapped)
 * @param bankroll           optional bankroll used to compute theoretical Risk of Ruin
 * @param seed               optional deterministic base RNG seed
 * @param coverRules         anti-heat / casino cover configuration
 * @param countingSystem     pluggable card-counting system (default {@link CountingSystem#HILO})
 * @param wongInTc           optional True Count threshold to enter a shoe (null = always enter)
 * @param wongOutTc          optional True Count threshold at or below which to sit out (null = never wong out)
 */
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
        CoverRules coverRules,
        CountingSystem countingSystem,
        Integer wongInTc,
        Integer wongOutTc
) {
    /**
     * Anti-heat / casino cover rules to disguise advantage play at the expense of EV.
     *
     * @param noSplitTens          suppresses {@code 10,10} vs {@code 5/6} split deviations
     * @param noInsurance          never purchases Insurance regardless of true count
     * @param maxBetJumpMultiplier caps single-round bet increases to {@code M * lastRoundBet} ({@code 0} = off)
     * @param noRaiseAfterLoss     prevents raising the bet after a losing round
     * @param noDropAfterWin       prevents lowering the bet after a winning round
     */
    public record CoverRules(
            boolean noSplitTens,
            boolean noInsurance,
            double maxBetJumpMultiplier,
            boolean noRaiseAfterLoss,
            boolean noDropAfterWin
    ) {
        /** Default cover configuration with all anti-heat rules disabled. */
        public static final CoverRules NONE = new CoverRules(false, false, 0.0, false, false);

        /**
         * Validates {@code maxBetJumpMultiplier}.
         */
        public CoverRules {
            if (Double.isNaN(maxBetJumpMultiplier) || Double.isInfinite(maxBetJumpMultiplier)
                    || maxBetJumpMultiplier < 0.0
                    || (maxBetJumpMultiplier > 0.0 && maxBetJumpMultiplier < 1.0)) {
                throw new IllegalArgumentException("--max-bet-jump must be 0 (off) or >= 1.0");
            }
        }

        /**
         * Returns {@code true} if at least one cover rule is enabled.
         *
         * @return {@code true} when any cover option is active
         */
        public boolean anyEnabled() {
            return noSplitTens || noInsurance || maxBetJumpMultiplier > 0.0 || noRaiseAfterLoss || noDropAfterWin;
        }

        /**
         * Adjusts {@code targetBet} according to progression-based cover rules using the previous round's outcome.
         *
         * @param targetBet    unconstrained bet from {@link BetSpread}
         * @param lastRoundBet wager placed in the previous round ({@code <= 0} if first round)
         * @param lastRoundNet net winnings from the previous round
         * @return adjusted wager respecting active cover rules
         */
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

        /**
         * Returns a human-readable summary of enabled cover rules.
         *
         * @return comma-separated cover rule summary, or {@code "none"}
         */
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

    /**
     * Bet spread configuration mapping True Count to wager size via either a linear step
     * or an explicit floor-indexed ramp.
     *
     * @param minBet       minimum wager used at {@code TC <= 0}
     * @param betPerTc     linear bet step per True Count when {@code explicitRamp} is {@code null}
     * @param maxBet       maximum linear bet cap ({@code 0} = uncapped)
     * @param explicitRamp optional immutable floor-indexed True Count to bet mapping
     */
    public record BetSpread(
            int minBet,
            int betPerTc,
            int maxBet,
            NavigableMap<Integer, Integer> explicitRamp
    ) {
        /** Default counting bet spread: {@code $25} minimum, {@code $100 * TC}, uncapped. */
        public static final BetSpread DEFAULT = new BetSpread(25, 100, 0, null);

        /**
         * Validates bet spread parameters and defensively copies {@code explicitRamp}.
         */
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

        /**
         * Creates a linear bet spread ({@code bet = max(minBet, betPerTc * TC)}, capped by {@code maxBet}).
         *
         * @param minBet   minimum wager at {@code TC <= 0}
         * @param betPerTc wager increment per True Count unit
         * @param maxBet   maximum wager ({@code 0} = uncapped)
         * @return linear {@link BetSpread}
         */
        public static BetSpread linear(int minBet, int betPerTc, int maxBet) {
            return new BetSpread(minBet, betPerTc, maxBet, null);
        }

        /**
         * Parses an explicit {@code "tc:bet,tc:bet,..."} ramp string into a {@link BetSpread}.
         *
         * @param rampSpec comma-separated {@code tc:bet} pairs
         * @return parsed {@link BetSpread}
         * @throws IllegalArgumentException if {@code rampSpec} is blank or malformed
         */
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

        /**
         * Computes the target wager for the specified True Count.
         *
         * @param trueCount current True Count
         * @return target wager before table-max clamping
         */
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

        /**
         * Returns a concise human-readable description of this bet spread.
         *
         * @return formatted bet spread summary
         */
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

    /**
     * Permitted hand totals for doubling down.
     */
    public enum DoubleRule {
        /** Doubling allowed on any two-card total. */
        ANY("any"),
        /** Doubling restricted to hard totals {@code 9}, {@code 10}, and {@code 11}. */
        NINE_TO_ELEVEN("9-11"),
        /** Doubling restricted to hard totals {@code 10} and {@code 11}. */
        TEN_TO_ELEVEN("10-11");

        private final String cliValue;

        DoubleRule(String cliValue) {
            this.cliValue = cliValue;
        }

        /**
         * Returns the CLI string representation of this double rule.
         *
         * @return CLI token ({@code "any"}, {@code "9-11"}, or {@code "10-11"})
         */
        public String cliValue() {
            return cliValue;
        }

        /**
         * Checks whether {@code hand} satisfies this double-down total restriction.
         *
         * @param hand the hand to check
         * @return {@code true} if doubling is permitted for {@code hand}'s total
         */
        public boolean isAllowed(Hand hand) {
            if (hand == null) return false;
            return switch (this) {
                case ANY -> true;
                case NINE_TO_ELEVEN -> !hand.isSoft() && hand.getScore() >= 9 && hand.getScore() <= 11;
                case TEN_TO_ELEVEN -> !hand.isSoft() && (hand.getScore() == 10 || hand.getScore() == 11);
            };
        }

        /**
         * Parses a CLI {@code --double-on} argument into a {@link DoubleRule}.
         *
         * @param value CLI value ({@code "any"}, {@code "9-11"}, or {@code "10-11"})
         * @return corresponding {@link DoubleRule}
         * @throws IllegalArgumentException if {@code value} is null or unrecognized
         */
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

    /**
     * Payout ratios for a natural player Blackjack.
     */
    public enum BlackjackPayout {
        /** Standard {@code 3:2} ({@code 1.5x}) Blackjack payout. */
        THREE_TO_TWO(1.5, "3:2"),
        /** Reduced {@code 6:5} ({@code 1.2x}) Blackjack payout. */
        SIX_TO_FIVE(1.2, "6:5"),
        /** Even-money {@code 1:1} ({@code 1.0x}) Blackjack payout. */
        ONE_TO_ONE(1.0, "1:1");

        private final double multiplier;
        private final String label;

        BlackjackPayout(double multiplier, String label) {
            this.multiplier = multiplier;
            this.label = label;
        }

        /**
         * Returns the bet multiplier paid for a winning natural Blackjack.
         *
         * @return payout multiplier ({@code 1.5}, {@code 1.2}, or {@code 1.0})
         */
        public double multiplier() {
            return multiplier;
        }

        /**
         * Returns the human-readable payout ratio label (e.g., {@code "3:2"}).
         *
         * @return ratio label
         */
        public String label() {
            return label;
        }

        /**
         * Parses a CLI {@code --bj-payout} argument into a {@link BlackjackPayout}.
         *
         * @param value CLI ratio string ({@code "3:2"}, {@code "6:5"}, or {@code "1:1"})
         * @return corresponding {@link BlackjackPayout}
         * @throws IllegalArgumentException if {@code value} is null or unrecognized
         */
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

    /**
     * Compact constructor validating structural invariants and applying defaults for optional null components.
     */
    public GameConfig {
        if (numPlayers < 0 || numDummy < 0) {
            throw new IllegalArgumentException("numPlayers and numDummy must be >= 0");
        }
        if (shoeSize <= 0) {
            throw new IllegalArgumentException("shoeSize must be > 0");
        }
        if (numGames < 0) {
            throw new IllegalArgumentException("numGames must be >= 0");
        }
        if (Double.isNaN(deckPenetrationPct) || Double.isInfinite(deckPenetrationPct)
                || deckPenetrationPct < 0.0 || deckPenetrationPct > 100.0) {
            throw new IllegalArgumentException("deckPenetrationPct must be between 0.0 and 100.0");
        }
        if (maxSplits < 0) {
            throw new IllegalArgumentException("maxSplits must be >= 0");
        }
        if (burnCards < 0 || burnCards >= shoeSize * 52) {
            throw new IllegalArgumentException("burnCards must be between 0 and shoeSize*52 - 1");
        }
        if (tableMax < 0) {
            throw new IllegalArgumentException("tableMax must be >= 0");
        }
        if (bankroll != null && (Double.isNaN(bankroll) || Double.isInfinite(bankroll) || bankroll <= 0.0)) {
            throw new IllegalArgumentException("bankroll must be finite and > 0");
        }
        if (wongInTc != null && wongOutTc != null && wongInTc <= wongOutTc) {
            throw new IllegalArgumentException("wongInTc must be strictly greater than wongOutTc");
        }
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
        if (countingSystem == null) {
            countingSystem = CountingSystem.HILO;
        }
    }

    /**
     * Convenience constructor using standard casino defaults for split, double, payout, bet spread, and cover rules.
     *
     * @param numPlayers         number of card-counting bots
     * @param numDummy           number of dummy bots
     * @param deckPenetrationPct percentage of shoe dealt before reshuffling
     * @param shoeSize           number of decks per shoe
     * @param numGames           number of shoes to simulate
     * @param earlySurrender     whether Early Surrender is enabled
     * @param lateSurrender      whether Late Surrender is enabled
     * @param hitSoft17          whether dealer hits Soft 17
     */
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
                CoverRules.NONE,
                CountingSystem.HILO,
                null,
                null
        );
    }

    /**
     * Convenience constructor with explicit Phase 1 casino rules and default Phase 2 bet spread, seeding, and cover rules.
     *
     * @param numPlayers         number of card-counting bots
     * @param numDummy           number of dummy bots
     * @param deckPenetrationPct percentage of shoe dealt before reshuffling
     * @param shoeSize           number of decks per shoe
     * @param numGames           number of shoes to simulate
     * @param earlySurrender     whether Early Surrender is enabled
     * @param lateSurrender      whether Late Surrender is enabled
     * @param hitSoft17          whether dealer hits Soft 17
     * @param doubleAfterSplit   whether Double After Split is enabled
     * @param maxSplits          maximum split hands ({@code 0} = unlimited)
     * @param resplitAces        whether resplitting Aces is enabled
     * @param hitSplitAces       whether hitting split Aces is enabled
     * @param strictRankSplit    whether pair splitting requires identical rank strings
     * @param doubleRule         doubling total restrictions
     * @param blackjackPayout    natural Blackjack payout ratio
     * @param burnCards          number of unseen burn cards per shoe
     * @param csm                whether CSM mode is enabled
     */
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
                CoverRules.NONE,
                CountingSystem.HILO,
                null,
                null
        );
    }

    /**
     * Convenience constructor without explicit {@link CoverRules} (defaults to {@link CoverRules#NONE}).
     *
     * @param numPlayers         number of card-counting bots
     * @param numDummy           number of dummy bots
     * @param deckPenetrationPct percentage of shoe dealt before reshuffling
     * @param shoeSize           number of decks per shoe
     * @param numGames           number of shoes to simulate
     * @param earlySurrender     whether Early Surrender is enabled
     * @param lateSurrender      whether Late Surrender is enabled
     * @param hitSoft17          whether dealer hits Soft 17
     * @param doubleAfterSplit   whether Double After Split is enabled
     * @param maxSplits          maximum split hands ({@code 0} = unlimited)
     * @param resplitAces        whether resplitting Aces is enabled
     * @param hitSplitAces       whether hitting split Aces is enabled
     * @param strictRankSplit    whether pair splitting requires identical rank strings
     * @param doubleRule         doubling total restrictions
     * @param blackjackPayout    natural Blackjack payout ratio
     * @param burnCards          number of unseen burn cards per shoe
     * @param csm                whether CSM mode is enabled
     * @param betSpread          counting-bot bet spread
     * @param tableMax           table maximum wager ({@code 0} = uncapped)
     * @param bankroll           optional bankroll for theoretical RoR
     * @param seed               optional deterministic RNG seed
     */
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
                CoverRules.NONE,
                CountingSystem.HILO,
                null,
                null
        );
    }

    /**
     * Convenience constructor without explicit Phase 3 counting system or Wonging thresholds.
     *
     * @param numPlayers         number of card-counting bots
     * @param numDummy           number of dummy bots
     * @param deckPenetrationPct percentage of shoe dealt before reshuffling
     * @param shoeSize           number of decks per shoe
     * @param numGames           number of shoes to simulate
     * @param earlySurrender     whether Early Surrender is enabled
     * @param lateSurrender      whether Late Surrender is enabled
     * @param hitSoft17          whether dealer hits Soft 17
     * @param doubleAfterSplit   whether Double After Split is enabled
     * @param maxSplits          maximum split hands ({@code 0} = unlimited)
     * @param resplitAces        whether resplitting Aces is enabled
     * @param hitSplitAces       whether hitting split Aces is enabled
     * @param strictRankSplit    whether pair splitting requires identical rank strings
     * @param doubleRule         doubling total restrictions
     * @param blackjackPayout    natural Blackjack payout ratio
     * @param burnCards          number of unseen burn cards per shoe
     * @param csm                whether CSM mode is enabled
     * @param betSpread          counting-bot bet spread
     * @param tableMax           table maximum wager ({@code 0} = uncapped)
     * @param bankroll           optional bankroll for theoretical RoR
     * @param seed               optional deterministic RNG seed
     * @param coverRules         anti-heat / casino cover rules
     */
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
            Long seed,
            CoverRules coverRules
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
                coverRules,
                CountingSystem.HILO,
                null,
                null
        );
    }

    /**
     * Returns a copy of this configuration with {@code deckPenetrationPct} replaced.
     *
     * @param newPenetrationPct new penetration percentage
     * @return updated {@link GameConfig}
     */
    public GameConfig withDeckPenetrationPct(double newPenetrationPct) {
        return new GameConfig(
                numPlayers, numDummy, newPenetrationPct, shoeSize, numGames,
                earlySurrender, lateSurrender, hitSoft17, doubleAfterSplit, maxSplits,
                resplitAces, hitSplitAces, strictRankSplit, doubleRule, blackjackPayout,
                burnCards, csm, betSpread, tableMax, bankroll, seed, coverRules,
                countingSystem, wongInTc, wongOutTc
        );
    }

    /**
     * Clamps {@code bet} to {@link #tableMax()} when a positive table maximum is configured.
     *
     * @param bet raw wager amount
     * @return clamped wager amount
     */
    public int applyTableMax(int bet) {
        if (tableMax > 0 && bet > tableMax) {
            return tableMax;
        }
        return bet;
    }

    /**
     * Number of remaining cards at which the cut card stops further rounds.
     * For example, 75% penetration on a 6-deck shoe (312 cards) leaves a 78-card cut card.
     *
     * @return remaining-card cut-card threshold
     */
    public int cutCardThreshold() {
        int totalCards = shoeSize * 52;
        double clampedPct = Math.max(0.0, Math.min(100.0, deckPenetrationPct));
        return (int) Math.round(totalCards * (1.0 - clampedPct / 100.0));
    }
}