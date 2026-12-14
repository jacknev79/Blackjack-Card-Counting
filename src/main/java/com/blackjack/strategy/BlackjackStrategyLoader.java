package com.blackjack.strategy;

import com.blackjack.config.DeviationRule;
import com.blackjack.config.DeviationRule.DeviationAction;
import com.blackjack.config.DeviationRule.HandCategory;
import com.blackjack.config.GameConfig;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Immutable strategy table container that loads Basic Strategy and surrender rules from
 * classpath {@code .properties} files, resolves True Count / Running Count deviations from
 * {@link GameConfig#deviations()}, applies rule-dependent overlays ({@code S17/H17}, surrender,
 * {@code DAS/NDAS}, {@code --double-on}, {@code --no-split-tens}, and {@code --no-insurance}),
 * and compiles L1-cache-friendly primitive lookup tables once at construction time.
 * <p>
 * Prefer {@link #forConfig(GameConfig)} for dependency-injected, isolated instances
 * (safe for concurrent multi-config runs and parallel penetration sweeps).
 */
public final class BlackjackStrategyLoader {

    /**
     * Parsed strategy entry pairing a standard move ({@code "H"}, {@code "S"}, {@code "D"},
     * or {@code "split"}) with whether the hand should surrender when surrender is enabled.
     *
     * @param standardMove    playing action when not surrendering
     * @param shouldSurrender {@code true} if surrender applies under the active table configuration
     */
    public record ParsedMoveResult(String standardMove, boolean shouldSurrender) {}

    @FunctionalInterface
    interface ResourceStreamSupplier {
        InputStream open(String resourcePath) throws IOException;
    }

    /** Primitive action code: no entry present in strategy/deviation table (fall back). */
    public static final byte ACTION_NONE = 0;
    /** Primitive action code: Hit ({@code "H"}). */
    public static final byte ACTION_HIT = 1;
    /** Primitive action code: Stand ({@code "S"}). */
    public static final byte ACTION_STAND = 2;
    /** Primitive action code: Double Down ({@code "D"}). */
    public static final byte ACTION_DOUBLE = 3;
    /** Primitive action code: Split pair ({@code "split"}). */
    public static final byte ACTION_SPLIT = 4;
    /** Primitive action code: unrecognized non-null move string (e.g. {@code "dont_split"} in basic table). */
    public static final byte ACTION_UNKNOWN = 5;
    /** Primitive action code: explicitly suppress pair splitting via deviation ({@code "NOSPLIT"}). */
    public static final byte ACTION_DONT_SPLIT = 6;

    /** Surrender deviation code: no surrender deviation triggers (fall back to Basic Strategy surrender). */
    public static final byte SURR_DEV_NONE = 0;
    /** Surrender deviation code: deviate to Surrender ({@code "SURR"}). */
    public static final byte SURR_DEV_SURRENDER = 1;
    /** Surrender deviation code: deviate to suppress Surrender ({@code "NOSURR"}). */
    public static final byte SURR_DEV_DONT_SURRENDER = 2;

    private static final class FastTables {
        final byte[][] hardTable = new byte[11][22];
        final byte[][] softTable = new byte[11][10];
        final byte[][] splitTable = new byte[11][11];
        final boolean[][] surrenderTable = new boolean[11][22];

        final boolean hasDeviations;
        final int minTcBound;
        final int maxTcBound;
        final byte[][][] hardDevTable;
        final byte[][][] softDevTable;
        final byte[][][] pairDevTable;
        final byte[][][] surrenderDevTable;
        final boolean[] insuranceTable;

        FastTables(List<DeviationRule> activeDeviations) {
            if (activeDeviations == null || activeDeviations.isEmpty()) {
                this.hasDeviations = false;
                this.minTcBound = 0;
                this.maxTcBound = 0;
                this.hardDevTable = null;
                this.softDevTable = null;
                this.pairDevTable = null;
                this.surrenderDevTable = null;
                this.insuranceTable = null;
            } else {
                this.hasDeviations = true;
                int minThresh = Integer.MAX_VALUE;
                int maxThresh = Integer.MIN_VALUE;
                for (DeviationRule rule : activeDeviations) {
                    if (rule.threshold() < minThresh) minThresh = rule.threshold();
                    if (rule.threshold() > maxThresh) maxThresh = rule.threshold();
                }
                // Extending 1 unit past [minThresh, maxThresh] captures all <= and >= transitions exactly
                this.minTcBound = Math.subtractExact(minThresh, 1);
                this.maxTcBound = Math.addExact(maxThresh, 1);
                int slots = Math.addExact(Math.subtractExact(maxTcBound, minTcBound), 1);

                this.hardDevTable = new byte[slots][11][22];
                this.softDevTable = new byte[slots][11][10];
                this.pairDevTable = new byte[slots][11][11];
                this.surrenderDevTable = new byte[slots][11][22];
                this.insuranceTable = new boolean[slots];
            }
        }

        int tcSlot(int trueCount) {
            int clamped = Math.clamp(trueCount, minTcBound, maxTcBound);
            return clamped - minTcBound;
        }
    }

    // Legacy global singleton reference (prefer forConfig() + dependency injection)
    private static volatile BlackjackStrategyLoader instance;

    private final GameConfig config;
    private final Map<String, Map<String, String>> hardStrategy;
    private final Map<String, Map<String, String>> softStrategy;
    private final Map<String, Map<String, String>> splitStrategy;
    private final Map<String, Map<String, Boolean>> surrenderStrategy;
    private final List<DeviationRule> activeDeviations;
    private final FastTables fastTables;

    private BlackjackStrategyLoader(GameConfig config) {
        this.config = config;

        Map<String, Map<String, Boolean>> mutableSurrender = new HashMap<>();
        Map<String, Map<String, String>> mutableHard = loadCategoryStrict(config, "hard", mutableSurrender);
        Map<String, Map<String, String>> mutableSoft = loadCategoryStrict(config, "soft", mutableSurrender);
        Map<String, Map<String, String>> mutableSplit = loadCategoryStrict(config, "split", mutableSurrender);

        applyDasSplitOverlay(config, mutableSplit);
        applyDoubleRuleOverlay(config, mutableHard, mutableSoft);

        this.hardStrategy = deepUnmodifiableCopy(mutableHard);
        this.softStrategy = deepUnmodifiableCopy(mutableSoft);
        this.splitStrategy = deepUnmodifiableCopy(mutableSplit);
        this.surrenderStrategy = deepUnmodifiableCopy(mutableSurrender);
        this.activeDeviations = buildEffectiveDeviations(config);
        this.fastTables = buildFastTables(
                this.hardStrategy, this.softStrategy, this.splitStrategy,
                this.surrenderStrategy, this.activeDeviations);
    }

    private BlackjackStrategyLoader(
            GameConfig config,
            Map<String, ? extends Map<String, String>> hard,
            Map<String, ? extends Map<String, String>> soft,
            Map<String, ? extends Map<String, String>> split,
            Map<String, ? extends Map<String, Boolean>> surrender,
            List<DeviationRule> deviations
    ) {
        this.config = config;
        this.hardStrategy = deepUnmodifiableCopy(hard);
        this.softStrategy = deepUnmodifiableCopy(soft);
        this.splitStrategy = deepUnmodifiableCopy(split);
        this.surrenderStrategy = deepUnmodifiableCopy(surrender);
        this.activeDeviations = List.copyOf(deviations);
        this.fastTables = buildFastTables(
                this.hardStrategy, this.softStrategy, this.splitStrategy,
                this.surrenderStrategy, this.activeDeviations);
    }

    /**
     * Creates a standalone, isolated, immutable {@link BlackjackStrategyLoader} for {@code config}
     * without mutating any global static state.
     *
     * @param config active simulation configuration; must not be {@code null}
     * @return new immutable strategy table instance
     * @throws IllegalArgumentException if {@code config} is {@code null}
     */
    public static BlackjackStrategyLoader forConfig(GameConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("GameConfig must not be null.");
        }
        return new BlackjackStrategyLoader(config);
    }

    /**
     * Returns a new immutable {@link BlackjackStrategyLoader} replacing any non-null strategy tables
     * with defensive deep copies and recompiling the internal fast lookup tables.
     */
    public BlackjackStrategyLoader withTables(
            Map<String, ? extends Map<String, String>> hardOverride,
            Map<String, ? extends Map<String, String>> softOverride,
            Map<String, ? extends Map<String, String>> splitOverride,
            Map<String, ? extends Map<String, Boolean>> surrenderOverride
    ) {
        return new BlackjackStrategyLoader(
                this.config,
                hardOverride != null ? hardOverride : this.hardStrategy,
                softOverride != null ? softOverride : this.softStrategy,
                splitOverride != null ? splitOverride : this.splitStrategy,
                surrenderOverride != null ? surrenderOverride : this.surrenderStrategy,
                this.activeDeviations
        );
    }

    /**
     * Initializes (or re-initializes) the legacy global {@link BlackjackStrategyLoader} singleton
     * for the given {@link GameConfig}.
     *
     * @param config active simulation configuration; must not be {@code null}
     * @throws IllegalArgumentException if {@code config} is {@code null}
     */
    public static synchronized void initialize(GameConfig config) {
        instance = forConfig(config);
    }

    /**
     * Package-private hook for unit tests in {@code com.blackjack.strategy} to clear the singleton without reflection.
     */
    static synchronized void resetSingletonForTesting() {
        instance = null;
    }

    /**
     * Returns the initialized legacy global {@link BlackjackStrategyLoader} instance.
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
     * Safely queries whether a hand should surrender for the given dealer upcard and player total
     * under Basic Strategy.
     */
    public boolean shouldSurrender(String dealerUpcard, String playerTotal) {
        if (dealerUpcard == null || playerTotal == null) {
            return false;
        }
        Map<String, Boolean> innerMap = surrenderStrategy.get(dealerUpcard);
        if (innerMap == null) {
            return false;
        }
        Boolean result = innerMap.get(playerTotal);
        return result != null && result;
    }

    ParsedMoveResult parseMove(String rawValue) {
        return parseMove(this.config, rawValue);
    }

    private static ParsedMoveResult parseMove(GameConfig config, String rawValue) {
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

        if (config.earlySurrender() || config.lateSurrender()) {
            if (hasUniversalSurrender) {
                shouldSurrender = true;
            } else if (hasH17OnlySurrender && config.hitSoft17()) {
                shouldSurrender = true;
            }
        }

        boolean hasSurrenderToken = hasUniversalSurrender || hasH17OnlySurrender;
        int baseMoveCount = hasSurrenderToken ? parts.length - 1 : parts.length;

        String standardMove;
        if (baseMoveCount == 1) {
            standardMove = parts[0];
        } else if (baseMoveCount >= 2) {
            standardMove = config.hitSoft17() ? parts[1] : parts[0];
        } else {
            standardMove = rawValue;
        }

        return new ParsedMoveResult(standardMove, shouldSurrender);
    }

    Map<String, Map<String, String>> loadCategoryStrict(String categoryName) {
        return loadCategoryStrict(this.config, categoryName, new HashMap<>());
    }

    private static Map<String, Map<String, String>> loadCategoryStrict(
            GameConfig config,
            String categoryName,
            Map<String, Map<String, Boolean>> surrenderTarget
    ) {
        Map<String, Map<String, String>> categoryMap = new HashMap<>();
        String[] dealerUpcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};

        for (String upcard : dealerUpcards) {
            String resourcePath = (categoryName == null || categoryName.isBlank())
                    ? ""
                    : "/" + categoryName.trim() + "/" + upcard + ".properties";
            try {
                Map<String, String> handMovesMap = loadPropertiesFromClasspathOrThrow(config, resourcePath, upcard, surrenderTarget);
                categoryMap.put(upcard, handMovesMap);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to load required strategy resource: " + resourcePath, e);
            }
        }
        return categoryMap;
    }

    Map<String, Map<String, String>> loadCategory(String categoryName) {
        Map<String, Map<String, String>> categoryMap = new HashMap<>();
        Map<String, Map<String, Boolean>> scratchSurrender = new HashMap<>();
        String[] dealerUpcards = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"};

        for (String upcard : dealerUpcards) {
            String resourcePath = (categoryName == null || categoryName.isBlank())
                    ? ""
                    : "/" + categoryName.trim() + "/" + upcard + ".properties";
            Map<String, String> handMovesMap = loadProperties(resourcePath, upcard, BlackjackStrategyLoader::openResourceStream, scratchSurrender);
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

    Map<String, String> loadPropertiesFromClasspathOrThrow(String resourcePath, String dealerUpcardKey) throws IOException {
        return loadPropertiesFromClasspathOrThrow(this.config, resourcePath, dealerUpcardKey, new HashMap<>());
    }

    private static Map<String, String> loadPropertiesFromClasspathOrThrow(
            GameConfig config,
            String resourcePath,
            String dealerUpcardKey,
            Map<String, Map<String, Boolean>> surrenderTarget
    ) throws IOException {
        try (InputStream is = openResourceStream(resourcePath)) {
            return loadPropertiesFromStreamOrThrow(config, is, resourcePath, dealerUpcardKey, surrenderTarget);
        }
    }

    Map<String, String> loadPropertiesFromStreamOrThrow(InputStream is, String resourcePath, String dealerUpcardKey) throws IOException {
        return loadPropertiesFromStreamOrThrow(this.config, is, resourcePath, dealerUpcardKey, new HashMap<>());
    }

    private static Map<String, String> loadPropertiesFromStreamOrThrow(
            GameConfig config,
            InputStream is,
            String resourcePath,
            String dealerUpcardKey,
            Map<String, Map<String, Boolean>> surrenderTarget
    ) throws IOException {
        if (is == null) {
            throw new FileNotFoundException("Strategy input stream is null for resource: " + resourcePath);
        }

        Map<String, String> movesMap = new HashMap<>();
        Properties properties = new Properties();

        Map<String, Boolean> dealerSurrenderMap = null;
        if (dealerUpcardKey != null && surrenderTarget != null) {
            dealerSurrenderMap = surrenderTarget.computeIfAbsent(dealerUpcardKey, k -> new HashMap<>());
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

            ParsedMoveResult parsedResult = parseMove(config, cleanValue);
            movesMap.put(handScoreKey, parsedResult.standardMove());

            if (dealerSurrenderMap != null
                    && (parsedResult.shouldSurrender() || !dealerSurrenderMap.containsKey(handScoreKey))) {
                dealerSurrenderMap.put(handScoreKey, parsedResult.shouldSurrender());
            }
        }
        return movesMap;
    }

    Map<String, String> loadPropertiesFromClasspath(
            String resourcePath,
            String dealerUpcardKey,
            Map<String, Map<String, Boolean>> surrenderTarget
    ) {
        return loadProperties(resourcePath, dealerUpcardKey, BlackjackStrategyLoader::openResourceStream, surrenderTarget);
    }

    Map<String, String> loadProperties(
            String resourcePath,
            String dealerUpcardKey,
            ResourceStreamSupplier streamSupplier,
            Map<String, Map<String, Boolean>> surrenderTarget
    ) {
        if (dealerUpcardKey != null && surrenderTarget != null) {
            surrenderTarget.computeIfAbsent(dealerUpcardKey, k -> new HashMap<>());
        }

        try {
            if (resourcePath == null || resourcePath.isBlank()) {
                throw new FileNotFoundException("Strategy resource path must not be null or blank: " + resourcePath);
            }
            if (streamSupplier == null) {
                throw new FileNotFoundException("Strategy stream supplier is null for resource: " + resourcePath);
            }
            try (InputStream is = streamSupplier.open(resourcePath)) {
                return loadPropertiesFromStreamOrThrow(this.config, is, resourcePath, dealerUpcardKey, surrenderTarget);
            }
        } catch (FileNotFoundException e) {
            System.err.println("Strategy file not found at: " + resourcePath + " due to: " + e.getMessage());
            return new HashMap<>();
        } catch (IOException e) {
            System.err.println("Failed to read properties file at: " + resourcePath + " due to: " + e.getMessage());
            return new HashMap<>();
        }
    }

    private static List<DeviationRule> buildEffectiveDeviations(GameConfig config) {
        List<DeviationRule> resolved = config.deviations().rulesFor(config.hitSoft17());
        if (resolved.isEmpty()) {
            return List.of();
        }
        boolean noSplitTens = config.coverRules().noSplitTens();
        boolean noInsurance = config.coverRules().noInsurance();
        boolean surrenderAllowed = config.earlySurrender() || config.lateSurrender();
        GameConfig.DoubleRule doubleRule = config.doubleRule();

        List<DeviationRule> adjusted = new ArrayList<>(resolved.size());
        for (DeviationRule rule : resolved) {
            if (noSplitTens && rule.category() == HandCategory.PAIR
                    && rule.playerKey() == 10 && rule.action() == DeviationAction.SPLIT) {
                continue;
            }
            if (noInsurance && rule.category() == HandCategory.INSURANCE
                    && rule.action() == DeviationAction.INSURE) {
                continue;
            }
            if (!surrenderAllowed && rule.category() == HandCategory.SURRENDER) {
                continue;
            }
            if (doubleRule != GameConfig.DoubleRule.ANY && rule.action() == DeviationAction.DOUBLE) {
                if (rule.category() == HandCategory.SOFT) {
                    DeviationAction fallback = rule.playerKey() >= 7 ? DeviationAction.STAND : DeviationAction.HIT;
                    adjusted.add(new DeviationRule(
                            rule.category(), rule.playerKey(), rule.dealerUpcard(),
                            rule.comparison(), rule.threshold(), fallback, rule.ruleScope()));
                    continue;
                } else if (rule.category() == HandCategory.HARD) {
                    boolean permitted = switch (doubleRule) {
                        case ANY -> true;
                        case NINE_TO_ELEVEN -> rule.playerKey() >= 9 && rule.playerKey() <= 11;
                        case TEN_TO_ELEVEN -> rule.playerKey() == 10 || rule.playerKey() == 11;
                    };
                    if (!permitted) {
                        DeviationAction fallback = rule.playerKey() >= 18 ? DeviationAction.STAND : DeviationAction.HIT;
                        adjusted.add(new DeviationRule(
                                rule.category(), rule.playerKey(), rule.dealerUpcard(),
                                rule.comparison(), rule.threshold(), fallback, rule.ruleScope()));
                        continue;
                    }
                }
            }
            adjusted.add(rule);
        }
        return List.copyOf(adjusted);
    }

    private static void applyDasSplitOverlay(GameConfig config, Map<String, Map<String, String>> splitStrategy) {
        String move = config.doubleAfterSplit() ? "split" : "dont_split";
        setSplitMove(splitStrategy, "5", "4", move);
        setSplitMove(splitStrategy, "6", "4", move);
        setSplitMove(splitStrategy, "2", "2", move);
        setSplitMove(splitStrategy, "3", "2", move);
        setSplitMove(splitStrategy, "2", "3", move);
        setSplitMove(splitStrategy, "3", "3", move);
        setSplitMove(splitStrategy, "2", "6", move);
    }

    private static void setSplitMove(
            Map<String, Map<String, String>> splitStrategy,
            String dealerUpcard,
            String pairRank,
            String move
    ) {
        Map<String, String> dealerMap = splitStrategy.get(dealerUpcard);
        if (dealerMap != null) {
            dealerMap.put(pairRank, move);
        }
    }

    private static void applyDoubleRuleOverlay(
            GameConfig config,
            Map<String, Map<String, String>> hardStrategy,
            Map<String, Map<String, String>> softStrategy
    ) {
        GameConfig.DoubleRule rule = config.doubleRule();
        if (rule == GameConfig.DoubleRule.ANY) {
            return;
        }

        for (Map<String, String> upcardMap : softStrategy.values()) {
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

        for (Map<String, String> upcardMap : hardStrategy.values()) {
            for (String scoreKey : upcardMap.keySet()) {
                if ("D".equals(upcardMap.get(scoreKey))) {
                    int scoreVal;
                    try {
                        scoreVal = Integer.parseInt(scoreKey);
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    boolean permitted = (rule == GameConfig.DoubleRule.NINE_TO_ELEVEN)
                            ? (scoreVal >= 9 && scoreVal <= 11)
                            : (scoreVal == 10 || scoreVal == 11);
                    if (!permitted) {
                        upcardMap.put(scoreKey, scoreVal >= 18 ? "S" : "H");
                    }
                }
            }
        }
    }

    private static <V> Map<String, Map<String, V>> deepUnmodifiableCopy(Map<String, ? extends Map<String, V>> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Map<String, V>> outer = new HashMap<>(source.size());
        for (Map.Entry<String, ? extends Map<String, V>> entry : source.entrySet()) {
            if (entry.getKey() == null) continue;
            Map<String, V> inner = entry.getValue();
            if (inner == null || inner.isEmpty()) {
                outer.put(entry.getKey(), Map.of());
            } else {
                outer.put(entry.getKey(), Collections.unmodifiableMap(new HashMap<>(inner)));
            }
        }
        return Collections.unmodifiableMap(outer);
    }

    public GameConfig getConfig() { return config; }
    public Map<String, Map<String, String>> getHardStrategy() { return hardStrategy; }
    public Map<String, Map<String, String>> getSoftStrategy() { return softStrategy; }
    public Map<String, Map<String, String>> getSplitStrategy() { return splitStrategy; }
    public Map<String, Map<String, Boolean>> getSurrenderStrategy() { return surrenderStrategy; }

    /**
     * Returns the immutable list of effective {@link DeviationRule}s active for this loader's
     * {@link GameConfig} after applying {@code S17/H17}, cover, surrender, and double-restriction overlays.
     */
    public List<DeviationRule> getActiveDeviations() {
        return activeDeviations;
    }

    private static byte encodeAction(String move) {
        if (move == null) return ACTION_NONE;
        return switch (move) {
            case "H" -> ACTION_HIT;
            case "S" -> ACTION_STAND;
            case "D" -> ACTION_DOUBLE;
            default -> "split".equalsIgnoreCase(move) ? ACTION_SPLIT : ACTION_UNKNOWN;
        };
    }

    private static byte encodeDeviationAction(DeviationAction action) {
        return switch (action) {
            case HIT -> ACTION_HIT;
            case STAND -> ACTION_STAND;
            case DOUBLE -> ACTION_DOUBLE;
            case SPLIT -> ACTION_SPLIT;
            case DONT_SPLIT -> ACTION_DONT_SPLIT;
            default -> ACTION_NONE;
        };
    }

    public static String decodeAction(byte action) {
        return switch (action) {
            case ACTION_HIT -> "H";
            case ACTION_STAND -> "S";
            case ACTION_DOUBLE -> "D";
            case ACTION_SPLIT -> "split";
            default -> null;
        };
    }

    private static FastTables buildFastTables(
            Map<String, Map<String, String>> hardStrategy,
            Map<String, Map<String, String>> softStrategy,
            Map<String, Map<String, String>> splitStrategy,
            Map<String, Map<String, Boolean>> surrenderStrategy,
            List<DeviationRule> activeDeviations
    ) {
        FastTables t = new FastTables(activeDeviations);

        for (int u = 1; u <= 10; u++) {
            String upKey = String.valueOf(u);

            Map<String, String> hMap = hardStrategy.get(upKey);
            if (hMap != null) {
                for (int score = 0; score <= 21; score++) {
                    t.hardTable[u][score] = encodeAction(hMap.get(String.valueOf(score)));
                }
            }

            Map<String, String> sMap = softStrategy.get(upKey);
            if (sMap != null) {
                for (int nonAce = 0; nonAce <= 9; nonAce++) {
                    t.softTable[u][nonAce] = encodeAction(sMap.get(String.valueOf(nonAce)));
                }
            }

            Map<String, String> spMap = splitStrategy.get(upKey);
            if (spMap != null) {
                for (int rank = 1; rank <= 10; rank++) {
                    t.splitTable[u][rank] = encodeAction(spMap.get(String.valueOf(rank)));
                }
            }

            Map<String, Boolean> surrMap = surrenderStrategy.get(upKey);
            if (surrMap != null) {
                for (int score = 0; score <= 21; score++) {
                    Boolean v = surrMap.get(String.valueOf(score));
                    t.surrenderTable[u][score] = (v != null && v);
                }
            }
        }

        if (t.hasDeviations) {
            int slots = t.maxTcBound - t.minTcBound + 1;
            for (int slot = 0; slot < slots; slot++) {
                int tc = t.minTcBound + slot;
                for (DeviationRule dev : activeDeviations) {
                    if (!dev.matchesCount(tc)) {
                        continue;
                    }
                    switch (dev.category()) {
                        case HARD -> t.hardDevTable[slot][dev.dealerUpcard()][dev.playerKey()] =
                                encodeDeviationAction(dev.action());
                        case SOFT -> t.softDevTable[slot][dev.dealerUpcard()][dev.playerKey()] =
                                encodeDeviationAction(dev.action());
                        case PAIR -> t.pairDevTable[slot][dev.dealerUpcard()][dev.playerKey()] =
                                encodeDeviationAction(dev.action());
                        case SURRENDER -> t.surrenderDevTable[slot][dev.dealerUpcard()][dev.playerKey()] =
                                (dev.action() == DeviationAction.SURRENDER)
                                        ? SURR_DEV_SURRENDER
                                        : SURR_DEV_DONT_SURRENDER;
                        case INSURANCE -> t.insuranceTable[slot] = (dev.action() == DeviationAction.INSURE);
                    }
                }
            }
        }

        return t;
    }

    public byte lookupHardFast(int dealerUpcard, int hardScore) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || hardScore < 0 || hardScore > 21) return ACTION_NONE;
        return fastTables.hardTable[dealerUpcard][hardScore];
    }

    public byte lookupSoftFast(int dealerUpcard, int nonAceTotal) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || nonAceTotal < 0 || nonAceTotal > 9) return ACTION_NONE;
        return fastTables.softTable[dealerUpcard][nonAceTotal];
    }

    public boolean shouldSplitFast(int dealerUpcard, int pairRank) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || pairRank < 1 || pairRank > 10) return false;
        return fastTables.splitTable[dealerUpcard][pairRank] == ACTION_SPLIT;
    }

    public boolean shouldSurrenderFast(int dealerUpcard, int hardScore) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || hardScore < 0 || hardScore > 21) return false;
        return fastTables.surrenderTable[dealerUpcard][hardScore];
    }

    public byte lookupHardDeviationFast(int dealerUpcard, int hardScore, int trueCount) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || hardScore < 0 || hardScore > 21) return ACTION_NONE;
        if (!fastTables.hasDeviations) return ACTION_NONE;
        return fastTables.hardDevTable[fastTables.tcSlot(trueCount)][dealerUpcard][hardScore];
    }

    public byte lookupSoftDeviationFast(int dealerUpcard, int nonAceTotal, int trueCount) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || nonAceTotal < 0 || nonAceTotal > 9) return ACTION_NONE;
        if (!fastTables.hasDeviations) return ACTION_NONE;
        return fastTables.softDevTable[fastTables.tcSlot(trueCount)][dealerUpcard][nonAceTotal];
    }

    public byte lookupPairDeviationFast(int dealerUpcard, int pairRank, int trueCount) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || pairRank < 1 || pairRank > 10) return ACTION_NONE;
        if (!fastTables.hasDeviations) return ACTION_NONE;
        return fastTables.pairDevTable[fastTables.tcSlot(trueCount)][dealerUpcard][pairRank];
    }

    public byte lookupSurrenderDeviationFast(int dealerUpcard, int hardScore, int trueCount) {
        if (dealerUpcard < 1 || dealerUpcard > 10 || hardScore < 0 || hardScore > 21) return SURR_DEV_NONE;
        if (!fastTables.hasDeviations) return SURR_DEV_NONE;
        return fastTables.surrenderDevTable[fastTables.tcSlot(trueCount)][dealerUpcard][hardScore];
    }

    public boolean shouldTakeInsuranceFast(int trueCount) {
        if (!fastTables.hasDeviations) return false;
        return fastTables.insuranceTable[fastTables.tcSlot(trueCount)];
    }
}
