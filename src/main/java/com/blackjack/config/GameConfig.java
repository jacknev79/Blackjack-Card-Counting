package com.blackjack.config;

import com.blackjack.model.Hand;

import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Immutable configuration record defining table rules, shoe parameters, bet spread,
 * anti-heat cover rules, bankroll, counting system, Wonging thresholds, and optional deterministic RNG seeding.
 * <p>
 * Prefer {@link #builder()} or {@link #toBuilder()} for readable construction.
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
        Integer wongOutTc,
        DeviationSet deviations
) {
    /**
     * Anti-heat / casino cover rules to disguise advantage play at the expense of EV.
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

    /**
     * Bet spread configuration mapping True Count to wager size via either a linear step
     * or an explicit floor-indexed ramp.
     */
    public record BetSpread(
            int minBet,
            int betPerTc,
            int maxBet,
            NavigableMap<Integer, Integer> explicitRamp
    ) {
        /** Default counting bet spread: {@code $25} minimum, {@code $100 * TC}, uncapped. */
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

    /**
     * Permitted hand totals for doubling down.
     */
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

    /**
     * Payout ratios for a natural player Blackjack.
     */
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
        if (deviations == null) {
            deviations = DeviationSet.defaultSet();
        }
    }

    /**
     * Creates a new fluent {@link Builder} initialized with standard casino defaults.
     *
     * @return fresh {@link Builder}
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Creates a {@link Builder} pre-populated with all values from this configuration.
     *
     * @return pre-populated {@link Builder}
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Fluent builder for constructing immutable {@link GameConfig} instances without positional parameter lists.
     */
    public static final class Builder {
        private int numPlayers = 1;
        private int numDummy = 4;
        private double deckPenetrationPct = 75.0;
        private int shoeSize = 6;
        private int numGames = 1_000_000;
        private boolean earlySurrender = false;
        private boolean lateSurrender = false;
        private boolean hitSoft17 = false;
        private boolean doubleAfterSplit = false;
        private int maxSplits = 0;
        private boolean resplitAces = false;
        private boolean hitSplitAces = false;
        private boolean strictRankSplit = false;
        private DoubleRule doubleRule = DoubleRule.ANY;
        private BlackjackPayout blackjackPayout = BlackjackPayout.THREE_TO_TWO;
        private int burnCards = 0;
        private boolean csm = false;
        private BetSpread betSpread = BetSpread.DEFAULT;
        private int tableMax = 0;
        private Double bankroll = null;
        private Long seed = null;
        private CoverRules coverRules = CoverRules.NONE;
        private CountingSystem countingSystem = CountingSystem.HILO;
        private Integer wongInTc = null;
        private Integer wongOutTc = null;
        private DeviationSet deviations = null;

        private Builder() {}

        private Builder(GameConfig c) {
            this.numPlayers = c.numPlayers;
            this.numDummy = c.numDummy;
            this.deckPenetrationPct = c.deckPenetrationPct;
            this.shoeSize = c.shoeSize;
            this.numGames = c.numGames;
            this.earlySurrender = c.earlySurrender;
            this.lateSurrender = c.lateSurrender;
            this.hitSoft17 = c.hitSoft17;
            this.doubleAfterSplit = c.doubleAfterSplit;
            this.maxSplits = c.maxSplits;
            this.resplitAces = c.resplitAces;
            this.hitSplitAces = c.hitSplitAces;
            this.strictRankSplit = c.strictRankSplit;
            this.doubleRule = c.doubleRule;
            this.blackjackPayout = c.blackjackPayout;
            this.burnCards = c.burnCards;
            this.csm = c.csm;
            this.betSpread = c.betSpread;
            this.tableMax = c.tableMax;
            this.bankroll = c.bankroll;
            this.seed = c.seed;
            this.coverRules = c.coverRules;
            this.countingSystem = c.countingSystem;
            this.wongInTc = c.wongInTc;
            this.wongOutTc = c.wongOutTc;
            this.deviations = c.deviations;
        }

        public Builder numPlayers(int v) { this.numPlayers = v; return this; }
        public Builder numDummy(int v) { this.numDummy = v; return this; }
        public Builder deckPenetrationPct(double v) { this.deckPenetrationPct = v; return this; }
        public Builder shoeSize(int v) { this.shoeSize = v; return this; }
        public Builder numGames(int v) { this.numGames = v; return this; }
        public Builder earlySurrender(boolean v) { this.earlySurrender = v; return this; }
        public Builder lateSurrender(boolean v) { this.lateSurrender = v; return this; }
        public Builder hitSoft17(boolean v) { this.hitSoft17 = v; return this; }
        public Builder doubleAfterSplit(boolean v) { this.doubleAfterSplit = v; return this; }
        public Builder maxSplits(int v) { this.maxSplits = v; return this; }
        public Builder resplitAces(boolean v) { this.resplitAces = v; return this; }
        public Builder hitSplitAces(boolean v) { this.hitSplitAces = v; return this; }
        public Builder strictRankSplit(boolean v) { this.strictRankSplit = v; return this; }
        public Builder doubleRule(DoubleRule v) { this.doubleRule = v; return this; }
        public Builder blackjackPayout(BlackjackPayout v) { this.blackjackPayout = v; return this; }
        public Builder burnCards(int v) { this.burnCards = v; return this; }
        public Builder csm(boolean v) { this.csm = v; return this; }
        public Builder betSpread(BetSpread v) { this.betSpread = v; return this; }
        public Builder tableMax(int v) { this.tableMax = v; return this; }
        public Builder bankroll(Double v) { this.bankroll = v; return this; }
        public Builder seed(Long v) { this.seed = v; return this; }
        public Builder coverRules(CoverRules v) { this.coverRules = v; return this; }
        public Builder countingSystem(CountingSystem v) { this.countingSystem = v; return this; }
        public Builder wongInTc(Integer v) { this.wongInTc = v; return this; }
        public Builder wongOutTc(Integer v) { this.wongOutTc = v; return this; }
        public Builder deviations(DeviationSet v) { this.deviations = v; return this; }

        public GameConfig build() {
            return new GameConfig(
                    numPlayers, numDummy, deckPenetrationPct, shoeSize, numGames,
                    earlySurrender, lateSurrender, hitSoft17, doubleAfterSplit, maxSplits,
                    resplitAces, hitSplitAces, strictRankSplit, doubleRule, blackjackPayout,
                    burnCards, csm, betSpread, tableMax, bankroll, seed, coverRules,
                    countingSystem, wongInTc, wongOutTc, deviations
            );
        }
    }

    /** Convenience constructor using standard casino defaults. */
    public GameConfig(
            int numPlayers, int numDummy, double deckPenetrationPct, int shoeSize, int numGames,
            boolean earlySurrender, boolean lateSurrender, boolean hitSoft17
    ) {
        this(numPlayers, numDummy, deckPenetrationPct, shoeSize, numGames,
                earlySurrender, lateSurrender, hitSoft17,
                false, 0, false, false, false,
                DoubleRule.ANY, BlackjackPayout.THREE_TO_TWO, 0, false,
                BetSpread.DEFAULT, 0, null, null, CoverRules.NONE, CountingSystem.HILO, null, null, null);
    }

    /** Convenience constructor with explicit casino rules and default bet spread/cover rules. */
    public GameConfig(
            int numPlayers, int numDummy, double deckPenetrationPct, int shoeSize, int numGames,
            boolean earlySurrender, boolean lateSurrender, boolean hitSoft17,
            boolean doubleAfterSplit, int maxSplits, boolean resplitAces, boolean hitSplitAces,
            boolean strictRankSplit, DoubleRule doubleRule, BlackjackPayout blackjackPayout,
            int burnCards, boolean csm
    ) {
        this(numPlayers, numDummy, deckPenetrationPct, shoeSize, numGames,
                earlySurrender, lateSurrender, hitSoft17,
                doubleAfterSplit, maxSplits, resplitAces, hitSplitAces, strictRankSplit,
                doubleRule, blackjackPayout, burnCards, csm,
                BetSpread.DEFAULT, 0, null, null, CoverRules.NONE, CountingSystem.HILO, null, null, null);
    }

    /** Convenience constructor without explicit {@link CoverRules}. */
    public GameConfig(
            int numPlayers, int numDummy, double deckPenetrationPct, int shoeSize, int numGames,
            boolean earlySurrender, boolean lateSurrender, boolean hitSoft17,
            boolean doubleAfterSplit, int maxSplits, boolean resplitAces, boolean hitSplitAces,
            boolean strictRankSplit, DoubleRule doubleRule, BlackjackPayout blackjackPayout,
            int burnCards, boolean csm, BetSpread betSpread, int tableMax, Double bankroll, Long seed
    ) {
        this(numPlayers, numDummy, deckPenetrationPct, shoeSize, numGames,
                earlySurrender, lateSurrender, hitSoft17,
                doubleAfterSplit, maxSplits, resplitAces, hitSplitAces, strictRankSplit,
                doubleRule, blackjackPayout, burnCards, csm, betSpread, tableMax, bankroll, seed,
                CoverRules.NONE, CountingSystem.HILO, null, null, null);
    }

    /** Convenience constructor without explicit counting system or Wonging thresholds. */
    public GameConfig(
            int numPlayers, int numDummy, double deckPenetrationPct, int shoeSize, int numGames,
            boolean earlySurrender, boolean lateSurrender, boolean hitSoft17,
            boolean doubleAfterSplit, int maxSplits, boolean resplitAces, boolean hitSplitAces,
            boolean strictRankSplit, DoubleRule doubleRule, BlackjackPayout blackjackPayout,
            int burnCards, boolean csm, BetSpread betSpread, int tableMax, Double bankroll, Long seed,
            CoverRules coverRules
    ) {
        this(numPlayers, numDummy, deckPenetrationPct, shoeSize, numGames,
                earlySurrender, lateSurrender, hitSoft17,
                doubleAfterSplit, maxSplits, resplitAces, hitSplitAces, strictRankSplit,
                doubleRule, blackjackPayout, burnCards, csm, betSpread, tableMax, bankroll, seed,
                coverRules, CountingSystem.HILO, null, null, null);
    }

    /** Convenience constructor without explicit {@link DeviationSet}. */
    public GameConfig(
            int numPlayers, int numDummy, double deckPenetrationPct, int shoeSize, int numGames,
            boolean earlySurrender, boolean lateSurrender, boolean hitSoft17,
            boolean doubleAfterSplit, int maxSplits, boolean resplitAces, boolean hitSplitAces,
            boolean strictRankSplit, DoubleRule doubleRule, BlackjackPayout blackjackPayout,
            int burnCards, boolean csm, BetSpread betSpread, int tableMax, Double bankroll, Long seed,
            CoverRules coverRules, CountingSystem countingSystem, Integer wongInTc, Integer wongOutTc
    ) {
        this(numPlayers, numDummy, deckPenetrationPct, shoeSize, numGames,
                earlySurrender, lateSurrender, hitSoft17,
                doubleAfterSplit, maxSplits, resplitAces, hitSplitAces, strictRankSplit,
                doubleRule, blackjackPayout, burnCards, csm, betSpread, tableMax, bankroll, seed,
                coverRules, countingSystem, wongInTc, wongOutTc, null);
    }

    public GameConfig withDeckPenetrationPct(double newPenetrationPct) {
        return toBuilder().deckPenetrationPct(newPenetrationPct).build();
    }

    public int applyTableMax(int bet) {
        if (tableMax > 0 && bet > tableMax) {
            return tableMax;
        }
        return bet;
    }

    public int cutCardThreshold() {
        int totalCards = shoeSize * 52;
        double clampedPct = Math.max(0.0, Math.min(100.0, deckPenetrationPct));
        return (int) Math.round(totalCards * (1.0 - clampedPct / 100.0));
    }
}
