// should refactor to remove surrender parsing/ setup from this class.
// should instead be in own SetupSurrender class.
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Properties;

/**
 * Thread-safe singleton that loads Basic Strategy, surrender rules, and True Count
 * deviations from classpath {@code .properties} files and applies rule-dependent overlays
 * ({@code S17/H17}, surrender, {@code DAS/NDAS}, {@code --double-on}, and {@code --no-split-tens}).
 */
public class BlackjackStrategyLoader {

    /**
     * Parsed strategy entry pairing a standard move ({@code "H"}, {@code "S"}, {@code "D"},
     * or {@code "split"}) with whether the hand should surrender when surrender is enabled.
     *
     * @param standardMove    playing action when not surrendering
     * @param shouldSurrender {@code true} if surrender applies under the active table configuration
     */
    public static record ParsedMoveResult(String standardMove, boolean shouldSurrender) {}

    @FunctionalInterface
    interface ResourceStreamSupplier {
        InputStream open(String resourcePath) throws IOException;
    }

    // The single cached instance
    private static volatile BlackjackStrategyLoader instance;

    private final GameConfig config;

    private HashMap<String, HashMap<String, String>> hardStrategy = new HashMap<>();
    private HashMap<String, HashMap<String, String>> softStrategy = new HashMap<>();
    private HashMap<String, HashMap<String, String>> splitStrategy = new HashMap<>();
    private HashMap<String, HashMap<String, Boolean>> surrenderStrategy = new HashMap<>();

    // The deviations array: Index is the True Count (0-5)
    private final HashMap<String, HashMap<String, String>>[] deviationStrategies;

    // 1. Private constructor: Executed once during initialize()
    @SuppressWarnings("unchecked")
    private BlackjackStrategyLoader(GameConfig config) {
        this.config = config;

        // Initialize the array to size 6
        this.deviationStrategies = new HashMap[6];
        for (int i = 0; i < 6; i++) {
            deviationStrategies[i] = new HashMap<>();
        }

        // Load standard files from the classpath
        loadAllStrategies();

        // Populate the deviations array
        initializeDeviations();

        // Apply composable rule overlays (DAS/NDAS, Double-On restrictions)
        applyRuleOverlays();
    }

