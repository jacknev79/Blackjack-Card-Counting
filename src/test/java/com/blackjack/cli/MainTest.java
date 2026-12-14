package com.blackjack.cli;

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
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class MainTest {

    private record ProcessResult(int exitCode, String stdout, String stderr) {}

    private PrintStream originalOut;

    @BeforeEach
    void saveSystemOut() {
        originalOut = System.out;
    }

    @AfterEach
    void restoreSystemOut() {
        System.setOut(originalOut);
    }

    private String runMainInProcess(String... args) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        Main.main(args);
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private ProcessResult runMainInChildJvm(String... cliArgs) throws Exception {
        String javaCmd = ProcessHandle.current().info().command().orElse("java");
        String modulePath = System.getProperty("jdk.module.path");
        List<String> command = new ArrayList<>();
        command.add(javaCmd);

        if (modulePath != null && !modulePath.isBlank()) {
            command.add("-p");
            command.add(modulePath);
            command.add("-m");
            command.add("com.blackjack.sim/com.blackjack.cli.Main");
        } else {
            String classpath = System.getProperty("java.class.path");
            var codeSource = Main.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                String mainClassesDir = Path.of(codeSource.getLocation().toURI()).toString();
                if (!classpath.contains(mainClassesDir)) {
                    classpath = mainClassesDir + File.pathSeparator + classpath;
                }
            }
            command.add("-cp");
            command.add(classpath);
            command.add("com.blackjack.cli.Main");
        }
        command.addAll(Arrays.asList(cliArgs));

        Process process = new ProcessBuilder(command).start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            fail("Child JVM timed out for arguments: " + Arrays.toString(cliArgs));
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    @Test
    void testShortFlagsValidConfigurationRunsSimulation() {
        String output = runMainInProcess("-p", "1", "-d", "1", "-pen", "20", "-s", "2", "-g", "2", "-lsurr", "-h17");

        assertTrue(output.contains("Starting Simulation of 2 Games, with 1 players, 1 dummy bots, and 2 Decks per shoe"));
        assertTrue(output.contains("HitSoft17 is on"));
        assertTrue(output.contains("EarlySurrender is off"));
        assertTrue(output.contains("Late Surrender is on"));
        assertTrue(output.contains("All simulations have successfully completed."));
        assertTrue(output.contains("Average dummy bot table winnings per game: "));
    }

    @Test
    void testLongFlagsWithLateSurrenderAndHitSoft17RunsSimulation() {
        String output = runMainInProcess(
                "--players", "1",
                "--dummy", "1",
                "--penetration-pct", "20",
                "--shoe", "2",
                "--games", "2",
                "--late-surrender",
                "--hit-soft-17"
        );

        assertTrue(output.contains("Starting Simulation of 2 Games, with 1 players, 1 dummy bots, and 2 Decks per shoe"));
        assertTrue(output.contains("HitSoft17 is on"));
        assertTrue(output.contains("EarlySurrender is off"));
        assertTrue(output.contains("Late Surrender is on"));
        assertTrue(output.contains("Penetration: 20.0%"));
        assertTrue(output.contains("All simulations have successfully completed."));
    }

    @Test
    void testEarlySurrenderAndNoSurrenderFlagsOverrideCorrectly() {
        String earlyOutput = runMainInProcess(
                "--players", "1",
                "--dummy", "0",
                "--penetration-pct", "25",
                "--shoe", "1",
                "--games", "2",
                "--late-surrender",
                "--early-surrender"
        );

        assertTrue(earlyOutput.contains("Starting Simulation of 2 Games, with 1 players, 0 dummy bots, and 1 Decks per shoe"));
        assertTrue(earlyOutput.contains("StandSoft17 is on"));
        assertTrue(earlyOutput.contains("EarlySurrender is on"));
        assertTrue(earlyOutput.contains("Late Surrender is off"));
        assertTrue(earlyOutput.contains("All simulations have successfully completed."));

        String noSurrOutput = runMainInProcess(
                "-esurr",
                "--no-surrender",
                "-p", "0",
                "-d", "1",
                "-pen", "20",
                "-s", "1",
                "-g", "1"
        );

        assertTrue(noSurrOutput.contains("Starting Simulation of 1 Games, with 0 players, 1 dummy bots, and 1 Decks per shoe"));
        assertTrue(noSurrOutput.contains("StandSoft17 is on"));
        assertTrue(noSurrOutput.contains("EarlySurrender is off"));
        assertTrue(noSurrOutput.contains("Late Surrender is off"));
        assertTrue(noSurrOutput.contains("All simulations have successfully completed."));
    }

    @Test
    void testAllCasinoRuleCliFlagsParseAndExecuteCorrectly() {
        // 1. Default values
        GameConfig defaults = Main.parseArgs(new String[]{});
        assertEquals(1, defaults.numPlayers());
        assertEquals(4, defaults.numDummy());
        assertEquals(75.0, defaults.deckPenetrationPct(), 1e-9);
        assertEquals(6, defaults.shoeSize());
        assertEquals(1000000, defaults.numGames());
        assertFalse(defaults.earlySurrender());
        assertFalse(defaults.lateSurrender());
        assertFalse(defaults.hitSoft17());
        assertFalse(defaults.doubleAfterSplit());
        assertEquals(0, defaults.maxSplits());
        assertFalse(defaults.resplitAces());
        assertFalse(defaults.hitSplitAces());
        assertFalse(defaults.strictRankSplit());
        assertEquals(GameConfig.DoubleRule.ANY, defaults.doubleRule());
        assertEquals(GameConfig.BlackjackPayout.THREE_TO_TWO, defaults.blackjackPayout());
        assertEquals(0, defaults.burnCards());
        assertFalse(defaults.csm());

        // 2. Enable every optional casino rule via CLI
        GameConfig full = Main.parseArgs(new String[]{
                "-p", "2", "-d", "1", "-s", "6", "-g", "3",
                "--cut-decks", "1.5",
                "-h17", "-lsurr",
                "--das", "-ms", "4", "--rsa", "-hsa", "--strict-rank-split",
                "--double-on", "9-11",
                "-bjp", "6:5",
                "--burn", "2",
                "--csm"
        });
        assertEquals(2, full.numPlayers());
        assertEquals(1, full.numDummy());
        assertEquals(75.0, full.deckPenetrationPct(), 1e-9);
        assertEquals(6, full.shoeSize());
        assertEquals(3, full.numGames());
        assertTrue(full.hitSoft17());
        assertTrue(full.lateSurrender());
        assertFalse(full.earlySurrender());
        assertTrue(full.doubleAfterSplit());
        assertEquals(4, full.maxSplits());
        assertTrue(full.resplitAces());
        assertTrue(full.hitSplitAces());
        assertTrue(full.strictRankSplit());
        assertEquals(GameConfig.DoubleRule.NINE_TO_ELEVEN, full.doubleRule());
        assertEquals(GameConfig.BlackjackPayout.SIX_TO_FIVE, full.blackjackPayout());
        assertEquals(2, full.burnCards());
        assertTrue(full.csm());

        // 3. Toggle flags back off & test remaining enum options
        GameConfig toggledOff = Main.parseArgs(new String[]{
                "--das", "--no-das",
                "--rsa", "--no-rsa",
                "--hit-split-aces", "--no-hit-split-aces",
                "--hit-soft-17", "--stand-soft-17",
                "--max-splits", "2",
                "--double-on", "10-11",
                "--bj-payout", "1:1",
                "--cut-decks", "1.0",
                "--penetration-pct", "80",
                "-s", "4", "-g", "1"
        });
        assertFalse(toggledOff.doubleAfterSplit());
        assertFalse(toggledOff.resplitAces());
        assertFalse(toggledOff.hitSplitAces());
        assertFalse(toggledOff.hitSoft17());
        assertEquals(2, toggledOff.maxSplits());
        assertEquals(GameConfig.DoubleRule.TEN_TO_ELEVEN, toggledOff.doubleRule());
        assertEquals(GameConfig.BlackjackPayout.ONE_TO_ONE, toggledOff.blackjackPayout());
        assertEquals(80.0, toggledOff.deckPenetrationPct(), 1e-9);

        // 4. End-to-end execution with all new rule flags enabled
        String output = runMainInProcess(
                "-p", "1", "-d", "1", "-s", "2", "-g", "2",
                "--das", "--max-splits", "3", "--rsa", "--hit-split-aces", "--strict-rank-split",
                "--double-on", "10-11", "--bj-payout", "6:5", "--burn", "1", "--csm"
        );
        assertTrue(output.contains("Blackjack Payout: 6:5"));
        assertTrue(output.contains("Double On: 10-11"));
        assertTrue(output.contains("DAS: on"));
        assertTrue(output.contains("Max Splits: 3"));
        assertTrue(output.contains("RSA: on"));
        assertTrue(output.contains("Hit Split Aces: on"));
        assertTrue(output.contains("Strict Rank Split: on"));
        assertTrue(output.contains("Burn Cards: 1"));
        assertTrue(output.contains("CSM: on (50 rounds/game)"));
        assertTrue(output.contains("All simulations have successfully completed."));
    }

    @Test
    void testInvalidNewCasinoRuleFlagsThrowIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--double-on", "8-11"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--double-on"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--bj-payout", "2:1"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"-bjp"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--max-splits", "-1"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--burn", "-1"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"-s", "1", "--burn", "52"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--penetration-pct", "0"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--penetration-pct", "101"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--penetration-pct", "NaN"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"-s", "2", "--cut-decks", "2.0"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"-s", "2", "--cut-decks", "-0.5"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--cut-decks"}));
    }

    @Test
    void testPhase2BetSpreadBankrollTableMaxAndSeedCliFlags() {
        // 1. Linear spread + tableMax + bankroll + seed
        GameConfig linear = Main.parseArgs(new String[]{
                "-p", "2", "-d", "1", "-s", "2", "-g", "3",
                "--min-bet", "15", "--bet-per-tc", "50", "--max-bet", "250",
                "--table-max", "200", "--bankroll", "15000", "--seed", "123456789"
        });
        assertEquals(15, linear.betSpread().minBet());
        assertEquals(50, linear.betSpread().betPerTc());
        assertEquals(250, linear.betSpread().maxBet());
        assertEquals(200, linear.tableMax());
        assertEquals(15000.0, linear.bankroll(), 1e-9);
        assertEquals(123456789L, linear.seed());
        assertEquals(15, linear.applyTableMax(linear.betSpread().betForTrueCount(0)));
        assertEquals(200, linear.applyTableMax(linear.betSpread().betForTrueCount(5)));

        // 2. Explicit --ramp overrides linear flags
        GameConfig ramped = Main.parseArgs(new String[]{
                "--min-bet", "10", "--bet-per-tc", "50",
                "--ramp", "0:25,1:75,2:150,4:300",
                "--table-max", "500", "-g", "2"
        });
        assertNotNull(ramped.betSpread().explicitRamp());
        assertEquals(25, ramped.betSpread().betForTrueCount(0));
        assertEquals(75, ramped.betSpread().betForTrueCount(1));
        assertEquals(150, ramped.betSpread().betForTrueCount(3));
        assertEquals(300, ramped.betSpread().betForTrueCount(6));

        // 3. End-to-end Main.main execution prints Phase 2 banner + risk metrics + TC table
        String output = runMainInProcess(
                "-p", "1", "-d", "1", "-s", "2", "-g", "3",
                "--ramp", "0:25,1:100,3:300", "--table-max", "250",
                "--bankroll", "10000", "--seed", "77"
        );
        assertTrue(output.contains("Bet Spread: ramp[0:25,1:100,3:300] | Table Max: 250 | Bankroll: 10000.0 | Seed: 77"));
        assertTrue(output.contains("--- Per Counting Bot Risk Metrics ---"));
        assertTrue(output.contains("--- True Count Bucket Breakdown (Per Counting Seat) ---"));

        // 4. Invalid Phase 2 flag values
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--min-bet", "0"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--bet-per-tc", "-5"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--min-bet", "50", "--max-bet", "25"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--ramp", "bad"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--table-max", "-1"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--bankroll", "0"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--seed", "not-a-long"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--seed"}));
    }

    @Test
    void testAntiHeatCoverCliFlagsParseValidateAndExecute() {
        GameConfig cover = Main.parseArgs(new String[]{
                "-p", "1", "-d", "0", "-s", "2", "-g", "2",
                "--no-split-tens", "--no-insurance", "--max-bet-jump", "2.0",
                "--no-raise-after-loss", "--no-drop-after-win", "--seed", "99"
        });
        assertTrue(cover.coverRules().noSplitTens());
        assertTrue(cover.coverRules().noInsurance());
        assertEquals(2.0, cover.coverRules().maxBetJumpMultiplier(), 1e-9);
        assertTrue(cover.coverRules().noRaiseAfterLoss());
        assertTrue(cover.coverRules().noDropAfterWin());
        assertTrue(cover.coverRules().anyEnabled());

        String output = runMainInProcess(
                "-p", "1", "-d", "0", "-s", "2", "-g", "2",
                "--no-split-tens", "--no-insurance", "--max-bet-jump", "2.0",
                "--no-raise-after-loss", "--no-drop-after-win", "--seed", "99"
        );
        assertTrue(output.contains("Cover: no-split-tens, no-insurance, max-bet-jump=2.0x, no-raise-after-loss, no-drop-after-win"));
        assertTrue(output.contains("All simulations have successfully completed."));

        // Invalid --max-bet-jump values (< 1.0 when non-zero, negative, NaN, missing)
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--max-bet-jump", "0.5"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--max-bet-jump", "-2"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseArgs(new String[]{"--max-bet-jump"}));
    }

    @Test
    void testPhase3CountingSystemWongingSweepExportAndTrainCliFlags(@org.junit.jupiter.api.io.TempDir Path tempDir) throws Exception {
        Path csv = tempDir.resolve("sim.csv");
        Path json = tempDir.resolve("sim.json");

        Main.CliOptions opts = Main.parseCliOptions(new String[]{
                "-p", "1", "-d", "1", "-s", "2", "-g", "2",
                "--count-system", "halves",
                "--wong-in", "2", "--wong-out", "-1",
                "--sweep-pen", "60,75",
                "--csv", csv.toString(),
                "--json", json.toString(),
                "--seed", "55",
                "--train"
        });
        assertEquals(CountingSystem.HALVES, opts.config().countingSystem());
        assertEquals(2, opts.config().wongInTc());
        assertEquals(-1, opts.config().wongOutTc());
        assertEquals(List.of(60.0, 75.0), opts.sweepPen());
        assertEquals(csv, opts.csvPath());
        assertEquals(json, opts.jsonPath());
        assertTrue(opts.trainMode());

        // End-to-end Main.main with sweep + CSV/JSON export
        String output = runMainInProcess(
                "-p", "1", "-d", "1", "-s", "2", "-g", "2",
                "--count-system", "ko", "--wong-in", "1", "--wong-out", "-2",
                "--sweep-pen", "60,75", "--csv", csv.toString(), "--json", json.toString(), "--seed", "11"
        );
        assertTrue(output.contains("=== Penetration Parameter Sweep ==="));
        assertTrue(output.contains("Exported CSV results to:"));
        assertTrue(output.contains("Exported JSON results to:"));
        assertTrue(java.nio.file.Files.exists(csv));
        assertTrue(java.nio.file.Files.exists(json));

        // Validation errors
        assertThrows(IllegalArgumentException.class, () -> Main.parseCliOptions(new String[]{"--count-system", "bogus"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseCliOptions(new String[]{"--wong-in", "1", "--wong-out", "2"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseCliOptions(new String[]{"--sweep-pen", ""}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseCliOptions(new String[]{"--sweep-pen", "120"}));
        assertThrows(IllegalArgumentException.class, () -> Main.parseCliOptions(new String[]{"--sweep-pen", "abc"}));
    }

    @Test
    void testUnknownFlagExitsWithCodeOneInChildJvm() throws Exception {
        ProcessResult result = runMainInChildJvm("--bad");

        assertEquals(1, result.exitCode(), "Unknown CLI flag must exit with code 1");
        assertTrue(result.stderr().contains("Unknown option: '--bad'"), "Unexpected stderr: " + result.stderr());
    }

    @Test
    void testMissingIntegerAfterFlagExitsWithCodeOneInChildJvm() throws Exception {
        ProcessResult result = runMainInChildJvm("-p");

        assertEquals(1, result.exitCode(), "Missing integer after -p must exit with code 1");
        assertTrue(result.stderr().contains("Missing required parameter for option '--players'"),
                "Unexpected stderr: " + result.stderr());
    }

    @Test
    void testNonIntegerFlagValueExitsWithCodeOneInChildJvm() throws Exception {
        ProcessResult result = runMainInChildJvm("-p", "abc");

        assertEquals(1, result.exitCode(), "Non-integer value after -p must exit with code 1");
        assertTrue(result.stderr().contains("Invalid value for option '--players'"),
                "Unexpected stderr: " + result.stderr());
    }

    @Test
    void testZeroGamesExitsWithCodeOneInChildJvm() throws Exception {
        ProcessResult result = runMainInChildJvm("-g", "0");

        assertEquals(1, result.exitCode(), "Zero games (-g 0) must exit with code 1");
        assertTrue(result.stderr().contains("Invalid simulation parameters"));
    }

    @Test
    void testInvalidZeroPlayersZeroDummyAndInvalidShoeExitWithCodeOne() throws Exception {
        ProcessResult noBotsResult = runMainInChildJvm("-p", "0", "-d", "0", "-g", "1");
        assertEquals(1, noBotsResult.exitCode(), "0 players and 0 dummy bots must exit with code 1");
        assertTrue(noBotsResult.stderr().contains("Invalid simulation parameters"));

        ProcessResult zeroShoeResult = runMainInChildJvm("-s", "0", "-g", "1");
        assertEquals(1, zeroShoeResult.exitCode(), "0 shoe size must exit with code 1");
        assertTrue(zeroShoeResult.stderr().contains("Invalid simulation parameters"));
    }

    @Test
    void testNegativeParametersAndLongFlagParseErrorsExitWithCodeOneInChildJvm() throws Exception {
        ProcessResult negPlayers = runMainInChildJvm("-p", "-1", "-d", "1", "-g", "1");
        assertEquals(1, negPlayers.exitCode(), "Negative players must exit with code 1");
        assertTrue(negPlayers.stderr().contains("Invalid simulation parameters"));

        ProcessResult negDummy = runMainInChildJvm("-p", "1", "-d", "-1", "-g", "1");
        assertEquals(1, negDummy.exitCode(), "Negative dummy bots must exit with code 1");
        assertTrue(negDummy.stderr().contains("Invalid simulation parameters"));

        ProcessResult negShoe = runMainInChildJvm("-s", "-2", "-g", "1");
        assertEquals(1, negShoe.exitCode(), "Negative shoe size must exit with code 1");
        assertTrue(negShoe.stderr().contains("Invalid simulation parameters"));

        ProcessResult negGames = runMainInChildJvm("-g", "-5");
        assertEquals(1, negGames.exitCode(), "Negative games must exit with code 1");
        assertTrue(negGames.stderr().contains("Invalid simulation parameters"));

        ProcessResult missingLongVal = runMainInChildJvm("--games");
        assertEquals(1, missingLongVal.exitCode(), "Missing integer after --games must exit with code 1");
        assertTrue(missingLongVal.stderr().contains("Missing required parameter for option '--games'"),
                "Unexpected stderr: " + missingLongVal.stderr());

        ProcessResult invalidLongVal = runMainInChildJvm("--shoe", "xyz");
        assertEquals(1, invalidLongVal.exitCode(), "Invalid integer for --shoe must exit with code 1");
        assertTrue(invalidLongVal.stderr().contains("Invalid value for option '--shoe'"),
                "Unexpected stderr: " + invalidLongVal.stderr());
    }

    @Test
    void testPicocliHelpVersionSubcommandsEqualsSyntaxAndArgfile(@org.junit.jupiter.api.io.TempDir Path tempDir) throws Exception {
        // 1. --help and --version exit with code 0
        ByteArrayOutputStream helpBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(helpBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("--help"));
        String helpText = helpBuf.toString(StandardCharsets.UTF_8);
        assertTrue(helpText.contains("Usage: blackjack"));
        assertTrue(helpText.contains("sim"));
        assertTrue(helpText.contains("sweep"));
        assertTrue(helpText.contains("train"));

        ByteArrayOutputStream verBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(verBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("--version"));
        assertTrue(verBuf.toString(StandardCharsets.UTF_8).contains("BlackjackSim 1.0"));

        // 2. sim subcommand with --flag=value syntax
        ByteArrayOutputStream simBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(simBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("sim", "--players=1", "--dummy=1", "--shoe=2", "--games=2", "--seed=42"));
        assertTrue(simBuf.toString(StandardCharsets.UTF_8).contains("All simulations have successfully completed."));

        // 3. sweep subcommand with --penetrations
        ByteArrayOutputStream sweepBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(sweepBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("sweep", "--penetrations=60,75", "-p", "1", "-d", "0", "-s", "2", "-g", "2", "--seed", "7"));
        assertTrue(sweepBuf.toString(StandardCharsets.UTF_8).contains("=== Penetration Parameter Sweep ==="));

        // 4. sweep subcommand missing required --penetrations returns exit code 1
        assertEquals(1, Main.execute("sweep", "-g", "2"));

        // 5. train subcommand parsing
        Main.CliOptions trainOpts = Main.parseCliOptions(new String[]{"train", "--shoe=6", "--count-system=zen", "--h17".replace("--h17", "-h17")});
        assertTrue(trainOpts.trainMode());
        assertEquals(CountingSystem.ZEN, trainOpts.config().countingSystem());
        assertTrue(trainOpts.config().hitSoft17());

        // 6. @argfile preset support + CLI override
        Path preset = tempDir.resolve("vegas-h17.args");
        java.nio.file.Files.writeString(preset,
                "--shoe 6\n--hit-soft-17\n--das\n--late-surrender\n--games 500\n",
                StandardCharsets.UTF_8);
        GameConfig fromPreset = Main.parseArgs(new String[]{"sim", "@" + preset, "--games", "5"});
        assertEquals(6, fromPreset.shoeSize());
        assertTrue(fromPreset.hitSoft17());
        assertTrue(fromPreset.doubleAfterSplit());
        assertTrue(fromPreset.lateSurrender());
        assertEquals(5, fromPreset.numGames(), "CLI flag should override value from @argfile preset");
    }

    @Test
    void testCliDeviationPresetsCustomFileInlineRulesAndValidation(@org.junit.jupiter.api.io.TempDir Path tempDir) throws Exception {
        // 1. Default preset is illustrious18 (18 active rules)
        GameConfig defaultCfg = Main.parseArgs(new String[]{});
        assertEquals(18, defaultCfg.deviations().rulesFor(false).size());
        assertEquals("illustrious18 (18 rules)", defaultCfg.deviations().describe(false));

        // 2. --no-deviations disables all deviations
        GameConfig noDevs = Main.parseArgs(new String[]{"--no-deviations", "-g", "1"});
        assertTrue(noDevs.deviations().rulesFor(false).isEmpty());
        assertEquals("none (0 rules)", noDevs.deviations().describe(false));

        // 3. --deviations i18,fab4 + --deviations-file + repeatable --dev / --deviation overrides and :OFF removal
        Path customDevs = tempDir.resolve("user.deviations");
        java.nio.file.Files.writeString(customDevs,
                "# Custom user indices\nA,8v4 >= 3 : D\n16v8 >= 7 : S\n",
                StandardCharsets.UTF_8);

        GameConfig layered = Main.parseArgs(new String[]{
                "sim",
                "-p", "1", "-d", "0", "-s", "2", "-g", "2",
                "-lsurr",
                "--deviations", "i18,fab4",
                "--deviations-file", customDevs.toString(),
                "--dev", "INS:4+",
                "--deviation", "12v4:OFF",
                "--dev", "9,9v7:3+:SPLIT"
        });
        // 18 (i18) + 4 (fab4 on S17) + 2 (file) + 1 (9,9v7) - 1 (12v4:OFF) = 24 active rules (INS:4+ replaced INS>=3)
        assertEquals(24, layered.deviations().rulesFor(false).size());
        assertFalse(layered.deviations().shouldTakeInsurance(false, 3));
        assertTrue(layered.deviations().shouldTakeInsurance(false, 4));

        // 4. End-to-end simulation prints active Deviations summary in banner
        String output = runMainInProcess(
                "sim", "-p", "1", "-d", "0", "-s", "2", "-g", "2", "-lsurr",
                "--deviations", "i18,fab4",
                "--deviations-file", customDevs.toString(),
                "--dev", "16v8:7+:S",
                "--seed", "42"
        );
        assertTrue(output.contains("Deviations: illustrious18+fab4+file:user.deviations+cli(1)"));
        assertTrue(output.contains("All simulations have successfully completed."));

        // 5. Invalid deviation preset, missing file, and malformed --dev fail fast with IllegalArgumentException / exit code 1
        assertThrows(IllegalArgumentException.class,
                () -> Main.parseArgs(new String[]{"--deviations", "nonexistent_preset"}));
        assertThrows(IllegalArgumentException.class,
                () -> Main.parseArgs(new String[]{"--deviations-file", tempDir.resolve("missing.deviations").toString()}));
        assertThrows(IllegalArgumentException.class,
                () -> Main.parseArgs(new String[]{"--dev", "20v6:4+:SPLIT"}));

        ProcessResult badDevJvm = runMainInChildJvm("--dev", "invalid_rule_syntax", "-g", "1");
        assertEquals(1, badDevJvm.exitCode(), "Malformed --dev flag must exit with code 1");
    }

    @Test
    void testPersistentUserDeviationsSubcommandsClashOverrideAndClear(@org.junit.jupiter.api.io.TempDir Path tempDir) {
        Path userFile = tempDir.resolve("my-user.deviations");

        // 1. Add persistent user deviations via `deviations add` (separate file from standard presets)
        ByteArrayOutputStream addBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(addBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("deviations", "add",
                "--user-deviations-file", userFile.toString(),
                "16v10:2+:S", "16v8:7+:S", "INS:4+"));
        assertTrue(java.nio.file.Files.exists(userFile));
        assertTrue(addBuf.toString(StandardCharsets.UTF_8).contains("Saved 3 user deviation(s)"));

        // 2. List saved user deviations via `deviations list`
        ByteArrayOutputStream listBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(listBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("deviations", "list", "--user-deviations-file", userFile.toString()));
        String listOut = listBuf.toString(StandardCharsets.UTF_8);
        assertTrue(listOut.contains("16v10>=2:S"));
        assertTrue(listOut.contains("16v8>=7:S"));
        assertTrue(listOut.contains("INS>=4"));

        // 3. Subsequent `sim` automatically loads standard i18 + user file, with user winning on clashes
        GameConfig withUser = Main.parseArgs(new String[]{
                "sim", "--user-deviations-file", userFile.toString(), "-g", "1"
        });
        assertTrue(withUser.deviations().description().contains("illustrious18+user(3)"));
        BlackjackStrategyLoader withUserLoader = BlackjackStrategyLoader.forConfig(withUser);
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, withUserLoader.lookupHardDeviationFast(10, 16, 0),
                "User 16v10>=2:S must override clashing standard 16v10>=0:S");
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, withUserLoader.lookupHardDeviationFast(10, 16, 2));
        assertFalse(withUserLoader.shouldTakeInsuranceFast(3), "User INS>=4 must override standard INS>=3");
        assertTrue(withUserLoader.shouldTakeInsuranceFast(4));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, withUserLoader.lookupHardDeviationFast(8, 16, 7));

        // 4. --ignore-user-deviations skips user file for that run without deleting it
        GameConfig ignored = Main.parseArgs(new String[]{
                "sim", "--user-deviations-file", userFile.toString(), "--ignore-user-deviations", "-g", "1"
        });
        assertEquals("illustrious18 (18 rules)", ignored.deviations().describe(false));
        assertTrue(java.nio.file.Files.exists(userFile));

        // 5. `deviations remove` removes a single user rule, restoring standard 16v10 while keeping others
        assertEquals(0, Main.execute("deviations", "remove",
                "--user-deviations-file", userFile.toString(), "16v10"));
        GameConfig afterRemove = Main.parseArgs(new String[]{
                "sim", "--user-deviations-file", userFile.toString(), "-g", "1"
        });
        BlackjackStrategyLoader afterRemoveLoader = BlackjackStrategyLoader.forConfig(afterRemove);
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, afterRemoveLoader.lookupHardDeviationFast(10, 16, 0));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, afterRemoveLoader.lookupHardDeviationFast(8, 16, 7));

        // 6. `deviations clear` deletes user file without touching standard deviations
        ByteArrayOutputStream clearBuf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(clearBuf, true, StandardCharsets.UTF_8));
        assertEquals(0, Main.execute("deviations", "clear", "--user-deviations-file", userFile.toString()));
        assertTrue(clearBuf.toString(StandardCharsets.UTF_8).contains("Standard deviations are untouched"));
        assertFalse(java.nio.file.Files.exists(userFile));

        GameConfig afterClear = Main.parseArgs(new String[]{
                "sim", "--user-deviations-file", userFile.toString(), "-g", "1"
        });
        assertEquals("illustrious18 (18 rules)", afterClear.deviations().describe(false));
        BlackjackStrategyLoader afterClearLoader = BlackjackStrategyLoader.forConfig(afterClear);
        assertTrue(afterClearLoader.shouldTakeInsuranceFast(3));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, afterClearLoader.lookupHardDeviationFast(8, 16, 7));

        // 7. Inline --add-deviation and --clear-user-deviations flags on `sim`
        GameConfig addedInline = Main.parseArgs(new String[]{
                "sim", "--user-deviations-file", userFile.toString(),
                "--add-deviation", "A,8v4:3+:D", "-g", "1"
        });
        assertTrue(java.nio.file.Files.exists(userFile));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE,
                BlackjackStrategyLoader.forConfig(addedInline).lookupSoftDeviationFast(4, 8, 3));

        GameConfig clearedInline = Main.parseArgs(new String[]{
                "sim", "--user-deviations-file", userFile.toString(),
                "--clear-user-deviations", "-g", "1"
        });
        assertFalse(java.nio.file.Files.exists(userFile));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE,
                BlackjackStrategyLoader.forConfig(clearedInline).lookupSoftDeviationFast(4, 8, 3));
    }
}
