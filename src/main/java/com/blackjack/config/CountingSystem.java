package com.blackjack.config;

import com.blackjack.model.Card;

/**
 * Pluggable card-counting systems supporting balanced systems (with True Count conversion)
 * and unbalanced running-count systems ({@link #KO}).
 */
public enum CountingSystem {
    /** Classic balanced Level-1 Hi-Lo count ({@code 2-6: +1, 7-9: 0, 10-A: -1}). */
    HILO("hilo", true, 1, new int[]{0, -1, 1, 1, 1, 1, 1, 0, 0, 0, -1}),
    /** Unbalanced Knock-Out (KO) count ({@code 2-7: +1, 8-9: 0, 10-A: -1}); uses running count directly. */
    KO("ko", false, 1, new int[]{0, -1, 1, 1, 1, 1, 1, 1, 0, 0, -1}),
    /** Balanced Level-1 Hi-Opt I count ({@code 3-6: +1, 10: -1, A/2/7-9: 0}). */
    HIOPT1("hiopt1", true, 1, new int[]{0, 0, 0, 1, 1, 1, 1, 0, 0, 0, -1}),
    /** Balanced Level-2 Hi-Opt II count ({@code 2,3,6,7: +1, 4,5: +2, 10: -2, A,8,9: 0}). */
    HIOPT2("hiopt2", true, 2, new int[]{0, 0, 1, 1, 2, 2, 1, 1, 0, 0, -2}),
    /** Balanced Level-2 Omega II count ({@code 2,3,7: +1, 4-6: +2, 9: -1, 10: -2, A,8: 0}). */
    OMEGA2("omega2", true, 2, new int[]{0, 0, 1, 1, 2, 2, 2, 1, 0, -1, -2}),
    /** Balanced Wong Halves count scaled by {@code 2} to preserve exact integer arithmetic. */
    HALVES("halves", true, 2, new int[]{0, -2, 1, 2, 2, 3, 2, 1, 0, -1, -2}),
    /** Balanced Level-2 Zen Count ({@code 2,3,7: +1, 4-6: +2, 10: -2, A: -1, 8,9: 0}). */
    ZEN("zen", true, 2, new int[]{0, -1, 1, 1, 2, 2, 2, 1, 0, 0, -2});

    private final String cliName;
    private final boolean balanced;
    private final int scale;
    private final int[] tagsByRank;

    CountingSystem(String cliName, boolean balanced, int scale, int[] tagsByRank) {
        this.cliName = cliName;
        this.balanced = balanced;
        this.scale = scale;
        this.tagsByRank = tagsByRank;
    }

    /**
     * Returns the CLI identifier for this counting system.
     *
     * @return CLI token (e.g., {@code "hilo"}, {@code "ko"})
     */
    public String cliName() {
        return cliName;
    }

    /**
     * Returns whether this system is balanced (requires deck division for True Count).
     *
     * @return {@code true} if balanced; {@code false} for unbalanced running-count systems
     */
    public boolean isBalanced() {
        return balanced;
    }

    /**
     * Returns the integer scaling factor of this system ({@code 1} for Level-1, {@code 2} for Level-2/Halves).
     *
     * @return tag scaling factor
     */
    public int scale() {
        return scale;
    }

    /**
     * Returns the initial running count at the start of a fresh shoe of {@code shoeSize} decks.
     * Balanced systems start at {@code 0}; {@link #KO} uses standard Initial Running Count {@code 4 - 4 * shoeSize}.
     *
     * @param shoeSize number of decks in the shoe
     * @return starting running count
     */
    public int initialRunningCount(int shoeSize) {
        if (this == KO) {
            return 4 - (4 * shoeSize);
        }
        return 0;
    }

    /**
     * Returns the integer count tag for the given {@link Card}.
     *
     * @param card card to evaluate (may be {@code null})
     * @return count delta, or {@code 0} if {@code card} is {@code null} or unrecognized
     */
    public int tag(Card card) {
        if (card == null) return 0;
        int rank = card.getRank();
        if (rank < 0 || rank >= tagsByRank.length) return 0;
        return tagsByRank[rank];
    }

    /**
     * Computes the effective True Count (or Running Count for unbalanced systems like {@link #KO}).
     *
     * @param runningCount   current running count
     * @param cardsRemaining number of cards remaining in the shoe
     * @return floored true count (or running count if unbalanced)
     */
    public int trueCount(int runningCount, int cardsRemaining) {
        if (!balanced) {
            return runningCount;
        }
        if (cardsRemaining <= 0) {
            return (int) Math.floor((double) runningCount / scale);
        }
        double decksRemaining = Math.max(0.25, cardsRemaining / 52.0);
        return (int) Math.floor(runningCount / (scale * decksRemaining));
    }

    /**
     * Parses a CLI {@code --count-system} value into a {@link CountingSystem}.
     *
     * @param value CLI name (case-insensitive)
     * @return matching {@link CountingSystem}
     * @throws IllegalArgumentException if {@code value} is null or unrecognized
     */
    public static CountingSystem fromCli(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Counting system must not be null");
        }
        String normalized = value.trim().toLowerCase();
        for (CountingSystem cs : values()) {
            if (cs.cliName.equals(normalized)) {
                return cs;
            }
        }
        throw new IllegalArgumentException("Invalid --count-system value: " + value
                + " (expected hilo, ko, hiopt1, hiopt2, omega2, halves, or zen)");
    }
}