    /**
     * Initializes (or re-initializes) the global {@link BlackjackStrategyLoader} singleton
     * for the given {@link GameConfig}. Must be called on the main thread before worker threads start.
     *
     * @param config active simulation configuration; must not be {@code null}
     * @throws IllegalArgumentException if {@code config} is {@code null}
     */
    public static synchronized void initialize(GameConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("GameConfig must not be null.");
        }
        instance = new BlackjackStrategyLoader(config);
    }

    /**
     * Returns the initialized global {@link BlackjackStrategyLoader} instance.
     *
     * @return the active strategy loader singleton
     * @throws IllegalStateException if {@link #initialize(GameConfig)} has not been called yet
     */
    public static BlackjackStrategyLoader getInstance() {
        if (instance == null) {
            throw new IllegalStateException("Strategy loader has not been initialized yet! Call initialize(config) first.");
        }
        return instance;
    }

    /**
     * Safely queries whether a hand should surrender for the given dealer upcard and player total.
     *
     * @param dealerUpcard dealer upcard rank string ({@code "1"}–{@code "10"})
     * @param playerTotal  player hard total string
     * @return {@code true} if the hand should surrender; {@code false} if not or if keys are missing/null
     */
    public boolean shouldSurrender(String dealerUpcard, String playerTotal) {
        if (dealerUpcard == null || playerTotal == null) {
            return false;
        }
        HashMap<String, Boolean> innerMap = surrenderStrategy.get(dealerUpcard);
        if (innerMap == null) {
            return false;
        }
        Boolean result = innerMap.get(playerTotal);
        return result != null && result;
    }

    /**
     * Advanced parser distinguishing between universal surrender and H17-only surrender.
     * Expected formats:
     * "H | SURR"      -> Base move H, surrenders on BOTH S17 and H17.
     * "H | SURR_H17"  -> Base move H, surrenders ONLY on H17.
     * "S | H | SURR_H17" -> S17 is S, H17 is H, but surrenders ONLY on H17.
     */
    private ParsedMoveResult parseMove(String rawValue) {
        if (rawValue == null) {
            return new ParsedMoveResult("", false);
        }
        String[] parts = rawValue.split("\\|");
        for (int i = 0; i < parts.length; i++) {
            parts[i] = parts[i].trim();
        }

        String lastToken = parts[parts.length - 1];
        boolean hasUniversalSurrender = lastToken.equalsIgnoreCase("SURR");
        boolean hasH17OnlySurrender = lastToken.equalsIgnoreCase("SURR_H17");

        boolean shouldSurrender = false;

        // Verify global surrender permission before looking at specific table constraints
        if (config.earlySurrender() || config.lateSurrender()) {
            if (hasUniversalSurrender) {
                shouldSurrender = true;
            } else if (hasH17OnlySurrender && config.hitSoft17()) {
                shouldSurrender = true;
            }
        }

        // Isolate the regular playing choices (ignore trailing surrender parameters)
        boolean hasSurrenderToken = hasUniversalSurrender || hasH17OnlySurrender;
        int baseMoveCount = hasSurrenderToken ? parts.length - 1 : parts.length;

        String standardMove;
        if (baseMoveCount == 1) {
            standardMove = parts[0];
        } else if (baseMoveCount >= 2) {
            standardMove = config.hitSoft17() ? parts[1] : parts[0];
        } else {
            standardMove = rawValue; // Fallback rule protection
        }

        return new ParsedMoveResult(standardMove, shouldSurrender);
    }

    /**
     * Hardcodes the specific deviation rules provided.
     */
    private void initializeDeviations() {
        // True Count 0
        addDev(0, "10", "16", "S");
        addDev(0, "2", "13", "S");
        addDev(0, "3", "13", "S");
        addDev(0, "4", "12", "S");
        addDev(0, "5", "12", "S");
        addDev(0, "6", "12", "S");

        // True Count 1
        addDev(1, "1", "11", "D");
        addDev(1, "2", "9", "D");

        // True Count 2
        addDev(2, "3", "12", "S");

        // True Count 3
        addDev(3, "2", "12", "S");
        addDev(3, "7", "9", "D");

        // True Count 4
        addDev(4, "10", "15", "S");
        addDev(4, "6", "20", "split");
        addDev(4, "10", "10", "D");
        addDev(4, "1", "10", "D");

        // True Count 5
        addDev(5, "5", "20", "split");
        addDev(5, "9", "16", "S");
    }

    /**
     * Helper to insert data into the nested structure.
     */
    private void addDev(int tc, String dealer, String player, String move) {
        deviationStrategies[tc].putIfAbsent(dealer, new HashMap<>());
        ParsedMoveResult result = parseMove(move);
        deviationStrategies[tc].get(dealer).put(player, result.standardMove());
    }

    private void loadAllStrategies() {
        this.surrenderStrategy = new HashMap<>();
        this.hardStrategy = loadCategory("hard");
        this.softStrategy = loadCategory("soft");
        this.splitStrategy = loadCategory("split");
        System.out.println("Global Strategy Loader Initialized.");
    }

    HashMap<String, HashMap<String, String>> loadCategory(String categoryName) {
        HashMap<String, HashMap<String, String>> categoryMap = new HashMap<>();
        String[] dealerUpcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};

        for (String upcard : dealerUpcards) {
            String resourcePath = (categoryName == null || categoryName.isBlank())
                    ? ""
                    : "/" + categoryName.trim() + "/" + upcard + ".properties";
            HashMap<String, String> handMovesMap = loadPropertiesFromClasspath(resourcePath, upcard);

            // FIX: We now ALWAYS put the upcard in the category map, even if handMovesMap is empty.
            // This prevents chained NullPointerExceptions when calling .get(upcard).get(playerHand)
            categoryMap.put(upcard, handMovesMap);
        }
        return categoryMap;
    }

    static InputStream openResourceStream(String resourcePath) throws FileNotFoundException {
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new FileNotFoundException("Strategy resource path must not be null or blank: " + resourcePath);
        }
        InputStream is = BlackjackStrategyLoader.class.getResourceAsStream(resourcePath);
        if (is == null) {
            throw new FileNotFoundException("Strategy properties file does not exist on classpath: " + resourcePath);
        }
        return is;
    }

    HashMap<String, String> loadPropertiesFromClasspathOrThrow(String resourcePath, String dealerUpcardKey) throws IOException {
        try (InputStream is = openResourceStream(resourcePath)) {
            return loadPropertiesFromStreamOrThrow(is, resourcePath, dealerUpcardKey);
        }
    }

    HashMap<String, String> loadPropertiesFromStreamOrThrow(InputStream is, String resourcePath, String dealerUpcardKey) throws IOException {
        if (is == null) {
            throw new FileNotFoundException("Strategy input stream is null for resource: " + resourcePath);
        }

        HashMap<String, String> movesMap = new HashMap<>();
        Properties properties = new Properties();

        HashMap<String, Boolean> dealerSurrenderMap = null;
        if (dealerUpcardKey != null) {
            surrenderStrategy.putIfAbsent(dealerUpcardKey, new HashMap<>());
            dealerSurrenderMap = surrenderStrategy.get(dealerUpcardKey);
        }

        properties.load(is);
        for (String handScoreKey : properties.stringPropertyNames()) {
            String moveValue = properties.getProperty(handScoreKey);
            if (moveValue == null) {
                continue;
            }
            int commentIndex = moveValue.indexOf('#');
            String cleanValue = (commentIndex >= 0 ? moveValue.substring(0, commentIndex) : moveValue).trim();
            if (cleanValue.isEmpty()) {
                continue;
            }

            ParsedMoveResult parsedResult = parseMove(cleanValue);
            movesMap.put(handScoreKey, parsedResult.standardMove());

            if (dealerSurrenderMap != null
                    && (parsedResult.shouldSurrender() || !dealerSurrenderMap.containsKey(handScoreKey))) {
                dealerSurrenderMap.put(handScoreKey, parsedResult.shouldSurrender());
            }
        }
        return movesMap;
    }

    private HashMap<String, String> loadPropertiesFromClasspath(String resourcePath, String dealerUpcardKey) {
        return loadProperties(resourcePath, dealerUpcardKey, BlackjackStrategyLoader::openResourceStream);
    }

    HashMap<String, String> loadProperties(String resourcePath, String dealerUpcardKey, ResourceStreamSupplier streamSupplier) {
        if (dealerUpcardKey != null) {
            surrenderStrategy.putIfAbsent(dealerUpcardKey, new HashMap<>());
        }

        try {
            if (resourcePath == null || resourcePath.isBlank()) {
                throw new FileNotFoundException("Strategy resource path must not be null or blank: " + resourcePath);
            }
            if (streamSupplier == null) {
                throw new FileNotFoundException("Strategy stream supplier is null for resource: " + resourcePath);
            }
            try (InputStream is = streamSupplier.open(resourcePath)) {
                return loadPropertiesFromStreamOrThrow(is, resourcePath, dealerUpcardKey);
            }
        } catch (FileNotFoundException e) {
            System.err.println("Strategy file not found at: " + resourcePath + " due to: " + e.getMessage());
            return new HashMap<>();
        } catch (IOException e) {
            System.err.println("Failed to read properties file at: " + resourcePath + " due to: " + e.getMessage());
            return new HashMap<>();
        }
    }

    /**
     * Applies rule-dependent Basic Strategy & deviation overlays on top of the 30 base .properties files.
     * Scoped strictly to explicit rule flags (DAS/NDAS and Double-On restrictions).
     */
    private void applyRuleOverlays() {
        applyDasSplitOverlay();
        applyDoubleRuleOverlay();
        applyCoverOverlays();
    }

    private void applyCoverOverlays() {
        if (config.coverRules().noSplitTens()) {
            for (HashMap<String, HashMap<String, String>> tcMap : deviationStrategies) {
                for (HashMap<String, String> upcardMap : tcMap.values()) {
                    if ("split".equalsIgnoreCase(upcardMap.get("20"))) {
                        upcardMap.remove("20");
                    }
                }
            }
        }
    }

    private void applyDasSplitOverlay() {
        if (config.doubleAfterSplit()) {
            // DAS enables splitting 4,4 vs 5/6 and keeps 2,2/3,3 vs 2/3 & 6,6 vs 2 as split
            setSplitMove("5", "4", "split");
            setSplitMove("6", "4", "split");
            setSplitMove("2", "2", "split");
            setSplitMove("3", "2", "split");
            setSplitMove("2", "3", "split");
            setSplitMove("3", "3", "split");
            setSplitMove("2", "6", "split");
        } else {
            // NDAS: do not split 2,2 or 3,3 vs 2/3, 4,4 vs 5/6, or 6,6 vs 2
            setSplitMove("5", "4", "dont_split");
            setSplitMove("6", "4", "dont_split");
            setSplitMove("2", "2", "dont_split");
            setSplitMove("3", "2", "dont_split");
            setSplitMove("2", "3", "dont_split");
            setSplitMove("3", "3", "dont_split");
            setSplitMove("2", "6", "dont_split");
        }
    }

    private void setSplitMove(String dealerUpcard, String pairRank, String move) {
        HashMap<String, String> dealerMap = splitStrategy.get(dealerUpcard);
        if (dealerMap != null) {
            dealerMap.put(pairRank, move);
        }
    }

    private void applyDoubleRuleOverlay() {
        GameConfig.DoubleRule rule = config.doubleRule();
        if (rule == GameConfig.DoubleRule.ANY) {
            return;
        }

        // Under 9-11 or 10-11, soft doubles are disallowed: Soft 18+ (key >= 7) stands (Ds), Soft 13-17 hits (Dh)
        for (HashMap<String, String> upcardMap : softStrategy.values()) {
            for (String nonAceKey : upcardMap.keySet()) {
                if ("D".equals(upcardMap.get(nonAceKey))) {
                    int nonAceVal = Integer.parseInt(nonAceKey);
                    upcardMap.put(nonAceKey, nonAceVal >= 7 ? "S" : "H");
                }
            }
        }

        // Under 10-11, doubling on hard 9 is also disallowed (falls back to Hit)
        if (rule == GameConfig.DoubleRule.TEN_TO_ELEVEN) {
            for (HashMap<String, String> upcardMap : hardStrategy.values()) {
                if ("D".equals(upcardMap.get("9"))) {
                    upcardMap.put("9", "H");
                }
            }
            for (HashMap<String, HashMap<String, String>> tcMap : deviationStrategies) {
                for (HashMap<String, String> upcardMap : tcMap.values()) {
                    if ("D".equals(upcardMap.get("9"))) {
                        upcardMap.put("9", "H");
                    }
                }
            }
        }
    }

    /**
     * Returns the {@link GameConfig} used to build this strategy loader.
     *
     * @return active {@link GameConfig}
     */
    public GameConfig getConfig() { return config; }

    /**
     * Returns the hard-hand Basic Strategy lookup map ({@code dealerUpcard -> playerTotal -> move}).
     *
     * @return hard-hand strategy map
     */
    public HashMap<String, HashMap<String, String>> getHardStrategy() { return hardStrategy; }

    /**
     * Returns the soft-hand Basic Strategy lookup map ({@code dealerUpcard -> nonAceTotal -> move}).
     *
     * @return soft-hand strategy map
     */
    public HashMap<String, HashMap<String, String>> getSoftStrategy() { return softStrategy; }

    /**
     * Returns the pair-splitting Basic Strategy lookup map ({@code dealerUpcard -> pairRank -> decision}).
     *
     * @return split strategy map
     */
    public HashMap<String, HashMap<String, String>> getSplitStrategy() { return splitStrategy; }

    /**
     * Returns the surrender decision map ({@code dealerUpcard -> playerTotal -> shouldSurrender}).
     *
     * @return surrender strategy map
     */
    public HashMap<String, HashMap<String, Boolean>> getSurrenderStrategy() { return surrenderStrategy; }

    /**
     * Returns the array of count-based deviation maps indexed by True Count ({@code 0}–{@code 5}).
     *
     * @return array of deviation strategy maps
     */
    public HashMap<String, HashMap<String, String>>[] getDeviationStrategies() { return deviationStrategies; }
}