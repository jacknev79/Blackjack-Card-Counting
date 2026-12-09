package com.blackjack.engine;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class P0P1ImprovementsTest {

    @Test
    void testGameConfigCompactConstructorValidatesInvariants() {
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(-1, 0, 75.0, 6, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, -1, 75.0, 6, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 0, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, -2, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 6, -1, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, -0.1, 6, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 100.1, 6, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, Double.NaN, 6, 10, false, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 1, 10, false, false, false,
                        false, -1, false, false, false, null, null, 0, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 1, 10, false, false, false,
                        false, 0, false, false, false, null, null, 52, false));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 1, 10, false, false, false,
                        false, 0, false, false, false, null, null, 0, false,
                        GameConfig.BetSpread.DEFAULT, -10, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 1, 10, false, false, false,
                        false, 0, false, false, false, null, null, 0, false,
                        GameConfig.BetSpread.DEFAULT, 0, -500.0, null));
        assertThrows(IllegalArgumentException.class,
                () -> new GameConfig(1, 0, 75.0, 1, 10, false, false, false,
                        false, 0, false, false, false, null, null, 0, false,
                        GameConfig.BetSpread.DEFAULT, 0, null, null,
                        GameConfig.CoverRules.NONE, CountingSystem.HILO, 1, 1));
    }

    @Test
    void testDeckRejectsNegativeShoeSizeAndResetReusesFlyweightCards() {
        assertThrows(IllegalArgumentException.class, () -> new Deck(-1));
        Deck deck = new Deck(1, new Random(7L));
        ArrayList<Card> backingList = deck.getDeck();
        assertEquals(52, backingList.size());

        // Drain half the shoe and reset in-place
        for (int i = 0; i < 26; i++) {
            assertNotNull(deck.takeCard());
        }
        assertEquals(26, deck.getDeck().size());

        deck.reset(2, new Random(7L));
        assertSame(backingList, deck.getDeck(), "reset() must reuse the backing ArrayList");
        assertEquals(104, deck.getDeck().size());
        assertThrows(IllegalArgumentException.class, () -> deck.reset(-1, null));
    }

    @Test
    void testStrategyLoaderStrictCategoryFailsFastOnMissingResource() {
        GameConfig cfg = new GameConfig(1, 0, 75.0, 6, 1, false, false, false);
        BlackjackStrategyLoader.initialize(cfg);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> loader.loadCategoryStrict("missing_strategy_dir"));
        assertTrue(ex.getMessage().contains("/missing_strategy_dir/"));
    }

    @Test
    void testDealerUpCardThrowsIllegalStateWhenNoHandDealt() {
        GameConfig cfg = new GameConfig(1, 0, 75.0, 2, 1, false, false, false);
        Dealer dealer = new Dealer(new ArrayList<>(), cfg);
        assertThrows(IllegalStateException.class, dealer::upCard);
    }

    @Test
    void testWelfordChanVarianceNumericalStabilityAndParallelMerge() {
        // Large offset where naive E[X^2] - E[X]^2 loses precision
        double base = 1e8;
        SimulationStats partA = new SimulationStats();
        SimulationStats partB = new SimulationStats();

        for (int i = 0; i < 500; i++) {
            partA.recordBotRound(1, 100, base + 1.0);
            partA.recordBotRound(1, 100, base - 1.0);
            partB.recordBotRound(1, 100, base + 1.0);
            partB.recordBotRound(1, 100, base - 1.0);
        }

        partA.merge(partB);
        SimulationStats.RiskMetrics m = partA.perBotMetrics(100.0);
        assertEquals(2000, m.rounds());
        assertEquals(base, m.meanPerRound(), 1e-6);
        assertEquals(1.0, m.variancePerRound(), 1e-6,
                "Welford/Chan variance must remain exact (1.0) even with 1e8 offset");
        assertEquals(1.0, m.sdPerRound(), 1e-6);
    }
}
