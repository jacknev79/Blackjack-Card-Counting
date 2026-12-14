package com.blackjack.engine;

import com.blackjack.config.CountingSystem;
import com.blackjack.config.GameConfig;
import com.blackjack.model.Card;
import com.blackjack.model.Deck;
import com.blackjack.model.Hand;
import com.blackjack.strategy.BlackjackStrategyLoader;
import com.blackjack.strategy.StrategyEngine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class P3ArchitectureTest {

    @Test
    void testGameConfigBuilderAndToBuilder() {
        GameConfig cfg = GameConfig.builder()
                .numPlayers(2)
                .numDummy(1)
                .shoeSize(8)
                .deckPenetrationPct(80.0)
                .numGames(50)
                .hitSoft17(true)
                .doubleAfterSplit(true)
                .lateSurrender(true)
                .countingSystem(CountingSystem.ZEN)
                .seed(1234L)
                .build();

        assertEquals(2, cfg.numPlayers());
        assertEquals(1, cfg.numDummy());
        assertEquals(8, cfg.shoeSize());
        assertEquals(80.0, cfg.deckPenetrationPct(), 1e-9);
        assertEquals(50, cfg.numGames());
        assertTrue(cfg.hitSoft17());
        assertTrue(cfg.doubleAfterSplit());
        assertTrue(cfg.lateSurrender());
        assertEquals(CountingSystem.ZEN, cfg.countingSystem());
        assertEquals(1234L, cfg.seed());

        GameConfig modified = cfg.toBuilder().deckPenetrationPct(65.0).hitSoft17(false).build();
        assertEquals(65.0, modified.deckPenetrationPct(), 1e-9);
        assertFalse(modified.hitSoft17());
        assertEquals(CountingSystem.ZEN, modified.countingSystem());
    }

    @Test
    void testIsolatedStrategyLoaderInstancesDoNotInterfere() {
        GameConfig s17 = GameConfig.builder().hitSoft17(false).doubleAfterSplit(false).numGames(2).build();
        GameConfig h17Das = GameConfig.builder().hitSoft17(true).doubleAfterSplit(true).numGames(2).build();

        BlackjackStrategyLoader s17Strategy = BlackjackStrategyLoader.forConfig(s17);
        BlackjackStrategyLoader h17DasStrategy = BlackjackStrategyLoader.forConfig(h17Das);

        assertNotSame(s17Strategy, h17DasStrategy);
        // Hard 11 vs Ace: S17 hits, H17 doubles
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, s17Strategy.lookupHardFast(1, 11));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, h17DasStrategy.lookupHardFast(1, 11));
        // Pair 4,4 vs 5: NDAS does not split, DAS splits
        assertFalse(s17Strategy.shouldSplitFast(5, 4));
        assertTrue(h17DasStrategy.shouldSplitFast(5, 4));
    }

    @Test
    void testCompositionIsCountingBotAndUnifiedStrategyEngine() {
        GameConfig cfg = GameConfig.builder().numGames(1).lateSurrender(true).build();
        BlackjackStrategyLoader strategy = BlackjackStrategyLoader.forConfig(cfg);

        BlackjackBot counter = new BlackjackBot(1, strategy);
        DummyBot dummy = new DummyBot(-1, null, 0.0, strategy);

        assertTrue(counter.isCountingBot());
        assertFalse(dummy.isCountingBot());
        assertEquals("BlackjackBot1", counter.getName());
        assertEquals("DummyBot-1", dummy.getName());

        // Unified StrategyEngine decision check (Hard 16 vs 10 with late surrender -> SURR)
        Hand h16 = new Hand(new Card('H', "10"), new Card('S', "6"), 25);
        assertEquals("SURR", StrategyEngine.recommendOptimalMove(strategy, cfg, h16, 1, 10, 0, 50));
    }

    @Test
    void testStrongEncapsulationUnmodifiableViewsAndDefensiveCopies() {
        GameConfig cfg = GameConfig.builder().numGames(1).lateSurrender(true).build();
        BlackjackStrategyLoader strategy = BlackjackStrategyLoader.forConfig(cfg);

        // 1. Strategy tables and deviations are deeply immutable
        assertThrows(UnsupportedOperationException.class, () -> strategy.getHardStrategy().clear());
        assertThrows(UnsupportedOperationException.class, () -> strategy.getHardStrategy().get("10").put("16", "S"));
        assertThrows(UnsupportedOperationException.class, () -> strategy.getSoftStrategy().clear());
        assertThrows(UnsupportedOperationException.class, () -> strategy.getSplitStrategy().clear());
        assertThrows(UnsupportedOperationException.class, () -> strategy.getSurrenderStrategy().clear());
        assertThrows(UnsupportedOperationException.class, () -> strategy.getActiveDeviations().clear());

        // 2. Deck and Hand expose unmodifiable card views
        Deck deck = new Deck(1);
        assertThrows(UnsupportedOperationException.class, () -> deck.getDeck().clear());
        Hand hand = new Hand(new Card('H', "10"), new Card('S', "6"), 25);
        assertThrows(UnsupportedOperationException.class, () -> hand.getHand().clear());

        // 3. Player hands and Dealer/Game players are defensively copied and unmodifiable
        BlackjackBot bot = new BlackjackBot(1, strategy);
        bot.addHand(hand);
        assertThrows(UnsupportedOperationException.class, () -> bot.getHands().clear());

        java.util.ArrayList<BlackjackBot> mutableList = new java.util.ArrayList<>();
        mutableList.add(bot);
        Dealer dealer = new Dealer(mutableList, cfg);
        mutableList.clear(); // Mutating caller's list must not affect Dealer
        assertEquals(1, dealer.getPlayers().size());
        assertThrows(UnsupportedOperationException.class, () -> dealer.getPlayers().clear());
    }
}
