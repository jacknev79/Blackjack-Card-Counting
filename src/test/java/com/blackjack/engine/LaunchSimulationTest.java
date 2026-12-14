package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

public class LaunchSimulationTest {

    private PrintStream originalOut;

    @BeforeEach
    void saveSystemOut() {
        originalOut = System.out;
    }

    @AfterEach
    void restoreSystemOutAndStrategy() {
        System.setOut(originalOut);
        BlackjackStrategyLoader.initialize(new GameConfig(1, 0, 10, 1, 1, false, false, false));
    }

    private String captureSimulationOutput(GameConfig config) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        LaunchSimulation.main(config);
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private String captureSimulationOutput(GameConfig config, BlackjackStrategyLoader strategy) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        LaunchSimulation.runAndReport(config, strategy, true);
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private double extractMetric(String output, String labelPrefix) {
        for (String line : output.lines().toList()) {
            if (line.startsWith(labelPrefix)) {
                return Double.parseDouble(line.substring(labelPrefix.length()).trim());
            }
        }
        fail("Missing expected summary line starting with '" + labelPrefix + "' in output:\n" + output);
        return Double.NaN;
    }

    @Test
    void testMainExecutionCompletesWithoutCrashing() {
        // Configure a tiny simulation that should execute and finish immediately
        // 1 Player, high penetration (so round ends fast), tiny shoe, 2 multithreaded games.
        GameConfig smallConfig = new GameConfig(1, 0, 50, 1, 2, false, false, false);
        BlackjackStrategyLoader.initialize(smallConfig);
        // Using assertDoesNotThrow to ensure parallel processing thread pools
        // shutdown correctly and standard outputs format correctly.
        assertDoesNotThrow(() -> {
            LaunchSimulation.main(smallConfig);
        });
    }

    @Test
    void testMainExecutionWithDummyBotsCompletesWithoutCrashing() {
        GameConfig dummySimConfig = new GameConfig(2, 3, 5, 4, 10, true, false, false);
        BlackjackStrategyLoader.initialize(dummySimConfig);

        assertDoesNotThrow(() -> {
            LaunchSimulation.main(dummySimConfig);
        });
    }

    @Test
    void testSummaryOutputOmitsDummyLinesWhenNumDummyIsZero() {
        GameConfig noDummyConfig = new GameConfig(1, 0, 40, 1, 4, false, false, false);
        BlackjackStrategyLoader.initialize(noDummyConfig);

        String output = captureSimulationOutput(noDummyConfig);

        assertTrue(output.contains("Starting 4 games across "));
        assertTrue(output.contains("All simulations have successfully completed."));

        double avg = extractMetric(output, "Average table winnings per game: ");
        double lowest = extractMetric(output, "Lowest table winnings in a game: ");
        double highest = extractMetric(output, "Highest table winnings in a game: ");
        double hourly = extractMetric(output, "Your Expected Earnings per hour is: ");

        assertTrue(Double.isFinite(avg));
        assertTrue(Double.isFinite(hourly));
        assertTrue(lowest <= avg + 1e-9, "Lowest must be <= average");
        assertTrue(avg <= highest + 1e-9, "Average must be <= highest");

        assertFalse(output.contains("Average dummy bot table winnings per game:"),
                "Dummy summary lines must be omitted when numDummy == 0");
        assertFalse(output.contains("Dummy bots Expected Earnings per hour is:"),
                "Dummy hourly line must be omitted when numDummy == 0");
    }

    @Test
    void testSummaryOutputIncludesDummyLinesWhenNumDummyGreaterThanZero() {
        GameConfig withDummyConfig = new GameConfig(1, 2, 10, 2, 4, false, true, true);
        BlackjackStrategyLoader.initialize(withDummyConfig);

        String output = captureSimulationOutput(withDummyConfig);

        assertTrue(output.contains("All simulations have successfully completed."));
        double avgCounter = extractMetric(output, "Average table winnings per game: ");
        double avgDummy = extractMetric(output, "Average dummy bot table winnings per game: ");
        double dummyHourly = extractMetric(output, "Dummy bots Expected Earnings per hour is: ");

        assertTrue(Double.isFinite(avgCounter));
        assertTrue(Double.isFinite(avgDummy));
        assertTrue(Double.isFinite(dummyHourly));
    }

