import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-threaded simulation coordinator that runs {@link Game} instances across a fixed
 * thread pool, aggregates per-game winnings and {@link SimulationStats}, and prints
 * expected hourly value, Risk of Ruin, N0, SCORE, and True Count bucket breakdowns.
 */
public class LaunchSimulation {

    private LaunchSimulation() {}

    private static long mixSeed(long baseSeed, long salt) {
        long z = baseSeed + salt * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * Executes {@code config.numGames()} simulated Blackjack shoes in parallel and prints
     * the aggregated winnings, risk metrics, and True Count breakdown to standard output.
     *
     * @param config immutable simulation configuration
     */
    public static void main(GameConfig config) {

        int NUM_PLAYERS = config.numPlayers();
        int NUM_GAMES = config.numGames();
        int NUM_DUMMY = config.numDummy();
        Long baseSeed = config.seed();

        // 1. Thread-safe storage: Every index is accessed by exactly one game ID
        double[] allTableWinnings = new double[NUM_GAMES];
        double[] allDummyWinnings = new double[NUM_GAMES];
        double[] allHoursSpent = new double[NUM_GAMES];

        int cores = Runtime.getRuntime().availableProcessors();
        int workerCount = Math.max(1, Math.min(cores, Math.max(1, NUM_GAMES)));
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        AtomicInteger nextGameId = new AtomicInteger(0);
        SimulationStats[] workerStats = new SimulationStats[workerCount];
        List<Future<?>> futures = new ArrayList<>(workerCount);

        System.out.println("Starting " + NUM_GAMES + " games across " + cores + " threads...");

        for (int w = 0; w < workerCount; w++) {
            final int workerIdx = w;
            workerStats[workerIdx] = new SimulationStats();
            futures.add(executor.submit(() -> {
                SimulationStats localStats = workerStats[workerIdx];
                int gameId;
                while ((gameId = nextGameId.getAndIncrement()) < NUM_GAMES) {
                    ArrayList<BlackjackBot> players = new ArrayList<>(NUM_PLAYERS + NUM_DUMMY);
                    for (int j = 1; j <= NUM_PLAYERS; j++) {
                        players.add(new BlackjackBot(j));
                    }
                    for (int j = 1; j <= NUM_DUMMY; j++) {
                        if (baseSeed != null) {
                            Random dummyRng = new Random(mixSeed(baseSeed, gameId * 31L + 1000L + j));
                            players.add(new DummyBot(-j, dummyRng, 0.25));
                        } else {
                            players.add(new DummyBot(-j));
                        }
                    }

                    // Construct Game (and shuffle Deck) inside worker thread on demand
                    Random deckRng = (baseSeed != null)
                            ? new Random(mixSeed(baseSeed, gameId * 31L + 1L))
                            : null;
                    Game game = new Game(gameId, players, config, deckRng);
                    game.run();

                    // Write to the specific index. No sync needed because gameId is unique.
                    allTableWinnings[gameId] = game.getWinnings();
                    allDummyWinnings[gameId] = game.getDummyWinnings();
                    allHoursSpent[gameId] = game.getHoursSpentCounting();
                    localStats.merge(game.getStats());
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

        double sumWinnings = 0;
        double sumDummyWinnings = 0;
        double sumHours = 0;
        double highest = NUM_GAMES > 0 ? Double.NEGATIVE_INFINITY : 0;
        double lowest = NUM_GAMES > 0 ? Double.POSITIVE_INFINITY : 0;

        for (int i = 0; i < NUM_GAMES; i++) {
            double gameWinnings = allTableWinnings[i];
            sumWinnings += gameWinnings;
            sumDummyWinnings += allDummyWinnings[i];
            sumHours += allHoursSpent[i];

            if (gameWinnings > highest) {
                highest = gameWinnings;
            }
            if (gameWinnings < lowest) {
                lowest = gameWinnings;
            }
        }

        SimulationStats totalStats = new SimulationStats();
        for (SimulationStats ws : workerStats) {
            totalStats.merge(ws);
        }

        double avgWinnings = NUM_GAMES > 0 ? sumWinnings / NUM_GAMES : 0;
        double expectedHourlyValue = sumHours > 0 ? sumWinnings / sumHours : 0;

        System.out.println("Average table winnings per game: " + avgWinnings);
        System.out.println("Lowest table winnings in a game: " + lowest);
        System.out.println("Highest table winnings in a game: " + highest);
        System.out.println("Your Expected Earnings per hour is: " + expectedHourlyValue);

        if (NUM_DUMMY > 0) {
            double avgDummyWinnings = NUM_GAMES > 0 ? sumDummyWinnings / NUM_GAMES : 0;
            double dummyHourlyValue = sumHours > 0 ? sumDummyWinnings / sumHours : 0;
            System.out.println("Average dummy bot table winnings per game: " + avgDummyWinnings);
            System.out.println("Dummy bots Expected Earnings per hour is: " + dummyHourlyValue);
        }

        if (NUM_PLAYERS > 0 && totalStats.getTableRounds() > 0 && sumHours > 0) {
            double roundsPerHour = totalStats.getTableRounds() / sumHours;
            printRiskSection("Per Counting Bot Risk Metrics", totalStats.perBotMetrics(roundsPerHour), config.bankroll());
            printRiskSection("Pooled Table Risk Metrics (" + NUM_PLAYERS + " counting seats)", totalStats.pooledTableMetrics(roundsPerHour), config.bankroll());
            printTrueCountBreakdown(totalStats);
        }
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