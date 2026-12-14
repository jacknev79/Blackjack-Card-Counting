package com.blackjack.config;

import com.blackjack.config.DeviationParser.Directive;
import com.blackjack.config.DeviationRule.DeviationAction;
import com.blackjack.config.DeviationRule.HandCategory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable, layered collection of True Count / Running Count {@link DeviationRule}s.
 * <p>
 * Supports loading named classpath preset files under {@code /deviations/<name>.deviations}
 * (such as {@code illustrious18} and {@code fab4}), layering custom user {@code --deviations-file}
 * files, and applying inline {@code --deviation}/{@code --dev} rule additions, overrides, or {@code :OFF} removals.
 */
public final class DeviationSet {

    /** Empty deviation set representing pure Basic Strategy play ({@code --no-deviations} / {@code --deviations none}). */
    public static final DeviationSet NONE = new DeviationSet(List.of(), "none");

    private static final String DEFAULT_PRESET_NAME = "illustrious18";
    private static volatile DeviationSet cachedDefault;

    private record RuleSlotKey(
            HandCategory category,
            int playerKey,
            int dealerUpcard
    ) {}

    private final List<Directive> directives;
    private final List<DeviationRule> s17Rules;
    private final List<DeviationRule> h17Rules;
    private final String description;

    private DeviationSet(List<Directive> directives, String description) {
        this.directives = List.copyOf(directives);
        this.s17Rules = List.copyOf(resolveDirectives(this.directives, false));
        this.h17Rules = List.copyOf(resolveDirectives(this.directives, true));
        this.description = (description == null || description.isBlank()) ? "custom" : description;
    }

    /**
     * Returns the default built-in {@code illustrious18} deviation set loaded from classpath resources.
     */
    public static DeviationSet defaultSet() {
        DeviationSet snapshot = cachedDefault;
        if (snapshot == null) {
            synchronized (DeviationSet.class) {
                snapshot = cachedDefault;
                if (snapshot == null) {
                    snapshot = fromPresets(DEFAULT_PRESET_NAME);
                    cachedDefault = snapshot;
                }
            }
        }
        return snapshot;
    }

    /**
     * Creates a {@link DeviationSet} directly from explicit {@link DeviationRule}s.
     */
    public static DeviationSet ofRules(List<DeviationRule> rules, String description) {
        if (rules == null || rules.isEmpty()) {
            return new DeviationSet(List.of(), description != null ? description : "none");
        }
        List<Directive> dirs = new ArrayList<>(rules.size());
        for (DeviationRule r : rules) {
            if (r == null) {
                throw new IllegalArgumentException("DeviationRule element must not be null");
            }
            dirs.add(new Directive.AddRule(r));
        }
        return new DeviationSet(dirs, description);
    }

    /**
     * Loads and merges one or more comma-separated built-in classpath preset names
     * (e.g. {@code "i18"}, {@code "i18,fab4"}, {@code "none"}, or any custom {@code /deviations/<name>.deviations}).
     *
     * @param presetSpec comma-separated preset names
     * @return merged immutable {@link DeviationSet}
     * @throws IllegalArgumentException if {@code presetSpec} is null, empty, or names an unknown preset
     */
    public static DeviationSet fromPresets(String presetSpec) {
        if (presetSpec == null || presetSpec.isBlank()) {
            throw new IllegalArgumentException("--deviations preset specification must not be empty");
        }
        String[] tokens = presetSpec.split(",");
        List<Directive> merged = new ArrayList<>();
        List<String> loadedNames = new ArrayList<>();

        for (String rawToken : tokens) {
            String token = rawToken.trim().toLowerCase(Locale.ROOT);
            if (token.isEmpty()) {
                throw new IllegalArgumentException("Empty preset name in --deviations: '" + presetSpec + "'");
            }
            if (token.equals("none") || token.equals("off")) {
                merged.clear();
                loadedNames.clear();
                continue;
            }
            String canonicalName = normalizePresetAlias(token);
            String resourcePath = "/deviations/" + canonicalName + ".deviations";
            try (InputStream is = DeviationSet.class.getResourceAsStream(resourcePath)) {
                if (is == null) {
                    throw new IllegalArgumentException(
                            "Unknown deviation preset '" + rawToken.trim()
                                    + "' (expected 'none', 'i18'/'illustrious18', 'fab4', or classpath resource "
                                    + resourcePath + ")");
                }
                merged.addAll(DeviationParser.parseStream(is, "classpath:" + resourcePath));
                loadedNames.add(canonicalName);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to read classpath deviation preset: " + resourcePath, e);
            }
        }

        if (loadedNames.isEmpty() && merged.isEmpty()) {
            return NONE;
        }
        return new DeviationSet(merged, String.join("+", loadedNames));
    }

    private static String normalizePresetAlias(String token) {
        return switch (token) {
            case "i18", "illustrious18", "illustrious-18", "default" -> "illustrious18";
            case "fab4", "fabulous4", "fabulous-4" -> "fab4";
            default -> {
                for (int i = 0; i < token.length(); i++) {
                    char c = token.charAt(i);
                    if (!Character.isLetterOrDigit(c) && c != '_' && c != '-') {
                        throw new IllegalArgumentException("Invalid deviation preset name: '" + token + "'");
                    }
                }
                yield token;
            }
        };
    }