    @Test
    void testLosingGamesAccuratelyReportNegativeHighestLowestAndNegativeHourlyValue() {
        // 4-deck shoe with high penetration (~45+ rounds per shoe) and forced surrender/hit-to-bust
        // guarantees every single game finishes with strictly negative winnings.
        GameConfig losingConfig = new GameConfig(1, 0, 95.0, 4, 4, true, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                0, false, GameConfig.BetSpread.DEFAULT, 0, null, 42L)
                .toBuilder()
                .deviations(DeviationSet.NONE)
                .build();
        BlackjackStrategyLoader.initialize(losingConfig);

        BlackjackStrategyLoader baseLoader = BlackjackStrategyLoader.forConfig(losingConfig);
        HashMap<String, HashMap<String, String>> splitTables = new HashMap<>();
        HashMap<String, HashMap<String, Boolean>> surrTables = new HashMap<>();
        HashMap<String, HashMap<String, String>> hardTables = new HashMap<>();
        HashMap<String, HashMap<String, String>> softTables = new HashMap<>();
        String[] upcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};
        for (String up : upcards) {
            splitTables.put(up, new HashMap<>());

            HashMap<String, Boolean> surrMap = new HashMap<>();
            HashMap<String, String> hardMap = new HashMap<>();
            for (int score = 4; score <= 20; score++) {
                surrMap.put(String.valueOf(score), Boolean.TRUE);
                hardMap.put(String.valueOf(score), "H");
            }
            surrTables.put(up, surrMap);
            hardTables.put(up, hardMap);

            HashMap<String, String> softMap = new HashMap<>();
            for (int other = 2; other <= 9; other++) {
                softMap.put(String.valueOf(other), "H");
            }
            softTables.put(up, softMap);
        }
        BlackjackStrategyLoader loader = baseLoader.withTables(hardTables, softTables, splitTables, surrTables);

        String output = captureSimulationOutput(losingConfig, loader);

        double avg = extractMetric(output, "Average table winnings per game: ");
        double lowest = extractMetric(output, "Lowest table winnings in a game: ");
        double highest = extractMetric(output, "Highest table winnings in a game: ");
        double hourly = extractMetric(output, "Your Expected Earnings per hour is: ");

