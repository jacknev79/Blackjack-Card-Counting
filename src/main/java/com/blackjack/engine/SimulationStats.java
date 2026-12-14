package com.blackjack.engine;

/**
 * Accumulates per-round variance (via Welford's online algorithm and Chan's parallel merge),
 * risk metrics (SD, RoR, N0, SCORE, DI), and True Count bucket breakdowns for both
 * individual counting seats and the pooled table.
 */
public final class SimulationStats {
    public static final int NUM_TC_BUCKETS = 10;
    public static final double ROR_FIVE_PERCENT = 0.05;
    public static final double ROR_FULL_KELLY = Math.exp(-2.0);

    private static final String[] TC_BUCKET_LABELS = {
            "<= -3", "   -2", "   -1", "    0", "   +1", "   +2", "   +3", "   +4", "   +5", ">= +6"
    };

    private long botRounds;
    private double botSumNet;
    private double botMean;
    private double botM2;
    private double botSumWagered;

    private long tableRounds;
    private double tableSumNet;
    private double tableMean;
    private double tableM2;

    private final long[] tcBucketRounds = new long[NUM_TC_BUCKETS];
    private final double[] tcBucketSumBet = new double[NUM_TC_BUCKETS];
    private final double[] tcBucketSumNet = new double[NUM_TC_BUCKETS];

    public SimulationStats() {}

    public static int tcBucketIndex(int trueCount) {
        if (trueCount <= -3) return 0;
        if (trueCount >= 6) return NUM_TC_BUCKETS - 1;
        return trueCount + 3;
    }

    public static String tcBucketLabel(int bucketIndex) {
        return TC_BUCKET_LABELS[bucketIndex];
    }

    public void recordBotRound(int preDealTrueCount, int initialBet, double netWinnings) {
        this.botRounds++;
        this.botSumNet += netWinnings;
        double delta = netWinnings - this.botMean;
        this.botMean += delta / this.botRounds;
        double delta2 = netWinnings - this.botMean;
        this.botM2 += delta * delta2;
        this.botSumWagered += initialBet;

        int bucket = tcBucketIndex(preDealTrueCount);
        this.tcBucketRounds[bucket]++;
        this.tcBucketSumBet[bucket] += initialBet;
        this.tcBucketSumNet[bucket] += netWinnings;
    }

    public void recordTableRound(double tableNetWinnings) {
        this.tableRounds++;
        this.tableSumNet += tableNetWinnings;
        double delta = tableNetWinnings - this.tableMean;
        this.tableMean += delta / this.tableRounds;
        double delta2 = tableNetWinnings - this.tableMean;
        this.tableM2 += delta * delta2;
    }

    public void merge(SimulationStats other) {
        if (other == null) return;
        if (other.botRounds > 0) {
            long nA = this.botRounds;
            long nB = other.botRounds;
            long nTotal = nA + nB;
            if (nA == 0) {
                this.botMean = other.botMean;
                this.botM2 = other.botM2;
            } else {
                double delta = other.botMean - this.botMean;
                this.botMean += delta * ((double) nB / nTotal);
                this.botM2 += other.botM2 + delta * delta * ((double) nA * ((double) nB / nTotal));
            }
            this.botRounds = nTotal;
            this.botSumNet += other.botSumNet;
            this.botSumWagered += other.botSumWagered;
        }

        if (other.tableRounds > 0) {
            long nA = this.tableRounds;
            long nB = other.tableRounds;
            long nTotal = nA + nB;
            if (nA == 0) {
                this.tableMean = other.tableMean;
                this.tableM2 = other.tableM2;
            } else {
                double delta = other.tableMean - this.tableMean;
                this.tableMean += delta * ((double) nB / nTotal);
                this.tableM2 += other.tableM2 + delta * delta * ((double) nA * ((double) nB / nTotal));
            }
            this.tableRounds = nTotal;
            this.tableSumNet += other.tableSumNet;
        }

        for (int i = 0; i < NUM_TC_BUCKETS; i++) {
            this.tcBucketRounds[i] += other.tcBucketRounds[i];
            this.tcBucketSumBet[i] += other.tcBucketSumBet[i];
            this.tcBucketSumNet[i] += other.tcBucketSumNet[i];
        }
    }

