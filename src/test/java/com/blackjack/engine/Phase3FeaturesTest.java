package com.blackjack.engine;

import com.blackjack.config.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.*;

public class Phase3FeaturesTest {

    @Test
    void testAllCountingSystemsTagsBalanceAndInitialRunningCount() {
        Card ace = new Card('S', "A");
        Card two = new Card('C', "2");
        Card five = new Card('D', "5");
        Card seven = new Card('H', "7");
        Card nine = new Card('S', "9");
        Card king = new Card('H', "K");

        // Hi-Lo: balanced, scale 1
        assertTrue(CountingSystem.HILO.isBalanced());
        assertEquals(0, CountingSystem.HILO.initialRunningCount(6));
        assertEquals(1, CountingSystem.HILO.tag(two));
        assertEquals(0, CountingSystem.HILO.tag(seven));
        assertEquals(-1, CountingSystem.HILO.tag(king));
        assertEquals(-1, CountingSystem.HILO.tag(ace));

        // KO: unbalanced, IRC = 4 - 4*shoeSize, 7 is +1, no deck division
        assertFalse(CountingSystem.KO.isBalanced());
        assertEquals(-20, CountingSystem.KO.initialRunningCount(6));
        assertEquals(1, CountingSystem.KO.tag(seven));
        assertEquals(6, CountingSystem.KO.trueCount(6, 156));

        // Hi-Opt I: 2 and A are 0
        assertEquals(0, CountingSystem.HIOPT1.tag(two));
        assertEquals(0, CountingSystem.HIOPT1.tag(ace));
        assertEquals(1, CountingSystem.HIOPT1.tag(five));

        // Hi-Opt II: scale 2, 5 is +2, 10 is -2, A is 0
        assertEquals(2, CountingSystem.HIOPT2.scale());
        assertEquals(2, CountingSystem.HIOPT2.tag(five));
        assertEquals(-2, CountingSystem.HIOPT2.tag(king));
        assertEquals(0, CountingSystem.HIOPT2.tag(ace));
        assertEquals(2, CountingSystem.HIOPT2.trueCount(8, 104)); // 8 / (2 * 2 decks) = 2

        // Omega II: 9 is -1, 5 is +2
        assertEquals(-1, CountingSystem.OMEGA2.tag(nine));
        assertEquals(2, CountingSystem.OMEGA2.tag(five));

        // Wong Halves (x2): 5 is +3, 2 is +1, 9 is -1, A is -2
        assertEquals(3, CountingSystem.HALVES.tag(five));
        assertEquals(1, CountingSystem.HALVES.tag(two));
        assertEquals(-1, CountingSystem.HALVES.tag(nine));
        assertEquals(-2, CountingSystem.HALVES.tag(ace));

        // Zen: A is -1, K is -2, 5 is +2
        assertEquals(-1, CountingSystem.ZEN.tag(ace));
        assertEquals(-2, CountingSystem.ZEN.tag(king));
        assertEquals(2, CountingSystem.ZEN.tag(five));

        // Parsing & null handling
        assertEquals(CountingSystem.HALVES, CountingSystem.fromCli("HALVES"));
        assertThrows(IllegalArgumentException.class, () -> CountingSystem.fromCli("unknown"));
        assertThrows(IllegalArgumentException.class, () -> CountingSystem.fromCli(null));
        assertEquals(0, CountingSystem.HILO.tag(null));
    }

    @Test
    void testWongingSitOutAndReEntrySkipsCardsAndHandsWhenOut() {
        GameConfig wongConfig = new GameConfig(
                1, 1, 75.0, 2, 1,
                false, false, false,
                false, 0, false, false, false,
                GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO,
                0, false, GameConfig.BetSpread.DEFAULT, 0, null, 123L,
                GameConfig.CoverRules.NONE, CountingSystem.HILO,
                2, -1
        );
        BlackjackStrategyLoader.initialize(wongConfig);

        BlackjackBot counter = new BlackjackBot(1);
        DummyBot dummy = new DummyBot(-1);
        ArrayList<BlackjackBot> table = new ArrayList<>();
        table.add(counter);
        table.add(dummy);

        // At TC = 0 on shoe entry with wongIn = 2 -> sits out
        assertTrue(counter.updateWongStatus(0));
        assertTrue(counter.isSittingOut());

        // DummyBot never sits out
        assertFalse(dummy.updateWongStatus(-5));

        // At TC = 2 -> wongs in
        assertFalse(counter.updateWongStatus(2));
        assertFalse(counter.isSittingOut());
        counter.recordRoundOutcome(200, 200.0);

        // Drops to TC = 0 (above wongOut = -1) -> stays in
        assertFalse(counter.updateWongStatus(0));

        // Drops to TC = -1 (<= wongOut) -> wongs out
        assertTrue(counter.updateWongStatus(-1));

        // Verify Dealer.deal skips sitting-out counter (deals 0 hands and bet 0)
        Dealer dealer = new Dealer(table, wongConfig);
        dealer.setRunningCount(-10); // TC < 0 -> counter sits out
        dealer.deal();
        assertEquals(0, counter.getBet());
        assertTrue(counter.getHands().isEmpty(), "Sitting-out counter must not be dealt cards");
        assertEquals(1, dummy.getHands().size(), "DummyBot still plays while counter sits out");
    }

