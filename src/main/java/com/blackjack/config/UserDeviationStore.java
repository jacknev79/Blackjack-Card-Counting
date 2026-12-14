package com.blackjack.config;

import com.blackjack.config.DeviationParser.Directive;
import com.blackjack.config.DeviationRule.HandCategory;
import com.blackjack.config.DeviationRule.RuleScope;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Manages persistent user-added Blackjack deviations in a dedicated external file
 * (separate from the read-only built-in standard classpath presets under {@code /deviations/*.deviations}).
 * <p>
 * Users can add/override deviations, list saved user deviations, remove individual targets,
 * or clear all user-added deviations without modifying any standard deviations.
 */
public final class UserDeviationStore {

    /** Optional JVM system property overriding the default user deviations file location (used for hermetic tests). */
    public static final String DEFAULT_FILE_PROPERTY = "blackjack.userDeviationsFile";

    private static final String HEADER = String.join("\n",
            "# ==============================================================================",
            "# User-Added Blackjack Deviations",
            "# Stored separately from built-in standard deviations.",
            "# Rules in this file automatically override clashing standard deviations.",
            "# Clear anytime via: blackjack deviations clear (or --clear-user-deviations)",
            "# ==============================================================================",
            ""
    );

    private final Path storagePath;

    /**
     * Creates a store backed by the given {@code storagePath}.
     *
     * @param storagePath non-null filesystem path for user-added deviations
     */
    public UserDeviationStore(Path storagePath) {
        this.storagePath = Objects.requireNonNull(storagePath, "storagePath must not be null")
                .toAbsolutePath()
                .normalize();
    }

    /**
     * Creates a store backed by {@link #defaultPath()} ({@code ~/.blackjack/user-deviations.deviations}
     * unless overridden via {@link #DEFAULT_FILE_PROPERTY}).
     */
    public static UserDeviationStore atDefaultPath() {
        return new UserDeviationStore(defaultPath());
    }

    /**
     * Resolves the default filesystem path for persistent user-added deviations.
     */
    public static Path defaultPath() {
        String prop = System.getProperty(DEFAULT_FILE_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop.trim()).toAbsolutePath().normalize();
        }
        String userHome = System.getProperty("user.home", ".");
        return Path.of(userHome, ".blackjack", "user-deviations.deviations").toAbsolutePath().normalize();
    }

    /**
     * Returns the filesystem path backing this user deviation store.
     */
    public Path getStoragePath() {
        return storagePath;
    }

    /**
     * Returns {@code true} if the user deviations file currently exists on disk.
     */
    public boolean exists() {
        return Files.isRegularFile(storagePath);
    }

    /**
     * Loads all saved user directives from {@link #getStoragePath()}, or returns an empty list
     * if the user has not saved any custom deviations (or has cleared them).
     */
    public List<Directive> loadDirectives() {
        if (!Files.exists(storagePath)) {
            return List.of();
        }
        if (!Files.isRegularFile(storagePath)) {
            throw new IllegalArgumentException("User deviations path is not a regular file: " + storagePath);
        }
        try (InputStream is = Files.newInputStream(storagePath)) {
            return List.copyOf(DeviationParser.parseStream(is, storagePath.toString()));
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "Failed to read user deviations file '" + storagePath + "': " + e.getMessage(), e);
        }
    }

    /**
     * Returns canonical string representations of all currently stored user directives.
     */
    public List<String> listCanonicalEntries() {
        List<Directive> current = loadDirectives();
        if (current.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>(current.size());
        for (Directive d : current) {
            lines.add(formatDirective(d));
        }
        return List.copyOf(lines);
    }

    /**
     * Validates and persists one or more user deviation rule specifications into the separate
     * user deviations file, replacing any clashing user entries previously stored for the same hand/upcard.
     *
     * @param specs non-empty list of rule strings (e.g. {@code "16v8:7+:S"}, {@code "16v10>=2:S"}, {@code "12v4:OFF"})
     * @return updated canonical list of all saved user directives
     */
    public List<String> addSpecs(List<String> specs) {
        if (specs == null || specs.isEmpty()) {
            throw new IllegalArgumentException("At least one deviation rule must be provided");
        }
        List<Directive> incoming = new ArrayList<>();
        for (String spec : specs) {
            incoming.addAll(DeviationParser.parseInlineSpec(spec));
        }

        List<Directive> merged = new ArrayList<>(loadDirectives());
        for (Directive next : incoming) {
            merged = applyAndDeduplicate(merged, next);
        }
        writeDirectives(merged);

        List<String> formatted = new ArrayList<>(merged.size());
        for (Directive d : merged) {
            formatted.add(formatDirective(d));
        }
        return List.copyOf(formatted);
    }

    /**
     * Deletes individual user-added entries matching {@code targetSpecs} (e.g. {@code "16v8"}, {@code "16v10"},
     * {@code "A,8v4"}, {@code "INS"}) from the user deviations file so those hands revert to standard deviations.
     * Does not touch any standard deviation files.
     *
     * @param targetSpecs hand-vs-upcard targets (with or without {@code :OFF})
     * @return number of stored user entries removed
     */
    public int removeTargets(List<String> targetSpecs) {
        if (targetSpecs == null || targetSpecs.isEmpty()) {
            throw new IllegalArgumentException("At least one target matchup (e.g. '16v10' or 'INS') must be provided");
        }
        List<Directive.RemoveRule> targets = new ArrayList<>(targetSpecs.size());
        for (String raw : targetSpecs) {
            if (raw == null || raw.isBlank()) {
                throw new IllegalArgumentException("Target matchup must not be empty");
            }
            String trimmed = raw.trim();
            String normalized = trimmed.contains(":") ? trimmed : (trimmed + ":OFF");
            Directive parsed = DeviationParser.parseSingleDirective(normalized);
            if (!(parsed instanceof Directive.RemoveRule rem)) {
                throw new IllegalArgumentException(
                        "Expected a hand matchup to remove (e.g. '16v10', 'A,8v4', '10,10v6', or 'INS'), got: '" + raw + "'");
            }
            targets.add(rem);
        }

        List<Directive> existing = loadDirectives();
        if (existing.isEmpty()) {
            return 0;
        }

        int before = existing.size();
        List<Directive> current = new ArrayList<>(existing);
        for (Directive.RemoveRule target : targets) {
            current = dropMatchingFromUserFile(current, target);
        }
        int removedCount = Math.max(0, before - current.size());
        if (current.isEmpty()) {
            clear();
        } else if (removedCount > 0 || current.size() != before) {
            writeDirectives(current);
        }
        return removedCount;
    }

    /**
     * Clears all user-added deviations by removing the separate user deviations file,
     * leaving all built-in standard deviations completely untouched.
     *
     * @return {@code true} if a user deviations file existed and was cleared; {@code false} if already clear
     */
    public boolean clear() {
        try {
            return Files.deleteIfExists(storagePath);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to clear user deviations file '" + storagePath + "': " + e.getMessage(), e);
        }
    }

    private void writeDirectives(List<Directive> directives) {
        if (directives.isEmpty()) {
            clear();
            return;
        }
        StringBuilder sb = new StringBuilder(HEADER);
        for (Directive d : directives) {
            sb.append(formatDirective(d)).append('\n');
        }
        try {
            Path parent = storagePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(storagePath, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to write user deviations file '" + storagePath + "': " + e.getMessage(), e);
        }
    }

    private static List<Directive> applyAndDeduplicate(List<Directive> current, Directive incoming) {
        Set<HandCategory> incomingCats;
        int incomingPlayer;
        int incomingUpcard;
        RuleScope incomingScope;

        if (incoming instanceof Directive.AddRule add) {
            DeviationRule r = add.rule();
            incomingCats = Set.of(r.category());
            incomingPlayer = r.playerKey();
            incomingUpcard = r.dealerUpcard();
            incomingScope = r.ruleScope();
        } else if (incoming instanceof Directive.RemoveRule rem) {
            incomingCats = rem.categories();
            incomingPlayer = rem.playerKey();
            incomingUpcard = rem.dealerUpcard();
            incomingScope = rem.ruleScope();
        } else {
            throw new IllegalStateException("Unexpected directive: " + incoming);
        }

        List<Directive> next = new ArrayList<>(current.size() + 1);
        for (Directive existing : current) {
            if (!clashesOnTarget(existing, incomingCats, incomingPlayer, incomingUpcard)) {
                next.add(existing);
                continue;
            }
            RuleScope existingScope = scopeOf(existing);
            if (incomingScope == RuleScope.ANY || incomingScope == existingScope) {
                // Incoming directive completely supersedes existing directive
                continue;
            }
            if (existingScope == RuleScope.ANY) {
                // Incoming is S17_ONLY or H17_ONLY: retain the complementary scope of the existing ANY entry
                RuleScope remainingScope = (incomingScope == RuleScope.S17_ONLY) ? RuleScope.H17_ONLY : RuleScope.S17_ONLY;
                next.add(rescope(existing, remainingScope));
            } else {
                // Orthogonal scopes (S17_ONLY vs H17_ONLY) -> keep both
                next.add(existing);
            }
        }
        next.add(incoming);
        return next;
    }

    private static List<Directive> dropMatchingFromUserFile(List<Directive> current, Directive.RemoveRule target) {
        List<Directive> next = new ArrayList<>(current.size());
        for (Directive existing : current) {
            if (!clashesOnTarget(existing, target.categories(), target.playerKey(), target.dealerUpcard())) {
                next.add(existing);
                continue;
            }
            RuleScope targetScope = target.ruleScope();
            RuleScope existingScope = scopeOf(existing);
            if (targetScope == RuleScope.ANY || targetScope == existingScope) {
                continue;
            }
            if (existingScope == RuleScope.ANY) {
                RuleScope remainingScope = (targetScope == RuleScope.S17_ONLY) ? RuleScope.H17_ONLY : RuleScope.S17_ONLY;
                next.add(rescope(existing, remainingScope));
            } else {
                next.add(existing);
            }
        }
        return next;
    }

    private static boolean clashesOnTarget(Directive existing, Set<HandCategory> cats, int playerKey, int upcard) {
        if (existing instanceof Directive.AddRule add) {
            DeviationRule r = add.rule();
            return cats.contains(r.category()) && r.playerKey() == playerKey && r.dealerUpcard() == upcard;
        } else if (existing instanceof Directive.RemoveRule rem) {
            if (rem.playerKey() != playerKey || rem.dealerUpcard() != upcard) {
                return false;
            }
            for (HandCategory c : rem.categories()) {
                if (cats.contains(c)) {
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    private static RuleScope scopeOf(Directive d) {
        return switch (d) {
            case Directive.AddRule add -> add.rule().ruleScope();
            case Directive.RemoveRule rem -> rem.ruleScope();
        };
    }

    private static Directive rescope(Directive d, RuleScope newScope) {
        return switch (d) {
            case Directive.AddRule add -> {
                DeviationRule r = add.rule();
                yield new Directive.AddRule(new DeviationRule(
                        r.category(), r.playerKey(), r.dealerUpcard(),
                        r.comparison(), r.threshold(), r.action(), newScope));
            }
            case Directive.RemoveRule rem -> new Directive.RemoveRule(
                    rem.categories(), rem.playerKey(), rem.dealerUpcard(), newScope);
        };
    }

    public static String formatDirective(Directive directive) {
        return switch (directive) {
            case Directive.AddRule add -> add.rule().toCanonicalString();
            case Directive.RemoveRule rem -> {
                String scopeSuffix = switch (rem.ruleScope()) {
                    case ANY -> "";
                    case S17_ONLY -> " [S17]";
                    case H17_ONLY -> " [H17]";
                };
                Set<HandCategory> cats = rem.categories();
                if (cats.contains(HandCategory.INSURANCE)) {
                    yield "INS:OFF" + scopeSuffix;
                }
                String upStr = rem.dealerUpcard() == 1 ? "A" : String.valueOf(rem.dealerUpcard());
                String handStr;
                if (cats.contains(HandCategory.SOFT)) {
                    handStr = "A," + rem.playerKey();
                } else if (cats.contains(HandCategory.PAIR)) {
                    String r = rem.playerKey() == 1 ? "A" : String.valueOf(rem.playerKey());
                    handStr = r + "," + r;
                } else if (cats.size() == 1 && cats.contains(HandCategory.HARD)) {
                    handStr = "H" + rem.playerKey();
                } else if (cats.size() == 1 && cats.contains(HandCategory.SURRENDER)) {
                    handStr = "SURR:" + rem.playerKey();
                } else {
                    handStr = String.valueOf(rem.playerKey());
                }
                yield handStr + "v" + upStr + ":OFF" + scopeSuffix;
            }
        };
    }
}
