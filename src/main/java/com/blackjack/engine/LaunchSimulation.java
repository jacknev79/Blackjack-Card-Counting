package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.strategy.BlackjackStrategyLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

/**
 * Multi-threaded simulation coordinator that runs {@link Game} instances across a fixed
 * thread pool using dependency-injected {@link BlackjackStrategyLoader} instances,
 * aggregates per-game winnings and {@link SimulationStats}, and outputs risk metrics,
 * True Count breakdowns, penetration sweeps, and CSV/JSON exports.
 */
public final class LaunchSimulation {

    public record SimulationResult(
            GameConfig config,
            double avgTableWinnings,
            double lowestWinnings,
            double highestWinnings,
            double expectedHourly,
            double avgDummyWinnings,
            double dummyHourly,
            double totalHours,
            SimulationStats.RiskMetrics perBotMetrics,
            SimulationStats.RiskMetrics pooledTableMetrics,
            SimulationStats stats
    ) {
        public SimulationResult {
            stats = (stats != null) ? stats.copy() : null;
        }
    }

    private static final RandomGeneratorFactory<RandomGenerator> FAST_RNG_FACTORY =
            RandomGeneratorFactory.of("Xoshiro256PlusPlus");

    private static final class WorkerAccumulator {
        double sumWinnings = 0.0;
        double sumDummyWinnings = 0.0;
        double sumHours = 0.0;
        double lowestWinnings = Double.POSITIVE_INFINITY;
        double highestWinnings = Double.NEGATIVE_INFINITY;
        final SimulationStats stats = new SimulationStats();
    }

    private LaunchSimulation() {}