    @Test
    void testSweepPenetrationAndCsvJsonExport(@TempDir Path tempDir) throws Exception {
        GameConfig base = GameConfig.builder()
                .numPlayers(1)
                .numDummy(1)
                .shoeSize(2)
                .numGames(4)
                .countingSystem(CountingSystem.KO)
                .seed(777L)
                .build();
        BlackjackStrategyLoader.initialize(base);

        List<LaunchSimulation.SimulationResult> results = LaunchSimulation.runPenetrationSweep(base, List.of(50.0, 75.0));
        assertEquals(2, results.size());
        assertEquals(50.0, results.get(0).config().deckPenetrationPct(), 1e-9);
        assertEquals(75.0, results.get(1).config().deckPenetrationPct(), 1e-9);

        Path csv = tempDir.resolve("out/results.csv");
        Path json = tempDir.resolve("out/results.json");
        LaunchSimulation.exportCsv(csv, results);
        LaunchSimulation.exportJson(json, results);

        String csvText = Files.readString(csv, StandardCharsets.UTF_8);
        String jsonText = Files.readString(json, StandardCharsets.UTF_8);

        assertTrue(csvText.contains("penetration_pct,shoe_size,num_games"));
        assertTrue(csvText.contains("50.00,2,4,1,1,ko,"));
        assertTrue(csvText.contains("75.00,2,4,1,1,ko,"));
        assertTrue(jsonText.contains("\"countingSystem\": \"ko\""));
        assertTrue(jsonText.contains("\"penetrationPct\": 50.00"));
        assertTrue(jsonText.contains("\"penetrationPct\": 75.00"));
    }

    @Test
    void testTrainerSessionEvaluatesDecisionsAndCountQuiz() {
        GameConfig cfg = GameConfig.builder()
                .shoeSize(2)
                .seed(101L)
                .build();
        // Play 1 round: bet 25, then stand ('s') until round ends, skip count quiz, then quit ('q')
        String simulatedInput = "25\ns\ns\ns\ns\nskip\nq\n";
        Scanner scanner = new Scanner(new ByteArrayInputStream(simulatedInput.getBytes(StandardCharsets.UTF_8)));
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();

        TrainerSession session = new TrainerSession(cfg, scanner, new PrintStream(outBuf, true, StandardCharsets.UTF_8));
        session.run();

        String transcript = outBuf.toString(StandardCharsets.UTF_8);
        assertTrue(transcript.contains("=== Interactive Card Counting Trainer ==="));
        assertTrue(transcript.contains("=== Trainer Session Summary ==="));
        assertEquals(1, session.getRoundsPlayed());

        // Direct optimal recommendation check with True Count deviations:
        // Hard 16 vs 10 (no surrender): Hit at TC < 0, Stand at TC >= 0 (Illustrious 18)
        Hand hard16 = new Hand(new Card('H', "10"), new Card('C', "6"), 25);
        assertEquals("H", session.recommendOptimalMove(hard16, 1, "10", -1, 50));
        assertEquals("S", session.recommendOptimalMove(hard16, 1, "10", 0, 50));
        // Hard 15 vs 10 (no surrender): Hit at TC 0, Stand at TC >= 4
        Hand hard15 = new Hand(new Card('H', "10"), new Card('C', "5"), 25);
        assertEquals("H", session.recommendOptimalMove(hard15, 1, "10", 0, 50));
        assertEquals("S", session.recommendOptimalMove(hard15, 1, "10", 4, 50));
        // Pair of 10s vs 6: Stand at TC 0, Split at TC >= 4
        Hand pair10 = new Hand(new Card('H', "10"), new Card('C', "K"), 25);
        assertEquals("S", session.recommendOptimalMove(pair10, 1, "6", 0, 50));
        assertEquals("SPLIT", session.recommendOptimalMove(pair10, 1, "6", 4, 50));
        // Pair of 8s vs 10 -> SPLIT
        Hand pair8 = new Hand(new Card('H', "8"), new Card('C', "8"), 25);
        assertEquals("SPLIT", session.recommendOptimalMove(pair8, 1, "10", 0, 50));
    }
}
