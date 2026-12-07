/**
 * Accumulates per-round variance, risk metrics (SD, RoR, N0, SCORE, DI),
 * and True Count bucket breakdowns for both individual counting seats and the pooled table.
 */
public class SimulationStats {
    public static final int NUM_TC_BUCKETS = 10;
    public static final double ROR_FIVE_PERCENT = 0.05;
    public static final double ROR_FULL_KELLY = Math.exp(-2.0); // ~13.5335%

    private static final String[] TC_BUCKET_LABELS = {
            "<= -3", "   -2", "   -1", "    0", "   +1", "   +2", "   +3", "   +4", "   +5", ">= +6"
    };

    private long botRounds;
    private double botSumNet;
    private double botSumNetSq;
    private double botSumWagered;

    private long tableRounds;
    private double tableSumNet;
    private double tableSumNetSq;

    private final long[] tcBucketRounds = new long[NUM_TC_BUCKETS];
    private final double[] tcBucketSumBet = new double[NUM_TC_BUCKETS];
    private final double[] tcBucketSumNet = new double[NUM_TC_BUCKETS];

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
        this.botSumNetSq += netWinnings * netWinnings;
        this.botSumWagered += initialBet;

        int bucket = tcBucketIndex(preDealTrueCount);
        this.tcBucketRounds[bucket]++;
        this.tcBucketSumBet[bucket] += initialBet;
        this.tcBucketSumNet[bucket] += netWinnings;
    }

    public void recordTableRound(double tableNetWinnings) {
        this.tableRounds++;
        this.tableSumNet += tableNetWinnings;
        this.tableSumNetSq += tableNetWinnings * tableNetWinnings;
    }

    public void merge(SimulationStats other) {
        if (other == null) return;
        this.botRounds += other.botRounds;
        this.botSumNet += other.botSumNet;
        this.botSumNetSq += other.botSumNetSq;
        this.botSumWagered += other.botSumWagered;

        this.tableRounds += other.tableRounds;
        this.tableSumNet += other.tableSumNet;
        this.tableSumNetSq += other.tableSumNetSq;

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
        return RiskMetrics.compute(botRounds, botSumNet, botSumNetSq, roundsPerHour);
    }

    public RiskMetrics pooledTableMetrics(double roundsPerHour) {
        return RiskMetrics.compute(tableRounds, tableSumNet, tableSumNetSq, roundsPerHour);
    }

    public long getBotRounds() { return botRounds; }
    public double getBotSumNet() { return botSumNet; }
    public double getBotSumWagered() { return botSumWagered; }
    public long getTableRounds() { return tableRounds; }
    public double getTableSumNet() { return tableSumNet; }
    public long getTcBucketRounds(int bucketIndex) { return tcBucketRounds[bucketIndex]; }
    public double getTcBucketSumBet(int bucketIndex) { return tcBucketSumBet[bucketIndex]; }
    public double getTcBucketSumNet(int bucketIndex) { return tcBucketSumNet[bucketIndex]; }
}