    private static long mixSeed(long baseSeed, long salt) {
        long z = baseSeed + salt * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static void main(GameConfig config) {
        runAndReport(config, true);
    }

    /**
     * Executes {@code config.numGames()} simulated Blackjack shoes in parallel using an
     * isolated {@link BlackjackStrategyLoader#forConfig(GameConfig)} instance.
     */
    public static SimulationResult runAndReport(GameConfig config, boolean printDetail) {
        return runAndReport(config, BlackjackStrategyLoader.forConfig(config), printDetail);
    }

    /**
     * Executes {@code config.numGames()} simulated Blackjack shoes in parallel using the
     * explicitly injected {@link BlackjackStrategyLoader} instance.
     */
    public static SimulationResult runAndReport(
            GameConfig config,
            BlackjackStrategyLoader strategy,
            boolean printDetail
    ) {
        int numPlayers = config.numPlayers();
        int numGames = config.numGames();
        int numDummy = config.numDummy();
        Long baseSeed = config.seed();

        int cores = Runtime.getRuntime().availableProcessors();
        int workerCount = Math.max(1, Math.min(cores, Math.max(1, numGames)));
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        WorkerAccumulator[] accumulators = new WorkerAccumulator[workerCount];
        List<Future<?>> futures = new ArrayList<>(workerCount);

        System.out.println("Starting " + numGames + " games across " + cores + " threads...");

        int baseChunk = numGames / workerCount;
        int remainder = numGames % workerCount;
        int rangeStart = 0;

        for (int w = 0; w < workerCount; w++) {
            final int startId = rangeStart;
            final int endId = startId + baseChunk + (w < remainder ? 1 : 0);
            rangeStart = endId;

            WorkerAccumulator acc = new WorkerAccumulator();
            accumulators[w] = acc;

            futures.add(executor.submit(() -> {
                for (int gameId = startId; gameId < endId; gameId++) {
                    ArrayList<BlackjackBot> players = new ArrayList<>(numPlayers + numDummy);
                    for (int j = 1; j <= numPlayers; j++) {
                        players.add(new BlackjackBot(j, strategy));
                    }
                    for (int j = 1; j <= numDummy; j++) {
                        RandomGenerator dummyRng = (baseSeed != null)
                                ? FAST_RNG_FACTORY.create(mixSeed(baseSeed, gameId * 31L + 1000L + j))
                                : null;
                        players.add(new DummyBot(-j, dummyRng, 0.25, strategy));
                    }

                    RandomGenerator deckRng = (baseSeed != null)
                            ? FAST_RNG_FACTORY.create(mixSeed(baseSeed, gameId * 31L + 1L))
                            : null;
                    Game game = new Game(gameId, players, config, deckRng);
                    game.run();

                    double gameWinnings = game.getWinnings();
                    acc.sumWinnings += gameWinnings;
                    acc.sumDummyWinnings += game.getDummyWinnings();
                    acc.sumHours += game.getHoursSpentCounting();
                    if (gameWinnings > acc.highestWinnings) {
                        acc.highestWinnings = gameWinnings;
                    }
                    if (gameWinnings < acc.lowestWinnings) {
                        acc.lowestWinnings = gameWinnings;
                    }
                    acc.stats.merge(game.statsInternal());
                }
            }));
        }

        executor.shutdown();

        try {
            for (Future<?> future : futures) {
                future.get();
            }
            executor.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Simulation interrupted!", e);
        } catch (ExecutionException e) {
            executor.shutdownNow();
            throw new RuntimeException("Simulation worker failed!", e.getCause());
        }

        System.out.println("All simulations have successfully completed.");

        double sumWinnings = 0.0;
        double sumDummyWinnings = 0.0;
        double sumHours = 0.0;
        double highest = numGames > 0 ? Double.NEGATIVE_INFINITY : 0.0;
        double lowest = numGames > 0 ? Double.POSITIVE_INFINITY : 0.0;

        SimulationStats totalStats = new SimulationStats();
        for (WorkerAccumulator acc : accumulators) {
            sumWinnings += acc.sumWinnings;
            sumDummyWinnings += acc.sumDummyWinnings;
            sumHours += acc.sumHours;
            if (acc.highestWinnings > highest) {
                highest = acc.highestWinnings;
            }
            if (acc.lowestWinnings < lowest) {
                lowest = acc.lowestWinnings;
            }
            totalStats.merge(acc.stats);
        }

        double avgWinnings = numGames > 0 ? sumWinnings / numGames : 0;
        double expectedHourlyValue = sumHours > 0 ? sumWinnings / sumHours : 0;
        double avgDummyWinnings = numGames > 0 ? sumDummyWinnings / numGames : 0;
        double dummyHourlyValue = sumHours > 0 ? sumDummyWinnings / sumHours : 0;

        SimulationStats.RiskMetrics perBot = null;
        SimulationStats.RiskMetrics pooled = null;
        if (numPlayers > 0 && totalStats.getTableRounds() > 0 && sumHours > 0) {
            double roundsPerHour = totalStats.getTableRounds() / sumHours;
            perBot = totalStats.perBotMetrics(roundsPerHour);
            pooled = totalStats.pooledTableMetrics(roundsPerHour);
        }

        if (printDetail) {
            System.out.println("Average table winnings per game: " + avgWinnings);
            System.out.println("Lowest table winnings in a game: " + lowest);
            System.out.println("Highest table winnings in a game: " + highest);
            System.out.println("Your Expected Earnings per hour is: " + expectedHourlyValue);

            if (numDummy > 0) {
                System.out.println("Average dummy bot table winnings per game: " + avgDummyWinnings);
                System.out.println("Dummy bots Expected Earnings per hour is: " + dummyHourlyValue);
            }

            if (perBot != null && pooled != null) {
                printRiskSection("Per Counting Bot Risk Metrics", perBot, config.bankroll());
                printRiskSection("Pooled Table Risk Metrics (" + numPlayers + " counting seats)", pooled, config.bankroll());
                printTrueCountBreakdown(totalStats);
            }
        }

        return new SimulationResult(
                config, avgWinnings, lowest, highest, expectedHourlyValue,
                avgDummyWinnings, dummyHourlyValue, sumHours, perBot, pooled, totalStats
        );
    }

    /**
     * Runs a penetration parameter sweep across {@code sweepPcts} using isolated
     * {@link BlackjackStrategyLoader} instances (no global singleton state).
     */
    public static List<SimulationResult> runPenetrationSweep(GameConfig baseConfig, List<Double> sweepPcts) {
        List<SimulationResult> results = new ArrayList<>(sweepPcts.size());
        System.out.println();
        System.out.println("=== Penetration Parameter Sweep ===");
        System.out.println(" Pen % | Avg Winnings |  EV / Hr | Bot EV/Hr | Bot SD/Hr |   Bot N0 | Bot SCORE");
        System.out.println("-------+--------------+----------+-----------+-----------+----------+----------");
        for (double pct : sweepPcts) {
            GameConfig cfg = baseConfig.withDeckPenetrationPct(pct);
            SimulationResult res = runAndReport(cfg, BlackjackStrategyLoader.forConfig(cfg), false);
            results.add(res);
            double botEvHr = res.perBotMetrics() != null ? res.perBotMetrics().evPerHour() : 0.0;
            double botSdHr = res.perBotMetrics() != null ? res.perBotMetrics().sdPerHour() : 0.0;
            double botN0 = res.perBotMetrics() != null ? res.perBotMetrics().n0() : Double.POSITIVE_INFINITY;
            double botScore = res.perBotMetrics() != null ? res.perBotMetrics().score() : 0.0;
            String n0Str = Double.isFinite(botN0) ? String.format(Locale.US, "%8.0f", botN0) : "     N/A";
            System.out.printf(Locale.US, "%5.1f%% | %12.2f | %8.2f | %9.2f | %9.2f | %s | %9.2f%n",
                    pct, res.avgTableWinnings(), res.expectedHourly(), botEvHr, botSdHr, n0Str, botScore);
        }
        return results;
    }

    public static void exportCsv(Path path, List<SimulationResult> results) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("penetration_pct,shoe_size,num_games,num_players,num_dummy,counting_system,avg_table_winnings,expected_hourly,avg_dummy_winnings,dummy_hourly,bot_ev_hr,bot_sd_hr,bot_n0,bot_score,pooled_ev_hr,pooled_sd_hr,pooled_n0,pooled_score\n");
        for (SimulationResult r : results) {
            GameConfig c = r.config();
            SimulationStats.RiskMetrics b = r.perBotMetrics();
            SimulationStats.RiskMetrics p = r.pooledTableMetrics();
            String botN0 = (b != null && Double.isFinite(b.n0())) ? String.format(Locale.US, "%.4f", b.n0()) : "";
            String pooledN0 = (p != null && Double.isFinite(p.n0())) ? String.format(Locale.US, "%.4f", p.n0()) : "";
            sb.append(String.format(Locale.US,
                    "%.2f,%d,%d,%d,%d,%s,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%s,%.4f,%.4f,%.4f,%s,%.4f%n",
                    c.deckPenetrationPct(), c.shoeSize(), c.numGames(), c.numPlayers(), c.numDummy(),
                    c.countingSystem().cliName(),
                    r.avgTableWinnings(), r.expectedHourly(), r.avgDummyWinnings(), r.dummyHourly(),
                    b != null ? b.evPerHour() : 0.0,
                    b != null ? b.sdPerHour() : 0.0,
                    botN0,
                    b != null ? b.score() : 0.0,
                    p != null ? p.evPerHour() : 0.0,
                    p != null ? p.sdPerHour() : 0.0,
                    pooledN0,
                    p != null ? p.score() : 0.0));
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    public static void exportJson(Path path, List<SimulationResult> results) throws IOException {
        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"results\": [\n");
        for (int i = 0; i < results.size(); i++) {
            SimulationResult r = results.get(i);
            GameConfig c = r.config();
            SimulationStats.RiskMetrics b = r.perBotMetrics();
            SimulationStats.RiskMetrics p = r.pooledTableMetrics();
            sb.append("    {\n");
            sb.append(String.format(Locale.US, "      \"penetrationPct\": %.2f,\n", c.deckPenetrationPct()));
            sb.append(String.format(Locale.US, "      \"shoeSize\": %d,\n", c.shoeSize()));
            sb.append(String.format(Locale.US, "      \"numGames\": %d,\n", c.numGames()));
            sb.append(String.format(Locale.US, "      \"countingSystem\": \"%s\",\n", c.countingSystem().cliName()));
            sb.append(String.format(Locale.US, "      \"avgTableWinnings\": %.4f,\n", r.avgTableWinnings()));
            sb.append(String.format(Locale.US, "      \"expectedHourly\": %.4f,\n", r.expectedHourly()));
            sb.append(String.format(Locale.US, "      \"avgDummyWinnings\": %.4f,\n", r.avgDummyWinnings()));
            sb.append(String.format(Locale.US, "      \"dummyHourly\": %.4f,\n", r.dummyHourly()));
            sb.append(String.format(Locale.US, "      \"botEvPerHour\": %.4f,\n", b != null ? b.evPerHour() : 0.0));
            sb.append(String.format(Locale.US, "      \"botSdPerHour\": %.4f,\n", b != null ? b.sdPerHour() : 0.0));
            sb.append(String.format(Locale.US, "      \"botScore\": %.4f,\n", b != null ? b.score() : 0.0));
            sb.append(String.format(Locale.US, "      \"pooledEvPerHour\": %.4f,\n", p != null ? p.evPerHour() : 0.0));
            sb.append(String.format(Locale.US, "      \"pooledScore\": %.4f\n", p != null ? p.score() : 0.0));
            sb.append("    }").append(i + 1 < results.size() ? "," : "").append("\n");
        }
        sb.append("  ]\n}\n");
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    private static void printRiskSection(String title, SimulationStats.RiskMetrics metrics, Double bankroll) {
        System.out.println();
        System.out.println("--- " + title + " ---");
        System.out.printf(Locale.US, "EV / Round: %.4f | SD / Round: %.2f | SD / 100 Rounds: %.2f%n",
                metrics.meanPerRound(), metrics.sdPerRound(), metrics.sdPer100Rounds());
        System.out.printf(Locale.US, "EV / Hour: %.2f | SD / Hour: %.2f%n",
                metrics.evPerHour(), metrics.sdPerHour());
        if (Double.isFinite(metrics.n0())) {
            System.out.printf(Locale.US, "N0 (rounds): %.0f | SCORE: %.2f | DI: %.2f%n",
                    metrics.n0(), metrics.score(), metrics.di());
            System.out.printf(Locale.US, "Required Bankroll -> 5%% RoR: %.2f | 13.5%% RoR (Full Kelly): %.2f%n",
                    metrics.bankrollForRoR(SimulationStats.ROR_FIVE_PERCENT),
                    metrics.bankrollForRoR(SimulationStats.ROR_FULL_KELLY));
        } else {
            System.out.println("N0 (rounds): N/A (non-positive EV) | SCORE: 0.00 | DI: 0.00");
            System.out.println("Required Bankroll -> 5% RoR: N/A | 13.5% RoR (Full Kelly): N/A");
        }
        if (bankroll != null) {
            System.out.printf(Locale.US, "Theoretical RoR (Bankroll %.2f): %.2f%%%n",
                    bankroll, metrics.theoreticalRoR(bankroll) * 100.0);
        }
    }

    private static void printTrueCountBreakdown(SimulationStats stats) {
        long totalBotRounds = stats.getBotRounds();
        if (totalBotRounds <= 0) return;
        System.out.println();
        System.out.println("--- True Count Bucket Breakdown (Per Counting Seat) ---");
        System.out.println("TC Bucket |       Hands |  Freq % |  Avg Bet |  EV / Hand |  Edge %");
        System.out.println("----------+-------------+---------+----------+------------+--------");
        for (int i = 0; i < SimulationStats.NUM_TC_BUCKETS; i++) {
            long count = stats.getTcBucketRounds(i);
            double freqPct = (count * 100.0) / totalBotRounds;
            double avgBet = count > 0 ? stats.getTcBucketSumBet(i) / count : 0.0;
            double evPerHand = count > 0 ? stats.getTcBucketSumNet(i) / count : 0.0;
            double sumBet = stats.getTcBucketSumBet(i);
            double edgePct = sumBet > 0.0 ? (stats.getTcBucketSumNet(i) / sumBet) * 100.0 : 0.0;
            System.out.printf(Locale.US, "   %-6s | %11d | %6.2f%% | %8.2f | %10.4f | %6.2f%%%n",
                    SimulationStats.tcBucketLabel(i), count, freqPct, avgBet, evPerHand, edgePct);
        }
    }
}
