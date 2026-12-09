package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class SimulationStatsTest {

    @Test
    void testRiskMetricsMathN0ScoreDiAndClosedFormRoR() {
        // Construct exact sample: 100 rounds of +151.5 and 100 rounds of -148.5
        // mean = +1.5, variance = 150^2 = 22500, sd = 150
        // N0 = 22500 / 2.25 = 10000, SCORE = 1_000_000 / 10000 = 100, DI = 10
        SimulationStats stats = new SimulationStats();
        for (int i = 0; i < 100; i++) {
            stats.recordBotRound(2, 100, 151.5);
            stats.recordBotRound(-1, 25, -148.5);
            stats.recordTableRound(151.5);
            stats.recordTableRound(-148.5);
        }

        SimulationStats.RiskMetrics m = stats.perBotMetrics(100.0);
        assertEquals(200, m.rounds());
        assertEquals(1.5, m.meanPerRound(), 1e-9);
        assertEquals(22500.0, m.variancePerRound(), 1e-6);
        assertEquals(150.0, m.sdPerRound(), 1e-6);
        assertEquals(150.0, m.evPerHour(), 1e-6);
        assertEquals(1500.0, m.sdPerHour(), 1e-6);
        assertEquals(1500.0, m.sdPer100Rounds(), 1e-6);
        assertEquals(10000.0, m.n0(), 1e-6);
        assertEquals(100.0, m.score(), 1e-6);
        assertEquals(10.0, m.di(), 1e-6);

        // Full-Kelly bankroll for 13.5335% RoR (e^-2): B = variance / mean = 22500 / 1.5 = 15000
        double fullKellyB = m.bankrollForRoR(SimulationStats.ROR_FULL_KELLY);
        assertEquals(15000.0, fullKellyB, 1e-6);
        assertEquals(SimulationStats.ROR_FULL_KELLY, m.theoreticalRoR(fullKellyB), 1e-9);

        // 5% RoR bankroll round-trip
        double fivePctB = m.bankrollForRoR(SimulationStats.ROR_FIVE_PERCENT);
        assertEquals(0.05, m.theoreticalRoR(fivePctB), 1e-9);
        assertTrue(fivePctB > fullKellyB, "5% RoR requires a larger bankroll than 13.5% RoR");

        // Invalid RoR targets
        assertThrows(IllegalArgumentException.class, () -> m.bankrollForRoR(0.0));
        assertThrows(IllegalArgumentException.class, () -> m.bankrollForRoR(1.0));
        assertEquals(1.0, m.theoreticalRoR(0.0), 1e-9);
    }

    @Test
    void testNonPositiveEvAndZeroRoundsAndZeroVarianceEdgeCases() {
        SimulationStats empty = new SimulationStats();
        SimulationStats.RiskMetrics zero = empty.perBotMetrics(100.0);
        assertEquals(0, zero.rounds());
        assertEquals(Double.POSITIVE_INFINITY, zero.n0());
        assertEquals(0.0, zero.score(), 1e-9);
        assertEquals(1.0, zero.theoreticalRoR(10000.0), 1e-9);
        assertEquals(Double.POSITIVE_INFINITY, zero.bankrollForRoR(0.05));

        // Negative EV -> 100% RoR and infinite N0
        SimulationStats losing = new SimulationStats();
        losing.recordBotRound(0, 25, -25.0);
        losing.recordBotRound(0, 25, 0.0);
        SimulationStats.RiskMetrics lm = losing.perBotMetrics(100.0);
        assertTrue(lm.meanPerRound() < 0.0);
        assertEquals(Double.POSITIVE_INFINITY, lm.n0());
        assertEquals(1.0, lm.theoreticalRoR(50000.0), 1e-9);
        assertEquals(Double.POSITIVE_INFINITY, lm.bankrollForRoR(0.05));

        // Zero-variance positive EV -> 0% RoR, 0 bankroll needed
        SimulationStats constantWin = new SimulationStats();
        constantWin.recordBotRound(3, 100, 100.0);
        constantWin.recordBotRound(3, 100, 100.0);
        SimulationStats.RiskMetrics cw = constantWin.perBotMetrics(100.0);
        assertEquals(0.0, cw.variancePerRound(), 1e-9);
        assertEquals(0.0, cw.theoreticalRoR(1000.0), 1e-9);
        assertEquals(0.0, cw.bankrollForRoR(0.05), 1e-9);
    }

    @Test
    void testTrueCountBucketMappingAndStatsMerge() {
        assertEquals(0, SimulationStats.tcBucketIndex(-10));
        assertEquals(0, SimulationStats.tcBucketIndex(-3));
        assertEquals(1, SimulationStats.tcBucketIndex(-2));
        assertEquals(3, SimulationStats.tcBucketIndex(0));
        assertEquals(8, SimulationStats.tcBucketIndex(5));
        assertEquals(9, SimulationStats.tcBucketIndex(6));
        assertEquals(9, SimulationStats.tcBucketIndex(15));
        assertEquals("<= -3", SimulationStats.tcBucketLabel(0));
        assertEquals(">= +6", SimulationStats.tcBucketLabel(9));

        SimulationStats a = new SimulationStats();
        a.recordBotRound(-5, 25, -25.0);
        a.recordTableRound(-25.0);

        SimulationStats b = new SimulationStats();
        b.recordBotRound(-3, 25, 37.5);
        b.recordBotRound(7, 500, 500.0);
        b.recordTableRound(537.5);

        a.merge(b);
        a.merge(null); // Safe no-op

        assertEquals(3, a.getBotRounds());
        assertEquals(512.5, a.getBotSumNet(), 1e-9);
        assertEquals(550.0, a.getBotSumWagered(), 1e-9);
        assertEquals(2, a.getTableRounds());
        assertEquals(512.5, a.getTableSumNet(), 1e-9);
        assertEquals(2, a.getTcBucketRounds(0));
        assertEquals(50.0, a.getTcBucketSumBet(0), 1e-9);
        assertEquals(12.5, a.getTcBucketSumNet(0), 1e-9);
        assertEquals(1, a.getTcBucketRounds(9));
        assertEquals(500.0, a.getTcBucketSumBet(9), 1e-9);
        assertEquals(500.0, a.getTcBucketSumNet(9), 1e-9);
    }

    @Test
    void testBetSpreadLinearAndExplicitRampParsing() {
        GameConfig.BetSpread linear = GameConfig.BetSpread.linear(15, 50, 200);
        assertEquals(15, linear.betForTrueCount(-3));
        assertEquals(15, linear.betForTrueCount(0));
        assertEquals(50, linear.betForTrueCount(1));
        assertEquals(100, linear.betForTrueCount(2));
        assertEquals(200, linear.betForTrueCount(4));
        assertEquals(200, linear.betForTrueCount(10), "maxBet must cap high true counts");

        GameConfig.BetSpread ramp = GameConfig.BetSpread.parseRamp("0:25, 1:75, 3:200, 5:400");
        assertEquals(25, ramp.betForTrueCount(-4), "Below lowest TC key uses lowest key's bet");
        assertEquals(25, ramp.betForTrueCount(0));
        assertEquals(75, ramp.betForTrueCount(1));
        assertEquals(75, ramp.betForTrueCount(2), "Between keys uses floor key's bet");
        assertEquals(200, ramp.betForTrueCount(3));
        assertEquals(200, ramp.betForTrueCount(4));
        assertEquals(400, ramp.betForTrueCount(5));
        assertEquals(400, ramp.betForTrueCount(12));

        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.linear(0, 100, 0));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.linear(25, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.linear(25, 100, 10));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.parseRamp(""));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.parseRamp("0:25,bad"));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.parseRamp("0:0"));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BetSpread.parseRamp("x:25"));
    }
}
