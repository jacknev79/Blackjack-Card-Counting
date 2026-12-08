/**
 * Accumulates per-round variance, risk metrics (SD, RoR, N0, SCORE, DI),
 * and True Count bucket breakdowns for both individual counting seats and the pooled table.
 */
public class SimulationStats {
    /** Total number of True Count histogram buckets ({@code <= -3} through {@code >= +6}). */
    public static final int NUM_TC_BUCKETS = 10;
    /** Standard {@code 5%} Risk of Ruin target threshold. */
    public static final double ROR_FIVE_PERCENT = 0.05;
    /** Full-Kelly Risk of Ruin threshold ({@code e^-2}, approximately {@code 13.5335%}). */
    public static final double ROR_FULL_KELLY = Math.exp(-2.0); // ~13.5335%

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

    /**
     * Creates an empty {@link SimulationStats} accumulator.
     */
    public SimulationStats() {}

    /**
     * Maps a pre-deal True Count to its histogram bucket index ({@code 0} to {@code NUM_TC_BUCKETS - 1}).
     *
     * @param trueCount pre-deal True Count
     * @return bucket index in {@code [0, 9]}
     */
    public static int tcBucketIndex(int trueCount) {
        if (trueCount <= -3) return 0;
        if (trueCount >= 6) return NUM_TC_BUCKETS - 1;
        return trueCount + 3;
    }

    /**
     * Returns the display label for a True Count bucket index.
     *
     * @param bucketIndex bucket index in {@code [0, 9]}
     * @return formatted label string
     */
    public static String tcBucketLabel(int bucketIndex) {
        return TC_BUCKET_LABELS[bucketIndex];
    }

    /**
     * Records one round's outcome for a single counting seat, updating variance and TC bucket totals.
     *
     * @param preDealTrueCount True Count prior to dealing the round
     * @param initialBet       initial wager placed on the round
     * @param netWinnings      net profit or loss for the seat in the round
     */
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

    /**
     * Records the pooled net winnings across all counting seats for one table round.
     *
     * @param tableNetWinnings combined net profit or loss of all counting seats in the round
     */
    public void recordTableRound(double tableNetWinnings) {
        this.tableRounds++;
        this.tableSumNet += tableNetWinnings;
        double delta = tableNetWinnings - this.tableMean;
        this.tableMean += delta / this.tableRounds;
        double delta2 = tableNetWinnings - this.tableMean;
        this.tableM2 += delta * delta2;
    }

    /**
     * Merges another {@link SimulationStats} instance into this accumulator using
     * Chan's parallel variance combination formula for numerical stability.
     *
     * @param other another stats accumulator (ignored if {@code null})
     */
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

    /**
     * Immutable summary of advantage-play risk and return metrics.
     *
     * @param rounds           total rounds observed
     * @param meanPerRound     expected value per round
     * @param variancePerRound variance per round
     * @param sdPerRound       standard deviation per round
     * @param evPerHour        expected value per hour
     * @param sdPerHour        standard deviation per hour
     * @param sdPer100Rounds   standard deviation per 100 rounds
     * @param n0               rounds required to overcome 1 standard deviation ({@code variance / mean^2})
     * @param score            standardized hourly win rate ({@code 1,000,000 / N0})
     * @param di               Desirability Index ({@code sqrt(SCORE)})
     */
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
        /**
         * Computes {@link RiskMetrics} from accumulated round sums and table speed.
         *
         * @param rounds        number of rounds
         * @param sumNet        sum of per-round net winnings
         * @param sumNetSq      sum of squared per-round net winnings
         * @param roundsPerHour simulated rounds played per hour
         * @return computed {@link RiskMetrics}
         */
        public static RiskMetrics compute(long rounds, double sumNet, double sumNetSq, double roundsPerHour) {
            if (rounds <= 0) {
                return new RiskMetrics(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, Double.POSITIVE_INFINITY, 0.0, 0.0);
            }
            double mean = sumNet / rounds;
            double variance = Math.max(0.0, (sumNetSq / rounds) - (mean * mean));
            return buildMetrics(rounds, mean, variance, roundsPerHour);
        }