    public record RiskMetrics(
            long rounds,
            double meanPerRound,
            double variancePerRound,
            double sdPerRound,
            double evPerHour,
            double sdPerHour,
            double sdPer100Rounds,
            double n0,
            double score,
            double di
    ) {
        public static RiskMetrics compute(long rounds, double sumNet, double sumNetSq, double roundsPerHour) {
            if (rounds <= 0) {
                return new RiskMetrics(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, Double.POSITIVE_INFINITY, 0.0, 0.0);
            }
            double mean = sumNet / rounds;
            double variance = Math.max(0.0, (sumNetSq / rounds) - (mean * mean));
            return buildMetrics(rounds, mean, variance, roundsPerHour);
        }

        public static RiskMetrics computeFromM2(long rounds, double mean, double m2, double roundsPerHour) {
            if (rounds <= 0) {
                return new RiskMetrics(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, Double.POSITIVE_INFINITY, 0.0, 0.0);
            }
            double variance = Math.max(0.0, m2 / rounds);
            return buildMetrics(rounds, mean, variance, roundsPerHour);
        }

        private static RiskMetrics buildMetrics(long rounds, double mean, double variance, double roundsPerHour) {
            double sd = Math.sqrt(variance);
            double evHr = mean * roundsPerHour;
            double sdHr = sd * Math.sqrt(Math.max(0.0, roundsPerHour));
            double sd100 = 10.0 * sd;

            double n0 = Double.POSITIVE_INFINITY;
            double score = 0.0;
            double di = 0.0;
            if (mean > 0.0 && variance > 0.0) {
                n0 = variance / (mean * mean);
                score = 1_000_000.0 / n0;
                di = Math.sqrt(score);
            }
            return new RiskMetrics(rounds, mean, variance, sd, evHr, sdHr, sd100, n0, score, di);
        }

        public double theoreticalRoR(double bankroll) {
            if (bankroll <= 0.0) return 1.0;
            if (meanPerRound <= 0.0) return 1.0;
            if (variancePerRound <= 0.0) return 0.0;
            return Math.exp((-2.0 * meanPerRound * bankroll) / variancePerRound);
        }

        public double bankrollForRoR(double targetRoR) {
            if (targetRoR <= 0.0 || targetRoR >= 1.0) {
                throw new IllegalArgumentException("targetRoR must be strictly between 0 and 1");
            }
            if (meanPerRound <= 0.0) return Double.POSITIVE_INFINITY;
            if (variancePerRound <= 0.0) return 0.0;
            return -(variancePerRound * Math.log(targetRoR)) / (2.0 * meanPerRound);
        }
    }

    public RiskMetrics perBotMetrics(double roundsPerHour) {
        return RiskMetrics.computeFromM2(botRounds, botMean, botM2, roundsPerHour);
    }

    public RiskMetrics pooledTableMetrics(double roundsPerHour) {
        return RiskMetrics.computeFromM2(tableRounds, tableMean, tableM2, roundsPerHour);
    }

    public long getBotRounds() { return botRounds; }
    public double getBotSumNet() { return botSumNet; }
    public double getBotSumWagered() { return botSumWagered; }
    public long getTableRounds() { return tableRounds; }
    public double getTableSumNet() { return tableSumNet; }
    public long getTcBucketRounds(int bucketIndex) { return tcBucketRounds[bucketIndex]; }
    public double getTcBucketSumBet(int bucketIndex) { return tcBucketSumBet[bucketIndex]; }
    public double getTcBucketSumNet(int bucketIndex) { return tcBucketSumNet[bucketIndex]; }

    /**
     * Returns an independent deep copy of this {@link SimulationStats} accumulator.
     */
    public SimulationStats copy() {
        SimulationStats clone = new SimulationStats();
        clone.botRounds = this.botRounds;
        clone.botSumNet = this.botSumNet;
        clone.botMean = this.botMean;
        clone.botM2 = this.botM2;
        clone.botSumWagered = this.botSumWagered;
        clone.tableRounds = this.tableRounds;
        clone.tableSumNet = this.tableSumNet;
        clone.tableMean = this.tableMean;
        clone.tableM2 = this.tableM2;
        System.arraycopy(this.tcBucketRounds, 0, clone.tcBucketRounds, 0, NUM_TC_BUCKETS);
        System.arraycopy(this.tcBucketSumBet, 0, clone.tcBucketSumBet, 0, NUM_TC_BUCKETS);
        System.arraycopy(this.tcBucketSumNet, 0, clone.tcBucketSumNet, 0, NUM_TC_BUCKETS);
        return clone;
    }
}
