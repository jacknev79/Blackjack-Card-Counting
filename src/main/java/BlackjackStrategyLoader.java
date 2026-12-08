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

    /** Primitive action code: no entry present in strategy table (fall back to failsafe). */
    public static final byte ACTION_NONE = 0;
    /** Primitive action code: Hit ({@code "H"}). */
    public static final byte ACTION_HIT = 1;
    /** Primitive action code: Stand ({@code "S"}). */
    public static final byte ACTION_STAND = 2;
    /** Primitive action code: Double Down ({@code "D"}). */
    public static final byte ACTION_DOUBLE = 3;
    /** Primitive action code: Split pair ({@code "split"}). */
    public static final byte ACTION_SPLIT = 4;
    /** Primitive action code: unrecognized non-null move string (e.g. {@code "dont_split"} or custom token). */
    public static final byte ACTION_UNKNOWN = 5;

    private final class TrackingMap<K, V> extends HashMap<K, V> {
        @Override
        public V put(K key, V value) {
            fastTablesDirty = true;
            return super.put(key, value);
        }

        @Override
        public void putAll(java.util.Map<? extends K, ? extends V> m) {
            fastTablesDirty = true;
            super.putAll(m);
        }

        @Override
        public V remove(Object key) {
            fastTablesDirty = true;
            return super.remove(key);
        }

        @Override
        public void clear() {
            fastTablesDirty = true;
            super.clear();
        }
    }

    // The single cached instance
    private static volatile BlackjackStrategyLoader instance;

    private final GameConfig config;

    private HashMap<String, HashMap<String, String>> hardStrategy = new TrackingMap<>();
    private HashMap<String, HashMap<String, String>> softStrategy = new TrackingMap<>();
    private HashMap<String, HashMap<String, String>> splitStrategy = new TrackingMap<>();
    private HashMap<String, HashMap<String, Boolean>> surrenderStrategy = new TrackingMap<>();

    // The deviations array: Index is the True Count (0-5)
    private final HashMap<String, HashMap<String, String>>[] deviationStrategies;

    private static final class FastTables {
        final byte[][] hardTable = new byte[11][22];
        final byte[][] softTable = new byte[11][10];
        final byte[][] splitTable = new byte[11][11];
        final boolean[][] surrenderTable = new boolean[11][22];
        // Index 0 = negative TC (< 0), indices 1..6 = TC 0..5 (pre-cascaded for O(1) lookup)
        final byte[][][] deviationTable = new byte[7][11][22];
    }

    // Compiled L1-cache-friendly primitive lookup tables (atomic immutable snapshot)
    private volatile boolean fastTablesDirty = true;
    private volatile FastTables fastTables;

    // 1. Private constructor: Executed once during initialize()
    @SuppressWarnings("unchecked")
    private BlackjackStrategyLoader(GameConfig config) {
        this.config = config;

        // Initialize the array to size 6
        this.deviationStrategies = new HashMap[6];
        for (int i = 0; i < 6; i++) {
            deviationStrategies[i] = new TrackingMap<>();
        }

        // Load standard files from the classpath (fail-fast if any required resource is missing/corrupt)
        loadAllStrategies();

        // Populate the deviations array
        initializeDeviations();

        // Apply composable rule overlays (DAS/NDAS, Double-On restrictions)
        applyRuleOverlays();

        // Compile fast primitive tables
        rebuildFastTables();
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
        deviationStrategies[tc].putIfAbsent(dealer, new TrackingMap<>());
        ParsedMoveResult result = parseMove(move);
        deviationStrategies[tc].get(dealer).put(player, result.standardMove());
    }

    private void loadAllStrategies() {
        this.surrenderStrategy = new TrackingMap<>();
        this.hardStrategy = loadCategoryStrict("hard");
        this.softStrategy = loadCategoryStrict("soft");
        this.splitStrategy = loadCategoryStrict("split");
        System.out.println("Global Strategy Loader Initialized.");
    }

    HashMap<String, HashMap<String, String>> loadCategoryStrict(String categoryName) {
        HashMap<String, HashMap<String, String>> categoryMap = new TrackingMap<>();
        String[] dealerUpcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};

        for (String upcard : dealerUpcards) {
            String resourcePath = (categoryName == null || categoryName.isBlank())
                    ? ""
                    : "/" + categoryName.trim() + "/" + upcard + ".properties";
            try {
                HashMap<String, String> handMovesMap = loadPropertiesFromClasspathOrThrow(resourcePath, upcard);
                categoryMap.put(upcard, handMovesMap);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to load required strategy resource: " + resourcePath, e);
            }
        }
        return categoryMap;
    }

    HashMap<String, HashMap<String, String>> loadCategory(String categoryName) {
        HashMap<String, HashMap<String, String>> categoryMap = new TrackingMap<>();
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

        HashMap<String, String> movesMap = new TrackingMap<>();
        Properties properties = new Properties();

        HashMap<String, Boolean> dealerSurrenderMap = null;
        if (dealerUpcardKey != null) {
            surrenderStrategy.putIfAbsent(dealerUpcardKey, new TrackingMap<>());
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
            surrenderStrategy.putIfAbsent(dealerUpcardKey, new TrackingMap<>());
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
                    int nonAceVal;
                    try {
                        nonAceVal = Integer.parseInt(nonAceKey);
                    } catch (NumberFormatException e) {
                        throw new IllegalStateException(
                                "Invalid numeric soft-hand key '" + nonAceKey + "' in soft strategy table", e);
                    }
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

    private static byte encodeAction(String move) {
        if (move == null) return ACTION_NONE;
        return switch (move) {
            case "H" -> ACTION_HIT;
            case "S" -> ACTION_STAND;
            case "D" -> ACTION_DOUBLE;
            default -> "split".equalsIgnoreCase(move) ? ACTION_SPLIT : ACTION_UNKNOWN;
        };
    }

    /**
     * Converts a primitive action code back to its canonical string representation.
     *
     * @param action primitive action code
     * @return {@code "H"}, {@code "S"}, {@code "D"}, {@code "split"}, or {@code null}
     */
    public static String decodeAction(byte action) {
        return switch (action) {
            case ACTION_HIT -> "H";
            case ACTION_STAND -> "S";
            case ACTION_DOUBLE -> "D";
            case ACTION_SPLIT -> "split";
            default -> null;
        };
    }

    private FastTables getFastTables() {
        FastTables snapshot = this.fastTables;
        if (fastTablesDirty || snapshot == null) {
            return rebuildFastTables();
        }
        return snapshot;
    }

    /**
     * Recompiles the primitive lookup arrays from the underlying strategy maps into a
     * new immutable snapshot and publishes it atomically.
     *
     * @return the newly compiled {@link FastTables} snapshot
     */
    public synchronized FastTables rebuildFastTables() {
        if (!fastTablesDirty && this.fastTables != null) {
            return this.fastTables;
        }
        FastTables t = new FastTables();

        for (int u = 1; u <= 10; u++) {
            String upKey = String.valueOf(u);

            HashMap<String, String> hMap = hardStrategy.get(upKey);
            if (hMap != null) {
                for (int score = 0; score <= 21; score++) {
                    t.hardTable[u][score] = encodeAction(hMap.get(String.valueOf(score)));
                }
            }

            HashMap<String, String> sMap = softStrategy.get(upKey);
            if (sMap != null) {
                for (int nonAce = 0; nonAce <= 9; nonAce++) {
                    t.softTable[u][nonAce] = encodeAction(sMap.get(String.valueOf(nonAce)));
                }
            }

            HashMap<String, String> spMap = splitStrategy.get(upKey);
            if (spMap != null) {
                for (int rank = 1; rank <= 10; rank++) {
                    t.splitTable[u][rank] = encodeAction(spMap.get(String.valueOf(rank)));
                }
            }

            HashMap<String, Boolean> surrMap = surrenderStrategy.get(upKey);
            if (surrMap != null) {
                for (int score = 0; score <= 21; score++) {
                    Boolean v = surrMap.get(String.valueOf(score));
                    t.surrenderTable[u][score] = (v != null && v);
                }
            }

            // Negative TC (index 0): TC 0 index plays ("S") Hit below TC 0
            HashMap<String, String> tc0Map = deviationStrategies[0].get(upKey);
            if (tc0Map != null) {
                for (int score = 0; score <= 21; score++) {
                    if ("S".equals(tc0Map.get(String.valueOf(score)))) {
                        t.deviationTable[0][u][score] = ACTION_HIT;
                    }
                }
            }

            // TC 0..5 (indices 1..6): pre-cascaded from j = tc down to 0 for single-shot O(1) lookup
            for (int tc = 0; tc < deviationStrategies.length; tc++) {
                for (int score = 0; score <= 21; score++) {
                    String scoreKey = String.valueOf(score);
                    byte resolved = ACTION_NONE;
                    for (int j = tc; j >= 0; j--) {
                        HashMap<String, String> dMap = deviationStrategies[j].get(upKey);
                        if (dMap != null) {
                            String move = dMap.get(scoreKey);
                            if (move != null) {
                                resolved = encodeAction(move);
                                break;
                            }
                        }
                    }
                    t.deviationTable[tc + 1][u][score] = resolved;
                }
            }
        }
        this.fastTables = t;
        this.fastTablesDirty = false;
        return t;
    }

    /**
     * Zero-allocation lookup for hard-hand basic strategy.
     *
     * @param dealerUpcard dealer upcard rank ({@code 1}–{@code 10})
     * @param hardScore    player hard hand total ({@code 0}–{@code 21})
     * @return primitive action code
     */
    public byte lookupHardFast(int dealerUpcard, int hardScore) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || hardScore < 0 || hardScore > 21) return ACTION_NONE;
        return getFastTables().hardTable[dealerUpcard][hardScore];
    }

    /**
     * Zero-allocation lookup for soft-hand basic strategy.
     *
     * @param dealerUpcard dealer upcard rank ({@code 1}–{@code 10})
     * @param nonAceTotal  sum of all cards except the first Ace ({@code 0}–{@code 9})
     * @return primitive action code
     */
    public byte lookupSoftFast(int dealerUpcard, int nonAceTotal) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || nonAceTotal < 0 || nonAceTotal > 9) return ACTION_NONE;
        return getFastTables().softTable[dealerUpcard][nonAceTotal];
    }

    /**
     * Zero-allocation lookup for pair-splitting basic strategy.
     *
     * @param dealerUpcard dealer upcard rank ({@code 1}–{@code 10})
     * @param pairRank     rank value of the pair ({@code 1}–{@code 10})
     * @return {@code true} if basic strategy says to split
     */
    public boolean shouldSplitFast(int dealerUpcard, int pairRank) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || pairRank < 1 || pairRank > 10) return false;
        return getFastTables().splitTable[dealerUpcard][pairRank] == ACTION_SPLIT;
    }

    /**
     * Zero-allocation lookup for surrender strategy.
     *
     * @param dealerUpcard dealer upcard rank ({@code 1}–{@code 10})
     * @param hardScore    player hard hand total ({@code 0}–{@code 21})
     * @return {@code true} if the hand should surrender
     */
    public boolean shouldSurrenderFast(int dealerUpcard, int hardScore) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || hardScore < 0 || hardScore > 21) return false;
        return getFastTables().surrenderTable[dealerUpcard][hardScore];
    }

    /**
     * Zero-allocation single-shot lookup for True Count play deviations.
     *
     * @param dealerUpcard dealer upcard rank ({@code 1}–{@code 10})
     * @param score        player hand score ({@code 0}–{@code 21})
     * @param trueCount    current shoe true count
     * @return primitive action code ({@link #ACTION_NONE} if no deviation applies)
     */
    public byte lookupDeviationFast(int dealerUpcard, int score, int trueCount) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || score < 0 || score > 21) return ACTION_NONE;
        int tcIdx = (trueCount < 0) ? 0 : Math.min(trueCount, 5) + 1;
        return getFastTables().deviationTable[tcIdx][dealerUpcard][score];
    }
}