package com.blackjack.strategy;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

public class BlackjackStrategyLoaderTest {

    private final PrintStream originalErr = System.err;

    @BeforeEach
    public void resetSingletonBeforeEachTest() throws Exception {
        Field instanceField = BlackjackStrategyLoader.class.getDeclaredField("instance");
        instanceField.setAccessible(true);
        instanceField.set(null, null);
    }

    @AfterEach
    public void restoreSystemErr() {
        System.setErr(originalErr);
    }

    // ===================================================================================
    // EXISTING TESTS (Migrated to JUnit 5)
    // ===================================================================================

    @Test
    public void testGetInstanceThrowsExceptionWhenUninitialized() {
        // JUnit 5 style exception tracking using assertThrows
        assertThrows(IllegalStateException.class, () -> {
            BlackjackStrategyLoader.getInstance();
        });
    }

    @Test
    public void testSingletonIdentity() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);

        BlackjackStrategyLoader instance1 = BlackjackStrategyLoader.getInstance();
        BlackjackStrategyLoader instance2 = BlackjackStrategyLoader.getInstance();

        // In JUnit 5, the message string goes LAST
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
    public void testParseMove_StandardS17vsH17Splits() throws Exception {
        GameConfig h17Config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(h17Config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        Method parseMoveMethod = BlackjackStrategyLoader.class.getDeclaredMethod("parseMove", String.class);
        parseMoveMethod.setAccessible(true);

        Object resultH17 = parseMoveMethod.invoke(loader, "S | H");
        String standardMoveH17 = getStandardMoveFromRecord(resultH17);
        assertEquals("H", standardMoveH17, "Should choose the second move (index 1) when hitSoft17 is TRUE");

        resetSingletonBeforeEachTest();
        GameConfig s17Config = new GameConfig(1, 0, 75, 6, 1000000, true, false, false);
        BlackjackStrategyLoader.initialize(s17Config);
        loader = BlackjackStrategyLoader.getInstance();

        Object resultS17 = parseMoveMethod.invoke(loader, "S | H");
        String standardMoveS17 = getStandardMoveFromRecord(resultS17);
        assertEquals("S", standardMoveS17, "Should choose the first move (index 0) when hitSoft17 is FALSE");
    }

    @Test
    public void testParseMove_SurrenderEdgeCases() throws Exception {
        GameConfig surrenderDisabled = new GameConfig(1, 0, 75, 6, 1000000, false, false, true);
        BlackjackStrategyLoader.initialize(surrenderDisabled);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        Method parseMoveMethod = BlackjackStrategyLoader.class.getDeclaredMethod("parseMove", String.class);
        parseMoveMethod.setAccessible(true);

        Object res1 = parseMoveMethod.invoke(loader, "H | SURR");
        assertFalse(getShouldSurrenderFromRecord(res1), "Surrender flag must be false if lateSurrender is turned off in config");
        assertEquals("H", getStandardMoveFromRecord(res1), "The fallback move should still extract cleanly");

        resetSingletonBeforeEachTest();
        GameConfig surrenderEnabled = new GameConfig(1, 0, 75, 6, 1000000, true, false, false);
        BlackjackStrategyLoader.initialize(surrenderEnabled);
        loader = BlackjackStrategyLoader.getInstance();

        Object res2 = parseMoveMethod.invoke(loader, "H | SURR");
        assertTrue(getShouldSurrenderFromRecord(res2), "Universal SURR token should trigger true under standard S17");
        assertEquals("H", getStandardMoveFromRecord(res2), "Fallback play path must be mapped");

        Object res3 = parseMoveMethod.invoke(loader, "H | SURR_H17");
        assertFalse(getShouldSurrenderFromRecord(res3), "SURR_H17 should resolve to false if game rules run on S17");

        resetSingletonBeforeEachTest();
        GameConfig h17Surrender = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(h17Surrender);
        loader = BlackjackStrategyLoader.getInstance();

        Object res4 = parseMoveMethod.invoke(loader, "H | SURR_H17");
        assertTrue(getShouldSurrenderFromRecord(res4), "SURR_H17 should resolve to true if game rules run on H17");
    }

    @Test
    public void testParseMove_ComplexThreeTierSplit() throws Exception {
        GameConfig s17Config = new GameConfig(1, 0, 75, 6, 1000000, true, false, false);
        BlackjackStrategyLoader.initialize(s17Config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        Method parseMoveMethod = BlackjackStrategyLoader.class.getDeclaredMethod("parseMove", String.class);
        parseMoveMethod.setAccessible(true);

        Object s17Result = parseMoveMethod.invoke(loader, "S | H | SURR_H17");
        assertEquals("S", getStandardMoveFromRecord(s17Result), "S17 configuration must extract the first index option");
        assertFalse(getShouldSurrenderFromRecord(s17Result), "S17 configuration must skip H17 conditional surrender rules");

        Object s17UniversalSurr = parseMoveMethod.invoke(loader, "S | H | SURR");
        assertEquals("S", getStandardMoveFromRecord(s17UniversalSurr));
        assertTrue(getShouldSurrenderFromRecord(s17UniversalSurr), "Universal SURR must apply on S17 even with S|H split");

        resetSingletonBeforeEachTest();
        GameConfig h17Config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(h17Config);
        loader = BlackjackStrategyLoader.getInstance();

        Object h17Result = parseMoveMethod.invoke(loader, "S | H | SURR_H17");
        assertEquals("H", getStandardMoveFromRecord(h17Result), "H17 configuration must extract the second index option");
        assertTrue(getShouldSurrenderFromRecord(h17Result), "H17 configuration must execute active conditional surrender rules");

        Object h17UniversalSurr = parseMoveMethod.invoke(loader, "S | H | SURR");
        assertEquals("H", getStandardMoveFromRecord(h17UniversalSurr));
        assertTrue(getShouldSurrenderFromRecord(h17UniversalSurr));
    }

    // ===================================================================================
    // NEW TESTS: CLASSPATH LOADING & STRATEGY LOOKUP
    // ===================================================================================

    @Test
    public void testStrategyMapsAreLoadedFromClasspath() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        assertFalse(loader.getHardStrategy().isEmpty(), "Hard strategy map should not be empty");
        assertFalse(loader.getSoftStrategy().isEmpty(), "Soft strategy map should not be empty");
        assertFalse(loader.getSplitStrategy().isEmpty(), "Split strategy map should not be empty");

        assertTrue(loader.getHardStrategy().containsKey("10"), "Should contain dealer upcard 10");
        assertTrue(loader.getSoftStrategy().containsKey("1"), "Should contain dealer upcard A");
        assertTrue(loader.getSplitStrategy().containsKey("2"), "Should contain dealer upcard 2");
    }

    @Test
    public void testLoadPropertiesFromClasspath_MissingResourceHandlesGracefully() throws Exception {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        Method loadPropertiesMethod = BlackjackStrategyLoader.class.getDeclaredMethod("loadPropertiesFromClasspath", String.class, String.class);
        loadPropertiesMethod.setAccessible(true);

        @SuppressWarnings("unchecked")
        HashMap<String, String> result = (HashMap<String, String>) loadPropertiesMethod.invoke(loader, "/hard/non_existent_upcard.properties", "99");

        assertNotNull(result, "Method should return an empty map, not null, when stream is null");
        assertTrue(result.isEmpty(), "Returned map should be empty when resource is not found");
        assertTrue(errContent.toString(StandardCharsets.UTF_8).contains("/hard/non_existent_upcard.properties"),
                "Missing resource should log a FileNotFoundException diagnostic to System.err");
        assertNotNull(loader.getSurrenderStrategy().get("99"),
                "Surrender strategy entry for missing upcard should still be initialized to an empty map");
        assertFalse(loader.shouldSurrender("99", "16"),
                "shouldSurrender must return false cleanly for missing upcard file");
    }

    @Test
    public void testStrategyLookup_HardHand() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        // Print loaded keys if test fails
        System.out.println("DEBUG - Loaded keys for upcard 6: " + loader.getHardStrategy().get("6").keySet());

        String playerHand = "11";
        String dealerUpcard = "6";
        String expectedMove = "D";

        String actualMove = loader.getHardStrategy().get(dealerUpcard).get(playerHand);

        assertNotNull(actualMove, "Move should exist for Hard " + playerHand + " vs " + dealerUpcard);
        assertEquals(expectedMove, actualMove, "Incorrect move loaded for Hard " + playerHand + " vs " + dealerUpcard);
    }

    @Test
    public void testStrategyLookup_SoftHand() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        String playerHand = "6";
        String dealerUpcard = "2";
        String expectedMove = "H";

        String actualMove = loader.getSoftStrategy().get(dealerUpcard).get(playerHand);

        assertNotNull(actualMove, "Move should exist for Soft " + playerHand + " vs " + dealerUpcard);
        assertEquals(expectedMove, actualMove, "Incorrect move loaded for Soft " + playerHand + " vs " + dealerUpcard);
    }

    @Test
    public void testStrategyLookup_SplitHand() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        String playerHand = "8";
        String dealerUpcard = "10";
        String expectedMove = "split";

        String actualMove = loader.getSplitStrategy().get(dealerUpcard).get(playerHand);

        assertNotNull(actualMove, "Move should exist for Split " + playerHand + " vs " + dealerUpcard);
        assertEquals(expectedMove, actualMove, "Incorrect move loaded for Split " + playerHand + " vs " + dealerUpcard);
    }

    @Test
    public void testSurrenderLookup_SafeHandlingOfMissingKeys() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        boolean shouldSurrenderBadDealer = loader.shouldSurrender("INVALID_DEALER", "16");
        assertFalse(shouldSurrenderBadDealer, "Should return false for non-existent dealer upcard");

        boolean shouldSurrenderBadPlayer = loader.shouldSurrender("10", "INVALID_PLAYER");
        assertFalse(shouldSurrenderBadPlayer, "Should return false for non-existent player hand");

        assertFalse(loader.shouldSurrender(null, "16"), "Should return false when dealer upcard is null");
        assertFalse(loader.shouldSurrender("10", null), "Should return false when player total is null");
        assertFalse(loader.shouldSurrender("10", "11"), "Should return false when stored surrender entry is Boolean.FALSE");
    }

    @Test
    public void testSurrenderLookup_ValidSurrenderScenario() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 1000000, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        String playerHand = "16";
        String dealerUpcard = "10";

        boolean surrenders = loader.shouldSurrender(dealerUpcard, playerHand);
        assertTrue(surrenders, "Hard " + playerHand + " vs " + dealerUpcard + " should trigger a surrender");
    }

    @Test
    public void testLateSurrenderConfigEnablesSurrenderAndReinitializeUpdatesConfig() {
        GameConfig noSurrConfig = new GameConfig(1, 0, 5, 6, 100, false, false, false);
        BlackjackStrategyLoader.initialize(noSurrConfig);
        assertFalse(BlackjackStrategyLoader.getInstance().shouldSurrender("10", "16"),
                "Surrender must be disabled when both early and late surrender are false");

        // Re-initialize without reflection reset to verify sticky-singleton bug is fixed
        GameConfig lateSurrConfig = new GameConfig(1, 0, 5, 6, 100, false, true, false);
        BlackjackStrategyLoader.initialize(lateSurrConfig);
        assertTrue(BlackjackStrategyLoader.getInstance().shouldSurrender("10", "16"),
                "Late surrender config must populate surrenderStrategy and update singleton");
    }

    // ===================================================================================
    // EXCEPTION HANDLING, EDGE CASES & COMPREHENSIVE COVERAGE TESTS
    // ===================================================================================

    @Test
    public void testInitializeWithNullConfigThrowsIllegalArgumentException() {
        assertThrows(IllegalArgumentException.class, () -> BlackjackStrategyLoader.initialize(null),
                "initialize(null) must reject null GameConfig immediately");
        assertThrows(IllegalStateException.class, BlackjackStrategyLoader::getInstance,
                "Failed initialize(null) must leave singleton uninitialized");
    }

    @Test
    public void testStrictResourceHelpersThrowFileNotFoundExceptionForMissingOrInvalidPaths() throws Exception {
        GameConfig config = new GameConfig(1, 0, 75, 6, 100, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        try (InputStream validStream = BlackjackStrategyLoader.openResourceStream("/hard/10.properties")) {
            assertNotNull(validStream, "Existing classpath resource must open a non-null stream");
        }
        HashMap<String, String> validStrictMap = loader.loadPropertiesFromClasspathOrThrow("/hard/10.properties", "10");
        assertEquals("S", validStrictMap.get("17"), "Strict classpath loader must parse valid properties files");

        FileNotFoundException missingEx = assertThrows(FileNotFoundException.class,
                () -> BlackjackStrategyLoader.openResourceStream("/hard/does_not_exist.properties"));
        assertTrue(missingEx.getMessage().contains("/hard/does_not_exist.properties"));

        assertThrows(FileNotFoundException.class,
                () -> BlackjackStrategyLoader.openResourceStream(null),
                "Null resource path must throw FileNotFoundException, not NullPointerException");

        assertThrows(FileNotFoundException.class,
                () -> BlackjackStrategyLoader.openResourceStream(""),
                "Empty resource path must throw FileNotFoundException");

        assertThrows(FileNotFoundException.class,
                () -> BlackjackStrategyLoader.openResourceStream("   "),
                "Blank resource path must throw FileNotFoundException");

        assertThrows(FileNotFoundException.class,
                () -> loader.loadPropertiesFromClasspathOrThrow("/soft/missing_file.properties", "10"),
                "loadPropertiesFromClasspathOrThrow must throw FileNotFoundException when file does not exist");

        assertThrows(FileNotFoundException.class,
                () -> loader.loadPropertiesFromStreamOrThrow(null, "/null_stream.properties", "10"),
                "loadPropertiesFromStreamOrThrow must throw FileNotFoundException when InputStream is null");
    }

    @Test
    public void testLoadCategory_MissingDirectoryMapsAllTenUpcardsSafelyAndLogsErrors() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 100, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        HashMap<String, HashMap<String, String>> missingCategory = loader.loadCategory("non_existent_category");

        String[] expectedUpcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};
        assertEquals(10, missingCategory.size(), "All 10 dealer upcard keys must still be populated");
        String loggedErrors = errContent.toString(StandardCharsets.UTF_8);

        for (String upcard : expectedUpcards) {
            assertTrue(missingCategory.containsKey(upcard), "Missing category must still contain key " + upcard);
            assertNotNull(missingCategory.get(upcard), "Inner map for upcard " + upcard + " must not be null");
            assertTrue(missingCategory.get(upcard).isEmpty(), "Inner map for upcard " + upcard + " must be empty");
            assertNull(missingCategory.get(upcard).get("16"), "Chained lookup must return null without NPE");
            assertTrue(loggedErrors.contains("/non_existent_category/" + upcard + ".properties"),
                    "Should log missing resource path for upcard " + upcard);
        }

        // Null and blank category names also degrade safely without NPE
        HashMap<String, HashMap<String, String>> nullCategory = loader.loadCategory(null);
        HashMap<String, HashMap<String, String>> blankCategory = loader.loadCategory("   ");
        assertEquals(10, nullCategory.size());
        assertEquals(10, blankCategory.size());
        assertTrue(nullCategory.get("10").isEmpty());
        assertTrue(blankCategory.get("1").isEmpty());
    }

    @Test
    public void testLoadProperties_NullAndBlankPathsAndNullSupplierHandledWithoutNPE() throws Exception {
        GameConfig config = new GameConfig(1, 0, 75, 6, 100, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        ByteArrayOutputStream errContent = new ByteArrayOutputStream();
        System.setErr(new PrintStream(errContent, true, StandardCharsets.UTF_8));

        Method loadPropertiesMethod = BlackjackStrategyLoader.class.getDeclaredMethod("loadPropertiesFromClasspath", String.class, String.class);
        loadPropertiesMethod.setAccessible(true);

        @SuppressWarnings("unchecked")
        HashMap<String, String> nullPathResult = (HashMap<String, String>) loadPropertiesMethod.invoke(loader, null, "88");
        assertNotNull(nullPathResult);
        assertTrue(nullPathResult.isEmpty(), "Null resource path must return empty map without NPE");
        assertNotNull(loader.getSurrenderStrategy().get("88"));

        @SuppressWarnings("unchecked")
        HashMap<String, String> blankPathResult = (HashMap<String, String>) loadPropertiesMethod.invoke(loader, "   ", "89");
        assertNotNull(blankPathResult);
        assertTrue(blankPathResult.isEmpty(), "Blank resource path must return empty map without reading classpath root");

        @SuppressWarnings("unchecked")
        HashMap<String, String> nullUpcardResult = (HashMap<String, String>) loadPropertiesMethod.invoke(loader, "/hard/10.properties", null);
        assertEquals("S", nullUpcardResult.get("17"), "Valid file with null upcard key should still parse moves");
        assertFalse(loader.getSurrenderStrategy().containsKey(null), "Null upcard key must not pollute surrenderStrategy");

        HashMap<String, String> nullSupplierResult = loader.loadProperties("/hard/10.properties", "90", null);
        assertTrue(nullSupplierResult.isEmpty(), "Null stream supplier must be caught as FileNotFoundException");

        HashMap<String, String> nullStreamResult = loader.loadProperties("/hard/10.properties", "91", path -> null);
        assertTrue(nullStreamResult.isEmpty(), "Supplier returning null stream must be caught as FileNotFoundException");

        String errOutput = errContent.toString(StandardCharsets.UTF_8);
        assertTrue(errOutput.contains("Strategy file not found at: null"));
        assertTrue(errOutput.contains("Strategy stream supplier is null"));
        assertTrue(errOutput.contains("Strategy input stream is null"));
    }

    @Test
    public void testLoadProperties_IOExceptionFromBrokenInputStreamCaughtAndLoggedCleanly() {
        GameConfig config = new GameConfig(1, 0, 75, 6, 100, true, false, true);
        BlackjackStrategyLoader.initialize(config);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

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
                () -> loader.loadPropertiesFromStreamOrThrow(brokenStream, "/corrupt/10.properties", "77"),
                "Strict stream loader must propagate IOException");

        HashMap<String, String> safeResult = loader.loadProperties("/corrupt/10.properties", "77", path -> brokenStream);
        assertNotNull(safeResult);
        assertTrue(safeResult.isEmpty(), "Broken stream must degrade safely to an empty strategy map");
        assertNotNull(loader.getSurrenderStrategy().get("77"), "Surrender map entry should still be initialized");

        String errOutput = errContent.toString(StandardCharsets.UTF_8);
        assertTrue(errOutput.contains("Failed to read properties file at: /corrupt/10.properties"),
                "IOException handler must log the failing resource path");
        assertTrue(errOutput.contains("Simulated stream read failure"),
                "IOException handler must include exception reason");

        HashMap<String, String> openFailureResult = loader.loadProperties("/corrupt/open.properties", "78", path -> {
            throw new IOException("Simulated stream open failure");
        });
        assertTrue(openFailureResult.isEmpty(), "IOException during stream open must return empty map");
        assertTrue(errContent.toString(StandardCharsets.UTF_8).contains("Simulated stream open failure"));
    }

    @Test
    public void testCommentStrippingWhitespaceTrimmingAndSurrenderPreservation() {
        GameConfig h17SurrConfig = new GameConfig(1, 0, 75, 6, 100, false, true, true);
        BlackjackStrategyLoader.initialize(h17SurrConfig);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        String propsContent = String.join("\n",
                "16 =   H | SURR   # inline comment with extra # hashes #",
                "15 = S | H | SURR_H17 # H17 conditional surrender",
                "14 = # comment-only value must not throw ArrayIndexOutOfBoundsException",
                "13 =    # whitespace then hash",
                "12 =    ",
                "11 =   D   "
        );

        HashMap<String, String> moves = loader.loadProperties(
                "/inline/test.properties",
                "55",
                path -> new ByteArrayInputStream(propsContent.getBytes(StandardCharsets.UTF_8))
        );

        assertEquals("H", moves.get("16"), "Inline # comments and whitespace must be stripped cleanly");
        assertEquals("H", moves.get("15"), "H17 move must be selected before trailing comment");
        assertEquals("D", moves.get("11"), "Uncommented values with surrounding spaces must be trimmed");
        assertFalse(moves.containsKey("14"), "Comment-only entry '#' must be skipped rather than storing empty move");
        assertFalse(moves.containsKey("13"), "Whitespace + '#' entry must be skipped");
        assertFalse(moves.containsKey("12"), "Blank entry must be skipped");
        assertTrue(loader.shouldSurrender("55", "16"));
        assertTrue(loader.shouldSurrender("55", "15"));
        assertFalse(loader.shouldSurrender("55", "11"));

        // Loading a subsequent category (e.g. soft/split) with non-surrender move for key "16" must NOT overwrite true
        String secondCategoryProps = "16 = S # non-surrender move in secondary category\n";
        loader.loadProperties(
                "/inline/second.properties",
                "55",
                path -> new ByteArrayInputStream(secondCategoryProps.getBytes(StandardCharsets.UTF_8))
        );
        assertTrue(loader.shouldSurrender("55", "16"),
                "Previously recorded true surrender entry must not be overwritten by false from another category");
    }

    @Test
    public void testParseMove_FallbackNullAndCaseInsensitiveSurrenderBranches() throws Exception {
        GameConfig h17EarlySurr = new GameConfig(1, 0, 75, 6, 100, true, false, true);
        BlackjackStrategyLoader.initialize(h17EarlySurr);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.getInstance();

        Method parseMoveMethod = BlackjackStrategyLoader.class.getDeclaredMethod("parseMove", String.class);
        parseMoveMethod.setAccessible(true);

        // Standalone surrender token triggers baseMoveCount == 0 fallback branch
        Object standaloneSurr = parseMoveMethod.invoke(loader, "surr");
        assertEquals("surr", getStandardMoveFromRecord(standaloneSurr),
                "Standalone surrender token with zero base moves should hit rawValue fallback");
        assertTrue(getShouldSurrenderFromRecord(standaloneSurr),
                "Case-insensitive 'surr' token should set shouldSurrender true");

        Object standaloneSurrH17 = parseMoveMethod.invoke(loader, "surr_h17");
        assertEquals("surr_h17", getStandardMoveFromRecord(standaloneSurrH17));
        assertTrue(getShouldSurrenderFromRecord(standaloneSurrH17),
                "Case-insensitive 'surr_h17' token should set shouldSurrender true on H17");

        // Null input handled cleanly
        Object nullResult = parseMoveMethod.invoke(loader, new Object[]{null});
        assertEquals("", getStandardMoveFromRecord(nullResult));
        assertFalse(getShouldSurrenderFromRecord(nullResult));
    }

    @Test
    public void testAllIllustrious18DeviationsLoadedFromClasspathAcrossThresholds() {
        GameConfig s17Config = new GameConfig(1, 0, 75, 6, 100, false, true, false);
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(s17Config);

        assertEquals(18, loader.getActiveDeviations().size(), "S17 Illustrious 18 preset must have 18 active rules");

        // Insurance
        assertFalse(loader.shouldTakeInsuranceFast(2));
        assertTrue(loader.shouldTakeInsuranceFast(3));

        // Positive and zero thresholds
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

        // Negative thresholds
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
        // 1. S17 + No Surrender
        BlackjackStrategyLoader.initialize(new GameConfig(1, 0, 75, 6, 100, false, false, false));
        BlackjackStrategyLoader s17NoSurr = BlackjackStrategyLoader.getInstance();
        assertEquals("H", s17NoSurr.getHardStrategy().get("1").get("11"), "Hard 11 vs Ace on S17 must Hit");
        assertEquals("S", s17NoSurr.getSoftStrategy().get("2").get("7"), "Soft 18 (A,7) vs 2 on S17 must Stand");
        assertEquals("S", s17NoSurr.getSoftStrategy().get("6").get("8"), "Soft 19 (A,8) vs 6 on S17 must Stand");
        assertFalse(s17NoSurr.shouldSurrender("10", "16"));
        assertFalse(s17NoSurr.shouldSurrender("1", "16"));
        assertFalse(s17NoSurr.shouldSurrender("1", "17"));
        assertEquals(10, s17NoSurr.getSurrenderStrategy().size(), "getSurrenderStrategy() must have all 10 dealer upcards");

        // 2. S17 + Early Surrender (universal SURR enabled, SURR_H17 disabled)
        BlackjackStrategyLoader.initialize(new GameConfig(1, 0, 75, 6, 100, true, false, false));
        BlackjackStrategyLoader s17EarlySurr = BlackjackStrategyLoader.getInstance();
        assertTrue(s17EarlySurr.shouldSurrender("10", "16"));
        assertTrue(s17EarlySurr.shouldSurrender("10", "15"));
        assertTrue(s17EarlySurr.shouldSurrender("9", "16"));
        assertTrue(s17EarlySurr.shouldSurrender("1", "16"));
        assertFalse(s17EarlySurr.shouldSurrender("1", "17"), "17 vs Ace is SURR_H17 only, must be false on S17");
        assertFalse(s17EarlySurr.shouldSurrender("1", "15"), "15 vs Ace is SURR_H17 only, must be false on S17");

        // 3. H17 + Late Surrender (both SURR and SURR_H17 enabled, H17 base moves selected)
        BlackjackStrategyLoader.initialize(new GameConfig(1, 0, 75, 6, 100, false, true, true));
        BlackjackStrategyLoader h17LateSurr = BlackjackStrategyLoader.getInstance();
        assertEquals("D", h17LateSurr.getHardStrategy().get("1").get("11"), "Hard 11 vs Ace on H17 must Double");
        assertEquals("D", h17LateSurr.getSoftStrategy().get("2").get("7"), "Soft 18 (A,7) vs 2 on H17 must Double");
        assertEquals("D", h17LateSurr.getSoftStrategy().get("6").get("8"), "Soft 19 (A,8) vs 6 on H17 must Double");
        assertTrue(h17LateSurr.shouldSurrender("10", "16"));
        assertTrue(h17LateSurr.shouldSurrender("1", "16"));
        assertTrue(h17LateSurr.shouldSurrender("1", "17"), "17 vs Ace (SURR_H17) must surrender on H17");
        assertTrue(h17LateSurr.shouldSurrender("1", "15"), "15 vs Ace (SURR_H17) must surrender on H17");
        assertEquals(Boolean.TRUE, h17LateSurr.getSurrenderStrategy().get("1").get("17"));
    }

    @Test
    public void testHybridRuleOverlaysForDasAndDoubleOnRestrictions() {
        // 1. NDAS (default): 4,4 vs 5/6, 2,2 vs 2/3, 3,3 vs 2/3, 6,6 vs 2 -> dont_split
        GameConfig ndas = new GameConfig(1, 0, 75.0, 6, 100, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(ndas);
        BlackjackStrategyLoader ndasLoader = BlackjackStrategyLoader.getInstance();
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("5").get("4"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("6").get("4"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("2").get("2"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("3").get("3"));
        assertEquals("dont_split", ndasLoader.getSplitStrategy().get("2").get("6"));

        // 2. DAS enabled: those same pairs flip to split
        GameConfig das = new GameConfig(1, 0, 75.0, 6, 100, false, false, false,
                true, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(das);
        BlackjackStrategyLoader dasLoader = BlackjackStrategyLoader.getInstance();
        assertEquals("split", dasLoader.getSplitStrategy().get("5").get("4"));
        assertEquals("split", dasLoader.getSplitStrategy().get("6").get("4"));
        assertEquals("split", dasLoader.getSplitStrategy().get("2").get("2"));
        assertEquals("split", dasLoader.getSplitStrategy().get("3").get("3"));
        assertEquals("split", dasLoader.getSplitStrategy().get("2").get("6"));

        // 3. DoubleRule.NINE_TO_ELEVEN: soft doubles fall back to S (Soft 18/19) or H (Soft 13-17), hard 9 stays D
        GameConfig double9to11 = new GameConfig(1, 0, 75.0, 6, 100, false, false, true,
                false, 0, false, false, false, GameConfig.DoubleRule.NINE_TO_ELEVEN, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(double9to11);
        BlackjackStrategyLoader d911Loader = BlackjackStrategyLoader.getInstance();
        assertEquals("S", d911Loader.getSoftStrategy().get("6").get("7"), "Soft 18 vs 6 falls back to S under 9-11");
        assertEquals("S", d911Loader.getSoftStrategy().get("6").get("8"), "Soft 19 vs 6 falls back to S under 9-11");
        assertEquals("H", d911Loader.getSoftStrategy().get("6").get("6"), "Soft 17 vs 6 falls back to H under 9-11");
        assertEquals("D", d911Loader.getHardStrategy().get("3").get("9"), "Hard 9 vs 3 stays D under 9-11");

        // 4. DoubleRule.TEN_TO_ELEVEN: hard 9 also falls back to H in both basic strategy and deviations
        GameConfig double10to11 = new GameConfig(1, 0, 75.0, 6, 100, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.TEN_TO_ELEVEN, GameConfig.BlackjackPayout.THREE_TO_TWO, 0, false);
        BlackjackStrategyLoader.initialize(double10to11);
        BlackjackStrategyLoader d1011Loader = BlackjackStrategyLoader.getInstance();
        assertEquals("H", d1011Loader.getHardStrategy().get("3").get("9"), "Hard 9 vs 3 falls back to H under 10-11");
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, d1011Loader.lookupHardDeviationFast(2, 9, 1),
                "TC+1 9v2 deviation falls back to H under 10-11");
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, d1011Loader.lookupHardDeviationFast(7, 9, 3),
                "TC+3 9v7 deviation falls back to H under 10-11");
        assertEquals("D", d1011Loader.getHardStrategy().get("6").get("10"), "Hard 10 stays D under 10-11");
    }

    private String getStandardMoveFromRecord(Object recordInstance) throws Exception {
        Method method = recordInstance.getClass().getMethod("standardMove");
        return (String) method.invoke(recordInstance);
    }

    private boolean getShouldSurrenderFromRecord(Object recordInstance) throws Exception {
        Method method = recordInstance.getClass().getMethod("shouldSurrender");
        return (boolean) method.invoke(recordInstance);
    }
}
