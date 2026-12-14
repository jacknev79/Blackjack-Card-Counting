package com.blackjack.strategy;

import com.blackjack.config.GameConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class BlackjackStrategyLoaderTest {

    private final PrintStream originalErr = System.err;

    @BeforeEach
    public void resetSingletonBeforeEachTest() {
        BlackjackStrategyLoader.resetSingletonForTesting();
    }

    @AfterEach
    public void restoreSystemErr() {
        System.setErr(originalErr);
    }

    @Test
    public void testGetInstanceThrowsExceptionWhenUninitialized() {
        assertThrows(IllegalStateException.class, BlackjackStrategyLoader::getInstance);
    }

    @Test
    public void testSingletonIdentity() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);

        BlackjackStrategyLoader instance1 = BlackjackStrategyLoader.getInstance();
        BlackjackStrategyLoader instance2 = BlackjackStrategyLoader.getInstance();

        assertSame(instance1, instance2, "getInstance() must always point to the exact same memory reference");
    }

    @Test
    public void testClasspathIllustrious18DeviationsLoading() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        assertEquals(18, loader.getActiveDeviations().size(), "All 18 Illustrious deviations should load from classpath");
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(10, 15, 4),
                "At True Count 4 against a 10 upcard, a player total of 15 should Stand");
    }

    @Test
    public void testParseMove_StandardS17vsH17Splits() {
        BlackjackStrategyLoader h17Loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));
        BlackjackStrategyLoader.ParsedMoveResult resultH17 = h17Loader.parseMove("S | H");
        assertEquals("H", resultH17.standardMove(), "Should choose the second move (index 1) when hitSoft17 is TRUE");

        BlackjackStrategyLoader s17Loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, false));
        BlackjackStrategyLoader.ParsedMoveResult resultS17 = s17Loader.parseMove("S | H");
        assertEquals("S", resultS17.standardMove(), "Should choose the first move (index 0) when hitSoft17 is FALSE");
    }

    @Test
    public void testParseMove_SurrenderEdgeCases() {
        BlackjackStrategyLoader noSurr = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, false, false, true));
        BlackjackStrategyLoader.ParsedMoveResult res1 = noSurr.parseMove("H | SURR");
        assertFalse(res1.shouldSurrender(), "Surrender flag must be false if surrender is turned off in config");
        assertEquals("H", res1.standardMove(), "The fallback move should still extract cleanly");

        BlackjackStrategyLoader s17Surr = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, false));
        BlackjackStrategyLoader.ParsedMoveResult res2 = s17Surr.parseMove("H | SURR");
        assertTrue(res2.shouldSurrender(), "Universal SURR token should trigger true under standard S17");
        assertEquals("H", res2.standardMove(), "Fallback play path must be mapped");

        BlackjackStrategyLoader.ParsedMoveResult res3 = s17Surr.parseMove("H | SURR_H17");
        assertFalse(res3.shouldSurrender(), "SURR_H17 should resolve to false if game rules run on S17");

        BlackjackStrategyLoader h17Surr = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));
        BlackjackStrategyLoader.ParsedMoveResult res4 = h17Surr.parseMove("H | SURR_H17");
        assertTrue(res4.shouldSurrender(), "SURR_H17 should resolve to true if game rules run on H17");
    }

    @Test
    public void testParseMove_ComplexThreeTierSplit() {
        BlackjackStrategyLoader s17Loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, false));

        BlackjackStrategyLoader.ParsedMoveResult s17Result = s17Loader.parseMove("S | H | SURR_H17");
        assertEquals("S", s17Result.standardMove(), "S17 configuration must extract the first index option");
        assertFalse(s17Result.shouldSurrender(), "S17 configuration must skip H17 conditional surrender rules");

        BlackjackStrategyLoader.ParsedMoveResult s17UniversalSurr = s17Loader.parseMove("S | H | SURR");
        assertEquals("S", s17UniversalSurr.standardMove());
        assertTrue(s17UniversalSurr.shouldSurrender(), "Universal SURR must apply on S17 even with S|H split");

        BlackjackStrategyLoader h17Loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        BlackjackStrategyLoader.ParsedMoveResult h17Result = h17Loader.parseMove("S | H | SURR_H17");
        assertEquals("H", h17Result.standardMove(), "H17 configuration must extract the second index option");
        assertTrue(h17Result.shouldSurrender(), "H17 configuration must execute active conditional surrender rules");

        BlackjackStrategyLoader.ParsedMoveResult h17UniversalSurr = h17Loader.parseMove("S | H | SURR");
        assertEquals("H", h17UniversalSurr.standardMove());
        assertTrue(h17UniversalSurr.shouldSurrender());
    }

    @Test
    public void testStrategyMapsAreLoadedFromClasspathAndDeeplyUnmodifiable() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(config);

        assertFalse(loader.getHardStrategy().isEmpty(), "Hard strategy map should not be empty");
        assertFalse(loader.getSoftStrategy().isEmpty(), "Soft strategy map should not be empty");
        assertFalse(loader.getSplitStrategy().isEmpty(), "Split strategy map should not be empty");

        assertTrue(loader.getHardStrategy().containsKey("10"), "Should contain dealer upcard 10");
        assertTrue(loader.getSoftStrategy().containsKey("1"), "Should contain dealer upcard A");
        assertTrue(loader.getSplitStrategy().containsKey("2"), "Should contain dealer upcard 2");

        // Strong encapsulation: outer and inner strategy maps must reject all external mutations
        assertThrows(UnsupportedOperationException.class, () -> loader.getHardStrategy().remove("10"));
        assertThrows(UnsupportedOperationException.class, () -> loader.getHardStrategy().get("10").put("16", "S"));
        assertThrows(UnsupportedOperationException.class, () -> loader.getSoftStrategy().clear());
        assertThrows(UnsupportedOperationException.class, () -> loader.getSoftStrategy().get("6").clear());
        assertThrows(UnsupportedOperationException.class, () -> loader.getSplitStrategy().remove("2"));
        assertThrows(UnsupportedOperationException.class, () -> loader.getSplitStrategy().get("2").put("8", "dont_split"));
        assertThrows(UnsupportedOperationException.class, () -> loader.getSurrenderStrategy().clear());
        assertThrows(UnsupportedOperationException.class, () -> loader.getSurrenderStrategy().get("10").put("16", false));
        assertThrows(UnsupportedOperationException.class, () -> loader.getActiveDeviations().clear());
    }

    @Test
    public void testLoadPropertiesFromClasspath_MissingResourceHandlesGracefully() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        Map<String, Map<String, Boolean>> surrenderTarget = new HashMap<>();
        Map<String, String> result = loader.loadPropertiesFromClasspath("/hard/non_existent_upcard.properties", "99", surrenderTarget);

        assertNotNull(result, "Method should return an empty map, not null, when stream is null");
        assertTrue(result.isEmpty(), "Returned map should be empty when resource is not found");
        assertTrue(errContent.toString(StandardCharsets.UTF_8).contains("/hard/non_existent_upcard.properties"),
                "Missing resource should log a FileNotFoundException diagnostic to System.err");
        assertNotNull(surrenderTarget.get("99"),
                "Surrender strategy entry for missing upcard should still be initialized to an empty map");
        assertFalse(loader.shouldSurrender("99", "16"),
                "shouldSurrender must return false cleanly for missing upcard file");
    }

    @Test
    public void testStrategyLookup_HardHand() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        String actualMove = loader.getHardStrategy().get("6").get("11");
        assertEquals("D", actualMove, "Incorrect move loaded for Hard 11 vs 6");
    }

    @Test
    public void testStrategyLookup_SoftHand() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        String actualMove = loader.getSoftStrategy().get("2").get("6");
        assertEquals("H", actualMove, "Incorrect move loaded for Soft 17 (A,6) vs 2");
    }

    @Test
    public void testStrategyLookup_SplitHand() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        String actualMove = loader.getSplitStrategy().get("10").get("8");
        assertEquals("split", actualMove, "Incorrect move loaded for Split 8,8 vs 10");
    }

    @Test
    public void testSurrenderLookup_SafeHandlingOfMissingKeys() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        assertFalse(loader.shouldSurrender("INVALID_DEALER", "16"));
        assertFalse(loader.shouldSurrender("10", "INVALID_PLAYER"));
        assertFalse(loader.shouldSurrender(null, "16"));
        assertFalse(loader.shouldSurrender("10", null));
        assertFalse(loader.shouldSurrender("10", "11"));
    }

    @Test
    public void testSurrenderLookup_ValidSurrenderScenario() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 1000000, true, false, true));

        assertTrue(loader.shouldSurrender("10", "16"), "Hard 16 vs 10 should trigger a surrender");
    }

    @Test
    public void testLateSurrenderConfigEnablesSurrenderAndReinitializeUpdatesConfig() {
        GameConfig noSurrConfig = new GameConfig(1, 0, 5, 6, 100, false, false, false);
        BlackjackStrategyLoader.initialize(noSurrConfig);
        assertFalse(BlackjackStrategyLoader.getInstance().shouldSurrender("10", "16"),
                "Surrender must be disabled when both early and late surrender are false");

        GameConfig lateSurrConfig = new GameConfig(1, 0, 5, 6, 100, false, true, false);
        BlackjackStrategyLoader.initialize(lateSurrConfig);
        assertTrue(BlackjackStrategyLoader.getInstance().shouldSurrender("10", "16"),
                "Late surrender config must populate surrenderStrategy and update singleton");
    }

    @Test
    public void testInitializeWithNullConfigThrowsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> BlackjackStrategyLoader.initialize(null));
        assertThrows(IllegalStateException.class, BlackjackStrategyLoader::getInstance);
    }

    @Test
    public void testStrictCategoryFailsFastOnMissingResource() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75.0, 6, 1, false, false, false));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> loader.loadCategoryStrict("missing_strategy_dir"));
        assertTrue(ex.getMessage().contains("/missing_strategy_dir/"));
    }

    @Test
    public void testStrictResourceHelpersThrowFileNotFoundExceptionForMissingOrInvalidPaths() throws Exception {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, true, false, true));

        try (InputStream validStream = BlackjackStrategyLoader.openResourceStream("/hard/10.properties")) {
            assertNotNull(validStream, "Existing classpath resource must open a non-null stream");
        }
        Map<String, String> validStrictMap = loader.loadPropertiesFromClasspathOrThrow("/hard/10.properties", "10");
        assertEquals("S", validStrictMap.get("17"), "Strict classpath loader must parse valid properties files");

        FileNotFoundException missingEx = assertThrows(FileNotFoundException.class,
                () -> BlackjackStrategyLoader.openResourceStream("/hard/does_not_exist.properties"));
        assertTrue(missingEx.getMessage().contains("/hard/does_not_exist.properties"));

        assertThrows(FileNotFoundException.class, () -> BlackjackStrategyLoader.openResourceStream(null));
        assertThrows(FileNotFoundException.class, () -> BlackjackStrategyLoader.openResourceStream(""));
        assertThrows(FileNotFoundException.class, () -> BlackjackStrategyLoader.openResourceStream("   "));
        assertThrows(FileNotFoundException.class,
                () -> loader.loadPropertiesFromClasspathOrThrow("/soft/missing_file.properties", "10"));
        assertThrows(FileNotFoundException.class,
                () -> loader.loadPropertiesFromStreamOrThrow(null, "/null_stream.properties", "10"));
    }

    @Test
    public void testLoadCategory_MissingDirectoryMapsAllTenUpcardsSafelyAndLogsErrors() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, true, false, true));

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        Map<String, Map<String, String>> missingCategory = loader.loadCategory("non_existent_category");

        String[] expectedUpcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};
        assertEquals(10, missingCategory.size(), "All 10 dealer upcard keys must still be populated");
        String loggedErrors = errContent.toString(StandardCharsets.UTF_8);

        for (String upcard : expectedUpcards) {
            assertTrue(missingCategory.containsKey(upcard));
            assertNotNull(missingCategory.get(upcard));
            assertTrue(missingCategory.get(upcard).isEmpty());
            assertNull(missingCategory.get(upcard).get("16"));
            assertTrue(loggedErrors.contains("/non_existent_category/" + upcard + ".properties"));
        }

        Map<String, Map<String, String>> nullCategory = loader.loadCategory(null);
        Map<String, Map<String, String>> blankCategory = loader.loadCategory("   ");
        assertEquals(10, nullCategory.size());
        assertEquals(10, blankCategory.size());
        assertTrue(nullCategory.get("10").isEmpty());
        assertTrue(blankCategory.get("1").isEmpty());
    }

    @Test
    public void testLoadProperties_NullAndBlankPathsAndNullSupplierHandledWithoutNPE() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, true, false, true));

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        Map<String, Map<String, Boolean>> surrenderTarget = new HashMap<>();

        Map<String, String> nullPathResult = loader.loadPropertiesFromClasspath(null, "88", surrenderTarget);
        assertTrue(nullPathResult.isEmpty());
        assertNotNull(surrenderTarget.get("88"));

        Map<String, String> blankPathResult = loader.loadPropertiesFromClasspath("   ", "89", surrenderTarget);
        assertTrue(blankPathResult.isEmpty());

        Map<String, String> nullUpcardResult = loader.loadPropertiesFromClasspath("/hard/10.properties", null, surrenderTarget);
        assertEquals("S", nullUpcardResult.get("17"));
        assertFalse(surrenderTarget.containsKey(null));

        Map<String, String> nullSupplierResult = loader.loadProperties("/hard/10.properties", "90", null, surrenderTarget);
        assertTrue(nullSupplierResult.isEmpty());

        Map<String, String> nullStreamResult = loader.loadProperties("/hard/10.properties", "91", path -> null, surrenderTarget);
        assertTrue(nullStreamResult.isEmpty());

        String errOutput = errContent.toString(StandardCharsets.UTF_8);
        assertTrue(errOutput.contains("Strategy file not found at: null"));
        assertTrue(errOutput.contains("Strategy stream supplier is null"));
        assertTrue(errOutput.contains("Strategy input stream is null"));
    }

    @Test
    public void testLoadProperties_IOExceptionFromBrokenInputStreamCaughtAndLoggedCleanly() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, true, false, true));

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        InputStream brokenStream = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Simulated stream read failure");
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                throw new IOException("Simulated stream read failure");
            }
        };

        assertThrows(IOException.class,
                () -> loader.loadPropertiesFromStreamOrThrow(brokenStream, "/corrupt/10.properties", "77"));

        Map<String, Map<String, Boolean>> surrenderTarget = new HashMap<>();
        Map<String, String> safeResult = loader.loadProperties("/corrupt/10.properties", "77", path -> brokenStream, surrenderTarget);
        assertTrue(safeResult.isEmpty());
        assertNotNull(surrenderTarget.get("77"));

        String errOutput = errContent.toString(StandardCharsets.UTF_8);
        assertTrue(errOutput.contains("Failed to read properties file at: /corrupt/10.properties"));
        assertTrue(errOutput.contains("Simulated stream read failure"));

        Map<String, String> openFailureResult = loader.loadProperties("/corrupt/open.properties", "78", path -> {
            throw new IOException("Simulated stream open failure");
        }, surrenderTarget);
        assertTrue(openFailureResult.isEmpty());
        assertTrue(errContent.toString(StandardCharsets.UTF_8).contains("Simulated stream open failure"));
    }

    @Test
    public void testCommentStrippingWhitespaceTrimmingAndSurrenderPreservation() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, false, true, true));

        String propsContent = String.join("\n",
                "16 =   H | SURR   # inline comment with extra # hashes #",
                "15 = S | H | SURR_H17 # H17 conditional surrender",
                "14 = # comment-only value must not throw ArrayIndexOutOfBoundsException",
                "13 =    # whitespace then hash",
                "12 =    ",
                "11 =   D   "
        );

        Map<String, Map<String, Boolean>> surrenderTarget = new HashMap<>();
        Map<String, String> moves = loader.loadProperties(
                "/inline/test.properties",
                "55",
                path -> new ByteArrayInputStream(propsContent.getBytes(StandardCharsets.UTF_8)),
                surrenderTarget
        );

        assertEquals("H", moves.get("16"));
        assertEquals("H", moves.get("15"));
        assertEquals("D", moves.get("11"));
        assertFalse(moves.containsKey("14"));
        assertFalse(moves.containsKey("13"));
        assertFalse(moves.containsKey("12"));
        assertEquals(Boolean.TRUE, surrenderTarget.get("55").get("16"));
        assertEquals(Boolean.TRUE, surrenderTarget.get("55").get("15"));
        assertEquals(Boolean.FALSE, surrenderTarget.get("55").get("11"));

        String secondCategoryProps = "16 = S # non-surrender move in secondary category\n";
        loader.loadProperties(
                "/inline/second.properties",
                "55",
                path -> new ByteArrayInputStream(secondCategoryProps.getBytes(StandardCharsets.UTF_8)),
                surrenderTarget
        );
        assertEquals(Boolean.TRUE, surrenderTarget.get("55").get("16"),
                "Previously recorded true surrender entry must not be overwritten by false from another category");
    }

    @Test
    public void testParseMove_FallbackNullAndCaseInsensitiveSurrenderBranches() {
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, true, false, true));

        BlackjackStrategyLoader.ParsedMoveResult standaloneSurr = loader.parseMove("surr");
        assertEquals("surr", standaloneSurr.standardMove());
        assertTrue(standaloneSurr.shouldSurrender());

        BlackjackStrategyLoader.ParsedMoveResult standaloneSurrH17 = loader.parseMove("surr_h17");
        assertEquals("surr_h17", standaloneSurrH17.standardMove());
        assertTrue(standaloneSurrH17.shouldSurrender());

        BlackjackStrategyLoader.ParsedMoveResult nullResult = loader.parseMove(null);
        assertEquals("", nullResult.standardMove());
        assertFalse(nullResult.shouldSurrender());
    }

    @Test
    public void testAllIllustrious18DeviationsLoadedFromClasspathAcrossThresholds() {
        GameConfig s17Config = new GameConfig(1, 0, 75, 6, 100, false, true, false);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(s17Config);

        assertEquals(18, loader.getActiveDeviations().size(), "S17 Illustrious 18 preset must have 18 active rules");

        assertFalse(loader.shouldTakeInsuranceFast(2));
        assertTrue(loader.shouldTakeInsuranceFast(3));

        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupHardDeviationFast(10, 16, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(10, 16, 0));

        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(1, 11, 1));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(2, 9, 1));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(3, 12, 2));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(2, 12, 3));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(7, 9, 3));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(10, 15, 4));
        assertEquals(BlackjackStrategyLoader.ACTION_SPLIT, loader.lookupPairDeviationFast(6, 10, 4));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(10, 10, 4));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(1, 10, 4));
        assertEquals(BlackjackStrategyLoader.ACTION_SPLIT, loader.lookupPairDeviationFast(5, 10, 5));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(9, 16, 5));

        assertEquals(BlackjackStrategyLoader.ACTION_HIT, loader.lookupHardDeviationFast(2, 13, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, loader.lookupHardDeviationFast(4, 12, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, loader.lookupHardDeviationFast(6, 12, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupHardDeviationFast(3, 13, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, loader.lookupHardDeviationFast(3, 13, -2));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupHardDeviationFast(5, 12, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, loader.lookupHardDeviationFast(5, 12, -2));
    }

    @Test
    public void testS17VsH17AndEarlyVsLateSurrenderCombinationsAndGetSurrenderStrategy() {
        BlackjackStrategyLoader s17NoSurr = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, false, false, false));
        assertEquals("H", s17NoSurr.getHardStrategy().get("1").get("11"));
        assertEquals("S", s17NoSurr.getSoftStrategy().get("2").get("7"));
        assertEquals("S", s17NoSurr.getSoftStrategy().get("6").get("8"));
        assertFalse(s17NoSurr.shouldSurrender("10", "16"));
        assertFalse(s17NoSurr.shouldSurrender("1", "16"));
        assertFalse(s17NoSurr.shouldSurrender("1", "17"));
        assertEquals(10, s17NoSurr.getSurrenderStrategy().size());

        BlackjackStrategyLoader s17EarlySurr = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, true, false, false));
        assertTrue(s17EarlySurr.shouldSurrender("10", "16"));
        assertTrue(s17EarlySurr.shouldSurrender("10", "15"));
        assertTrue(s17EarlySurr.shouldSurrender("9", "16"));
        assertTrue(s17EarlySurr.shouldSurrender("1", "16"));
        assertFalse(s17EarlySurr.shouldSurrender("1", "17"));
        assertFalse(s17EarlySurr.shouldSurrender("1", "15"));

        BlackjackStrategyLoader h17LateSurr = BlackjackStrategyLoader.forConfig(
                new GameConfig(1, 0, 75, 6, 100, false, true, true));
        assertEquals("D", h17LateSurr.getHardStrategy().get("1").get("11"));
        assertEquals("D", h17LateSurr.getSoftStrategy().get("2").get("7"));
        assertEquals("D", h17LateSurr.getSoftStrategy().get("6").get("8"));
        assertTrue(h17LateSurr.shouldSurrender("10", "16"));
        assertTrue(h17LateSurr.shouldSurrender("1", "16"));
        assertTrue(h17LateSurr.shouldSurrender("1", "17"));
        assertTrue(h17LateSurr.shouldSurrender("1", "15"));
        assertEquals(Boolean.TRUE, h17LateSurr.getSurrenderStrategy().get("1").get("17"));
    }

    @Test
    public void testHybridRuleOverlaysForDasAndDoubleOnRestrictions() {
        BlackjackStrategyLoader ndasLoader = BlackjackStrategyLoader.forConfig(new GameConfig(
                1, 0, 75.0, 6, 100, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("5").get("4"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("6").get("4"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("2").get("2"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("3").get("3"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("2").get("6"));

        BlackjackStrategyLoader dasLoader = BlackjackStrategyLoader.forConfig(new GameConfig(
                1, 0, 75.0, 6, 100, false, false, false,
                true, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false));
        assertEquals("split", dasLoader.getSplitStrategy().get("5").get("4"));
        assertEquals("split", dasLoader.getSplitStrategy().get("6").get("4"));
        assertEquals("split", dasLoader.getSplitStrategy().get("2").get("2"));
        assertEquals("split", dasLoader.getSplitStrategy().get("3").get("3"));
        assertEquals("split", dasLoader.getSplitStrategy().get("2").get("6"));

        BlackjackStrategyLoader d911Loader = BlackjackStrategyLoader.forConfig(new GameConfig(
                1, 0, 75.0, 6, 100, false, false, true,
                false, 0, false, false, false, GameConfig.DoubleRule.NINE_TO_ELEVEN, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false));
        assertEquals("S", d911Loader.getSoftStrategy().get("6").get("7"));
        assertEquals("S", d911Loader.getSoftStrategy().get("6").get("8"));
        assertEquals("H", d911Loader.getSoftStrategy().get("6").get("6"));
        assertEquals("D", d911Loader.getHardStrategy().get("3").get("9"));

        BlackjackStrategyLoader d1011Loader = BlackjackStrategyLoader.forConfig(new GameConfig(
                1, 0, 75.0, 6, 100, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.TEN_TO_ELEVEN, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false));
        assertEquals("H", d1011Loader.getHardStrategy().get("3").get("9"));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, d1011Loader.lookupHardDeviationFast(2, 9, 1));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, d1011Loader.lookupHardDeviationFast(7, 9, 3));
        assertEquals("D", d1011Loader.getHardStrategy().get("6").get("10"));
    }
}