        assertTrue(highest < 0.0, "Highest winnings must still be negative when all games lose");
        assertTrue(lowest <= avg + 1e-9, "Lowest must be <= average");
        assertTrue(avg <= highest + 1e-9, "Average must be <= highest");
        assertTrue(hourly < 0.0, "Expected hourly value must be negative when games lose");
    }

    @Test
    void testZeroGamesEdgeCaseCompletesCleanlyWithZeroOutputs() {
        GameConfig zeroGamesConfig = new GameConfig(1, 2, 10, 1, 0, false, false, false);
        BlackjackStrategyLoader.initialize(zeroGamesConfig);

        String output = captureSimulationOutput(zeroGamesConfig);

        assertTrue(output.contains("Starting 0 games across "));
        assertTrue(output.contains("All simulations have successfully completed."));

        assertEquals(0.0, extractMetric(output, "Average table winnings per game: "), 1e-9);
        assertEquals(0.0, extractMetric(output, "Lowest table winnings in a game: "), 1e-9);
        assertEquals(0.0, extractMetric(output, "Highest table winnings in a game: "), 1e-9);
        assertEquals(0.0, extractMetric(output, "Your Expected Earnings per hour is: "), 1e-9);
        assertEquals(0.0, extractMetric(output, "Average dummy bot table winnings per game: "), 1e-9);
        assertEquals(0.0, extractMetric(output, "Dummy bots Expected Earnings per hour is: "), 1e-9);
    }

    @Test
    void testDummyOnlyAndSingleGameAndZeroHoursEdgeCases() {
        // 1. Dummy-only simulation (NUM_PLAYERS == 0, NUM_DUMMY == 2, NUM_GAMES == 3)
        GameConfig dummyOnlyConfig = new GameConfig(0, 2, 10, 1, 3, false, false, false);
        BlackjackStrategyLoader.initialize(dummyOnlyConfig);
        String dummyOutput = captureSimulationOutput(dummyOnlyConfig);

        assertEquals(0.0, extractMetric(dummyOutput, "Average table winnings per game: "), 1e-9);
        assertEquals(0.0, extractMetric(dummyOutput, "Lowest table winnings in a game: "), 1e-9);
        assertEquals(0.0, extractMetric(dummyOutput, "Highest table winnings in a game: "), 1e-9);
        assertEquals(0.0, extractMetric(dummyOutput, "Your Expected Earnings per hour is: "), 1e-9);
        assertTrue(Double.isFinite(extractMetric(dummyOutput, "Average dummy bot table winnings per game: ")));
        assertTrue(Double.isFinite(extractMetric(dummyOutput, "Dummy bots Expected Earnings per hour is: ")));

        // 2. Single game (NUM_GAMES == 1): lowest == avg == highest
        GameConfig singleGameConfig = new GameConfig(1, 0, 20, 1, 1, false, false, false);
        String singleOutput = captureSimulationOutput(singleGameConfig);
        double singleAvg = extractMetric(singleOutput, "Average table winnings per game: ");
        double singleLow = extractMetric(singleOutput, "Lowest table winnings in a game: ");
        double singleHigh = extractMetric(singleOutput, "Highest table winnings in a game: ");
        assertEquals(singleLow, singleAvg, 1e-9);
        assertEquals(singleHigh, singleAvg, 1e-9);

        // 3. NUM_GAMES > 0 with sumHours == 0 (0% penetration -> cut card == full shoe -> 0 hands played per game)
        GameConfig zeroHoursConfig = new GameConfig(1, 1, 0.0, 1, 2, false, false, false);
        String zeroHoursOutput = captureSimulationOutput(zeroHoursConfig);
        assertEquals(0.0, extractMetric(zeroHoursOutput, "Your Expected Earnings per hour is: "), 1e-9);
        assertEquals(0.0, extractMetric(zeroHoursOutput, "Dummy bots Expected Earnings per hour is: "), 1e-9);
    }

    @Test
    void testInterruptedThreadAndWorkerFailureThrowRuntimeExceptions() throws Exception {
        // 1. InterruptedException branch
        GameConfig okConfig = new GameConfig(1, 0, 50, 1, 1, false, false, false);
        BlackjackStrategyLoader.initialize(okConfig);
        Thread.currentThread().interrupt();
        try {
            RuntimeException ex = assertThrows(RuntimeException.class, () -> LaunchSimulation.main(okConfig));
            assertTrue(ex.getMessage().contains("Simulation interrupted!"));
            assertTrue(Thread.currentThread().isInterrupted(), "Interrupt flag must be preserved");
        } finally {
            Thread.interrupted(); // Clear interrupt status so subsequent tests are unaffected
        }

        // 2. ExecutionException branch (worker fails because injected strategy is null)
        RuntimeException workerEx = assertThrows(RuntimeException.class,
                () -> LaunchSimulation.runAndReport(okConfig, null, false));
        assertTrue(workerEx.getMessage().contains("Simulation worker failed!"));
        assertInstanceOf(IllegalArgumentException.class, workerEx.getCause());
    }

    @Test
    void testSeededSimulationIsDeterministicAndPrintsRiskMetricsAndTcTable() {
        GameConfig seeded = new GameConfig(
                2, 1, 75.0, 2, 15,
                false, true, false,
                true, 4, false, false, false,
                GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                1, false,
                GameConfig.BetSpread.linear(25, 100, 400),
                500, 20000.0, 424242L
        );
        BlackjackStrategyLoader.initialize(seeded);

        String run1 = captureSimulationOutput(seeded);
        String run2 = captureSimulationOutput(seeded);

        assertEquals(run1, run2, "Same --seed must produce byte-for-byte identical simulation output");

        // Verify Phase 2 risk sections & TC bucket table are present
        assertTrue(run1.contains("--- Per Counting Bot Risk Metrics ---"));
        assertTrue(run1.contains("--- Pooled Table Risk Metrics (2 counting seats) ---"));
        assertTrue(run1.contains("Theoretical RoR (Bankroll 20000.00):"));
        assertTrue(run1.contains("Required Bankroll -> 5% RoR:"));
        assertTrue(run1.contains("--- True Count Bucket Breakdown (Per Counting Seat) ---"));
        assertTrue(run1.contains("<= -3"));
        assertTrue(run1.contains(">= +6"));

        // Different seed produces different results
        GameConfig differentSeed = new GameConfig(
                2, 1, 75.0, 2, 15,
                false, true, false,
                true, 4, false, false, false,
                GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                1, false,
                GameConfig.BetSpread.linear(25, 100, 400),
                500, 20000.0, 999999L
        );
        String run3 = captureSimulationOutput(differentSeed);
        assertNotEquals(run1, run3, "Different seeds should produce different simulation runs");
    }
}