    /**
     * Layers rules and directives from an external {@code .deviations} file on top of this set.
     *
     * @param filePath path to user deviation file
     * @return new immutable {@link DeviationSet} incorporating the file's directives
     * @throws IllegalArgumentException if {@code filePath} does not exist, cannot be read, or contains invalid rules
     */
    public DeviationSet withFile(Path filePath) {
        if (filePath == null) {
            throw new IllegalArgumentException("Deviations file path must not be null");
        }
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            throw new IllegalArgumentException("Deviations file does not exist: " + filePath);
        }
        List<Directive> fileDirectives;
        try (InputStream is = Files.newInputStream(filePath)) {
            fileDirectives = DeviationParser.parseStream(is, filePath.toString());
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read deviations file '" + filePath + "': " + e.getMessage(), e);
        }
        List<Directive> combined = new ArrayList<>(this.directives.size() + fileDirectives.size());
        combined.addAll(this.directives);
        combined.addAll(fileDirectives);
        String fileName = filePath.getFileName() != null ? filePath.getFileName().toString() : filePath.toString();
        String nextDesc = "none".equals(this.description) ? "file:" + fileName : this.description + "+file:" + fileName;
        return new DeviationSet(combined, nextDesc);
    }

    /**
     * Layers persistent user-added deviations from {@code store} on top of this (standard) set.
     * Where any clash occurs between standard deviations and user deviations on the same
     * {@code (category, playerKey, dealerUpcard)}, the user deviation replaces the standard deviation.
     *
     * @param store user deviation store (must not be {@code null})
     * @return new immutable {@link DeviationSet} with user deviations layered on top, or {@code this} if the store is empty
     */
    public DeviationSet withUserStore(UserDeviationStore store) {
        Objects.requireNonNull(store, "UserDeviationStore must not be null");
        List<Directive> userDirectives = store.loadDirectives();
        if (userDirectives.isEmpty()) {
            return this;
        }
        List<Directive> combined = new ArrayList<>(this.directives.size() + userDirectives.size());
        combined.addAll(this.directives);
        combined.addAll(userDirectives);
        String suffix = "user(" + userDirectives.size() + ")";
        String nextDesc = "none".equals(this.description) ? suffix : this.description + "+" + suffix;
        return new DeviationSet(combined, nextDesc);
    }

    /**
     * Layers inline CLI rule specifications (additions, threshold overrides, or {@code :OFF} removals)
     * on top of this set.
     *
     * @param inlineSpecs list of CLI {@code --deviation}/{@code --dev} strings
     * @return new immutable {@link DeviationSet}
     */
    public DeviationSet withInlineSpecs(List<String> inlineSpecs) {
        if (inlineSpecs == null || inlineSpecs.isEmpty()) {
            return this;
        }
        List<Directive> added = new ArrayList<>();
        for (String spec : inlineSpecs) {
            added.addAll(DeviationParser.parseInlineSpec(spec));
        }
        List<Directive> combined = new ArrayList<>(this.directives.size() + added.size());
        combined.addAll(this.directives);
        combined.addAll(added);
        String suffix = "cli(" + added.size() + ")";
        String nextDesc = "none".equals(this.description) ? suffix : this.description + "+" + suffix;
        return new DeviationSet(combined, nextDesc);
    }

    /**
     * Returns the resolved, deduplicated rules active for the given dealer Soft-17 configuration,
     * preserving precedence order (earlier presets/files followed by later CLI overrides).
     *
     * @param hitSoft17 {@code true} for H17 tables, {@code false} for S17 tables
     * @return immutable ordered list of active {@link DeviationRule}s
     */
    public List<DeviationRule> rulesFor(boolean hitSoft17) {
        return hitSoft17 ? h17Rules : s17Rules;
    }

    /**
     * Returns {@code true} if no rules are active for {@code hitSoft17}.
     */
    public boolean isEmptyFor(boolean hitSoft17) {
        return rulesFor(hitSoft17).isEmpty();
    }

    /**
     * Evaluates whether Insurance should be purchased at {@code trueCount} under {@code hitSoft17}
     * according to the active {@link HandCategory#INSURANCE} rules in this set.
     */
    public boolean shouldTakeInsurance(boolean hitSoft17, int trueCount) {
        boolean take = false;
        for (DeviationRule rule : rulesFor(hitSoft17)) {
            if (rule.category() == HandCategory.INSURANCE && rule.matchesCount(trueCount)) {
                take = (rule.action() == DeviationAction.INSURE);
            }
        }
        return take;
    }

    /**
     * Human-readable summary of the active deviation sources and rule count (for CLI banners).
     */
    public String describe(boolean hitSoft17) {
        List<DeviationRule> active = rulesFor(hitSoft17);
        if (active.isEmpty()) {
            return "none (0 rules)";
        }
        return description + " (" + active.size() + (active.size() == 1 ? " rule)" : " rules)");
    }

    public String description() {
        return description;
    }

    private static List<DeviationRule> resolveDirectives(List<Directive> directives, boolean hitSoft17) {
        LinkedHashMap<RuleSlotKey, DeviationRule> resolved = new LinkedHashMap<>();
        for (Directive directive : directives) {
            if (directive instanceof Directive.AddRule add) {
                DeviationRule rule = add.rule();
                if (!rule.ruleScope().appliesTo(hitSoft17)) {
                    continue;
                }
                RuleSlotKey key = new RuleSlotKey(
                        rule.category(),
                        rule.playerKey(),
                        rule.dealerUpcard()
                );
                // Re-insert so user/CLI override replaces any clashing standard deviation on (category, hand, upcard)
                resolved.remove(key);
                resolved.put(key, rule);
            } else if (directive instanceof Directive.RemoveRule rem) {
                if (!rem.ruleScope().appliesTo(hitSoft17)) {
                    continue;
                }
                resolved.keySet().removeIf(k ->
                        rem.categories().contains(k.category())
                                && k.playerKey() == rem.playerKey()
                                && k.dealerUpcard() == rem.dealerUpcard());
            }
        }
        return List.copyOf(resolved.values());
    }
}