        /**
         * Computes {@link RiskMetrics} from Welford/Chan accumulated mean and sum-of-squared-deviations ({@code M2}).
         *
         * @param rounds        number of rounds
         * @param mean          accumulated mean per round
         * @param m2            accumulated sum of squared deviations from the mean
         * @param roundsPerHour simulated rounds played per hour
         * @return computed {@link RiskMetrics}
         */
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

        /**
         * Computes closed-form theoretical Risk of Ruin {@code exp(-2 * EV * bankroll / variance)}.
         *
         * @param bankroll total bankroll in currency units
         * @return Risk of Ruin probability in {@code [0.0, 1.0]}
         */
        public double theoreticalRoR(double bankroll) {
            if (bankroll <= 0.0) return 1.0;
            if (meanPerRound <= 0.0) return 1.0;
            if (variancePerRound <= 0.0) return 0.0;
            return Math.exp((-2.0 * meanPerRound * bankroll) / variancePerRound);
        }

        /**
         * Computes the bankroll required to achieve a target Risk of Ruin.
         *
         * @param targetRoR desired Risk of Ruin strictly inside {@code (0.0, 1.0)}
         * @return required bankroll (or {@link Double#POSITIVE_INFINITY} if EV is non-positive)
         * @throws IllegalArgumentException if {@code targetRoR} is not in {@code (0, 1)}
         */
        public double bankrollForRoR(double targetRoR) {
            if (targetRoR <= 0.0 || targetRoR >= 1.0) {
                throw new IllegalArgumentException("targetRoR must be strictly between 0 and 1");
            }
            if (meanPerRound <= 0.0) return Double.POSITIVE_INFINITY;
            if (variancePerRound <= 0.0) return 0.0;
            return -(variancePerRound * Math.log(targetRoR)) / (2.0 * meanPerRound);
        }
    }

    /**
     * Computes risk metrics on a per-counting-seat basis.
     *
     * @param roundsPerHour simulated rounds played per hour
     * @return per-bot {@link RiskMetrics}
     */
    public RiskMetrics perBotMetrics(double roundsPerHour) {
        return RiskMetrics.computeFromM2(botRounds, botMean, botM2, roundsPerHour);
    }

    /**
     * Computes risk metrics for all counting seats pooled together per table round.
     *
     * @param roundsPerHour simulated rounds played per hour
     * @return pooled-table {@link RiskMetrics}
     */
    public RiskMetrics pooledTableMetrics(double roundsPerHour) {
        return RiskMetrics.computeFromM2(tableRounds, tableMean, tableM2, roundsPerHour);
    }

    /**
     * Returns total counting-bot seat rounds recorded.
     *
     * @return bot round count
     */
    public long getBotRounds() { return botRounds; }

    /**
     * Returns total net winnings across all counting-bot seat rounds.
     *
     * @return sum of bot net winnings
     */
    public double getBotSumNet() { return botSumNet; }

    /**
     * Returns total initial wagers placed across all counting-bot seat rounds.
     *
     * @return sum of initial wagers
     */
    public double getBotSumWagered() { return botSumWagered; }

    /**
     * Returns total table rounds recorded with at least one counting seat.
     *
     * @return table round count
     */
    public long getTableRounds() { return tableRounds; }

    /**
     * Returns total pooled counting-seat net winnings across all table rounds.
     *
     * @return sum of table net winnings
     */
    public double getTableSumNet() { return tableSumNet; }

    /**
     * Returns the number of counting-seat rounds observed in {@code bucketIndex}.
     *
     * @param bucketIndex bucket index {@code [0, 9]}
     * @return round count
     */
    public long getTcBucketRounds(int bucketIndex) { return tcBucketRounds[bucketIndex]; }

    /**
     * Returns total initial wagers placed in {@code bucketIndex}.
     *
     * @param bucketIndex bucket index {@code [0, 9]}
     * @return sum of initial bets
     */
    public double getTcBucketSumBet(int bucketIndex) { return tcBucketSumBet[bucketIndex]; }

    /**
     * Returns total net winnings earned in {@code bucketIndex}.
     *
     * @param bucketIndex bucket index {@code [0, 9]}
     * @return sum of net winnings
     */
    public double getTcBucketSumNet(int bucketIndex) { return tcBucketSumNet[bucketIndex]; }
}
