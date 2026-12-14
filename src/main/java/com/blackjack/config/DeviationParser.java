package com.blackjack.config;

import com.blackjack.config.DeviationRule.Comparison;
import com.blackjack.config.DeviationRule.DeviationAction;
import com.blackjack.config.DeviationRule.HandCategory;
import com.blackjack.config.DeviationRule.RuleScope;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parser for the unified Blackjack deviation DSL shared across classpath {@code .deviations}
 * preset resources, user {@code --deviations-file} files, and inline {@code --deviation}/{@code --dev} CLI flags.
 * <p>
 * Supports both comparison-operator notation (e.g. {@code 16v10>=0:S}, {@code 12v4<0:H}, {@code INS>=3})
 * and shell-safe colon notation (e.g. {@code 16v10:0+:S}, {@code 12v4:-1-:H}, {@code INS:3+}),
 * optional {@code [S17]}/{@code [H17]} or {@code @S17}/{@code @H17} scopes, and {@code :OFF} removal directives.
 */
public final class DeviationParser {

    /**
     * Parsed deviation directive: either an active {@link AddRule} or a {@link RemoveRule} ({@code :OFF}).
     */
    public sealed interface Directive permits Directive.AddRule, Directive.RemoveRule {
        record AddRule(DeviationRule rule) implements Directive {}

        record RemoveRule(
                Set<HandCategory> categories,
                int playerKey,
                int dealerUpcard,
                RuleScope ruleScope
        ) implements Directive {
            public RemoveRule {
                categories = Set.copyOf(categories);
                if (ruleScope == null) {
                    ruleScope = RuleScope.ANY;
                }
            }
        }
    }

    private record ScopedText(String body, RuleScope scope) {}
    private record ParsedCondition(String matchup, Comparison comparison, int threshold) {}
    private record ParsedMatchup(HandKind handKind, int playerKey, int dealerUpcard, String rawHand) {}

    private enum HandKind {
        HARD_OR_SURRENDER,
        HARD_EXPLICIT,
        SURRENDER_EXPLICIT,
        SOFT,
        PAIR
    }

    private DeviationParser() {}

    /**
     * Parses a single non-empty CLI or file rule specification into one or more {@link Directive}s.
     * Multiple semicolon-separated specifications in a single CLI token (e.g. {@code "16v10:0+:S;12v4:-1-:H"})
     * are supported.
     *
     * @param spec raw rule specification string
     * @return non-empty list of parsed directives
     * @throws IllegalArgumentException if {@code spec} is null, blank, or syntactically invalid
     */
    public static List<Directive> parseInlineSpec(String spec) {
        if (spec == null) {
            throw new IllegalArgumentException("Deviation rule must not be null");
        }
        String stripped = stripComment(spec).trim();
        if (stripped.isEmpty()) {
            throw new IllegalArgumentException("Deviation rule must not be empty");
        }
        String[] parts = stripped.split(";");
        List<Directive> directives = new ArrayList<>(parts.length);
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("Empty deviation entry in '" + spec + "'");
            }
            directives.add(parseSingleDirective(trimmed));
        }
        return directives;
    }

    /**
     * Parses a multi-line {@code .deviations} stream (ignoring blank lines and {@code #} comments).
     *
     * @param input      UTF-8 input stream
     * @param sourceName human-readable source path/name for line-numbered diagnostics
     * @return ordered list of parsed directives
     * @throws IOException              if reading {@code input} fails
     * @throws IllegalArgumentException if any line has invalid syntax
     */
    public static List<Directive> parseStream(InputStream input, String sourceName) throws IOException {
        if (input == null) {
            throw new IllegalArgumentException("Deviation stream must not be null for: " + sourceName);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            return parseReader(reader, sourceName);
        }
    }

    /**
     * Parses multi-line {@code .deviations} text content.
     */
    public static List<Directive> parseText(String content, String sourceName) {
        if (content == null) {
            throw new IllegalArgumentException("Deviation content must not be null for: " + sourceName);
        }
        try (BufferedReader reader = new BufferedReader(new StringReader(content))) {
            return parseReader(reader, sourceName);
        } catch (IOException e) {
            throw new IllegalStateException("Unexpected IOException reading in-memory string", e);
        }
    }

    private static List<Directive> parseReader(BufferedReader reader, String sourceName) throws IOException {
        List<Directive> directives = new ArrayList<>();
        String line;
        int lineNum = 0;
        while ((line = reader.readLine()) != null) {
            lineNum++;
            String clean = stripComment(line).trim();
            if (clean.isEmpty()) {
                continue;
            }
            try {
                directives.addAll(parseInlineSpec(clean));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Invalid deviation at " + sourceName + ":" + lineNum + " ('" + clean + "'): " + e.getMessage(), e);
            }
        }
        return directives;
    }

    public static Directive parseSingleDirective(String raw) {
        String clean = stripComment(raw).trim();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Deviation rule must not be empty");
        }

        ScopedText scoped = extractScope(clean);
        String body = scoped.body();
        RuleScope scope = scoped.scope();

        // 1. Check for removal directive (<target>:OFF | :NONE | :BASIC)
        int lastColon = body.lastIndexOf(':');
        if (lastColon > 0) {
            String trailingToken = body.substring(lastColon + 1).trim().toUpperCase(Locale.ROOT);
            if (trailingToken.equals("OFF") || trailingToken.equals("NONE") || trailingToken.equals("BASIC")) {
                String target = body.substring(0, lastColon).trim();
                return parseRemoval(target, scope, raw);
            }
        }

        // 2. Check for Insurance rule (INS>=3, INS:3+, INS>=3:INS, INS<3:NOINS, etc.)
        String upperBody = body.toUpperCase(Locale.ROOT);
        if (isInsurancePrefix(upperBody)) {
            return new Directive.AddRule(parseInsuranceRule(body, scope, raw));
        }

        // 3. Standard playing/surrender rule requires ":<action>" at the end
        if (lastColon <= 0 || lastColon == body.length() - 1) {
            throw new IllegalArgumentException(
                    "Expected '<hand>v<upcard><op><tc>:<action>' or '<hand>v<upcard>:<tc><+|->:<action>' in '" + raw + "'");
        }
        String leftCondition = body.substring(0, lastColon).trim();
        String actionToken = body.substring(lastColon + 1).trim();
        DeviationAction action = parseAction(actionToken, raw);

        ParsedCondition cond = parseCondition(leftCondition, false, raw);
        ParsedMatchup matchup = parseMatchup(cond.matchup(), raw);

        HandCategory category = resolveCategory(matchup, action, raw);
        DeviationRule rule = new DeviationRule(
                category,
                matchup.playerKey(),
                matchup.dealerUpcard(),
                cond.comparison(),
                cond.threshold(),
                action,
                scope
        );
        return new Directive.AddRule(rule);
    }

    private static boolean isInsurancePrefix(String upper) {
        if (upper.startsWith("INSURANCE")) {
            String rest = upper.substring("INSURANCE".length()).trim();
            return rest.startsWith(">") || rest.startsWith("<") || rest.startsWith(":");
        }
        if (upper.startsWith("INS")) {
            String rest = upper.substring("INS".length()).trim();
            return rest.startsWith(">") || rest.startsWith("<") || rest.startsWith(":");
        }
        return false;
    }

    private static DeviationRule parseInsuranceRule(String body, RuleScope scope, String raw) {
        DeviationAction action = DeviationAction.INSURE;
        String condPart = body;

        // Check if there is an explicit trailing action like ":INS" or ":NOINS"
        int lastColon = body.lastIndexOf(':');
        if (lastColon > 0) {
            String candidateAction = body.substring(lastColon + 1).trim().toUpperCase(Locale.ROOT);
            if (candidateAction.equals("INS") || candidateAction.equals("INSURE")
                    || candidateAction.equals("Y") || candidateAction.equals("TRUE")) {
                action = DeviationAction.INSURE;
                condPart = body.substring(0, lastColon).trim();
            } else if (candidateAction.equals("NOINS") || candidateAction.equals("DONT_INSURE")
                    || candidateAction.equals("NO_INS") || candidateAction.equals("N") || candidateAction.equals("FALSE")) {
                action = DeviationAction.DONT_INSURE;
                condPart = body.substring(0, lastColon).trim();
            }
        }

        ParsedCondition cond = parseCondition(condPart, true, raw);
        return new DeviationRule(HandCategory.INSURANCE, 0, 1, cond.comparison(), cond.threshold(), action, scope);
    }

    private static Directive.RemoveRule parseRemoval(String target, RuleScope scope, String raw) {
        String upper = target.toUpperCase(Locale.ROOT);
        if (upper.equals("INS") || upper.equals("INSURANCE")) {
            return new Directive.RemoveRule(EnumSet.of(HandCategory.INSURANCE), 0, 1, scope);
        }
        ParsedMatchup matchup = parseMatchup(target, raw);
        Set<HandCategory> cats = switch (matchup.handKind()) {
            case HARD_OR_SURRENDER -> EnumSet.of(HandCategory.HARD, HandCategory.SURRENDER);
            case HARD_EXPLICIT -> EnumSet.of(HandCategory.HARD);
            case SURRENDER_EXPLICIT -> EnumSet.of(HandCategory.SURRENDER);
            case SOFT -> EnumSet.of(HandCategory.SOFT);
            case PAIR -> EnumSet.of(HandCategory.PAIR);
        };
        return new Directive.RemoveRule(cats, matchup.playerKey(), matchup.dealerUpcard(), scope);
    }

    private static HandCategory resolveCategory(ParsedMatchup matchup, DeviationAction action, String raw) {
        if (action == DeviationAction.INSURE || action == DeviationAction.DONT_INSURE) {
            throw new IllegalArgumentException("Insurance action '" + action.token() + "' is only valid on INS rules in '" + raw + "'");
        }
        if (action == DeviationAction.SPLIT || action == DeviationAction.DONT_SPLIT) {
            if (matchup.handKind() != HandKind.PAIR) {
                throw new IllegalArgumentException(
                        "Split deviation requires an explicit pair hand such as '10,10' or 'TT' (got '" + matchup.rawHand() + "' in '" + raw + "')");
            }
            return HandCategory.PAIR;
        }
        if (action == DeviationAction.SURRENDER || action == DeviationAction.DONT_SURRENDER) {
            if (matchup.handKind() != HandKind.HARD_OR_SURRENDER && matchup.handKind() != HandKind.SURRENDER_EXPLICIT
                    && matchup.handKind() != HandKind.HARD_EXPLICIT) {
                throw new IllegalArgumentException(
                        "Surrender deviation requires a hard hand total 4..20 (got '" + matchup.rawHand() + "' in '" + raw + "')");
            }
            return HandCategory.SURRENDER;
        }

        // Playing action: HIT, STAND, DOUBLE
        return switch (matchup.handKind()) {
            case HARD_OR_SURRENDER, HARD_EXPLICIT -> HandCategory.HARD;
            case SOFT -> HandCategory.SOFT;
            case PAIR -> throw new IllegalArgumentException(
                    "Pair hand '" + matchup.rawHand() + "' requires SPLIT or NOSPLIT action (or use hard total '"
                            + (matchup.playerKey() == 1 ? 12 : matchup.playerKey() * 2) + "') in '" + raw + "'");
            case SURRENDER_EXPLICIT -> throw new IllegalArgumentException(
                    "SURR: hand prefix requires SURR or NOSURR action in '" + raw + "'");
        };
    }

    private static ParsedCondition parseCondition(String expr, boolean allowUnsignedInsuranceThreshold, String raw) {
        // 1. Check two-char operators >= and <=, then single-char > and <
        int geIdx = expr.indexOf(">=");
        int leIdx = expr.indexOf("<=");
        if (geIdx > 0) {
            String matchup = expr.substring(0, geIdx).trim();
            int threshold = parseSignedInt(expr.substring(geIdx + 2).trim(), raw);
            return new ParsedCondition(matchup, Comparison.AT_OR_ABOVE, threshold);
        }
        if (leIdx > 0) {
            String matchup = expr.substring(0, leIdx).trim();
            int threshold = parseSignedInt(expr.substring(leIdx + 2).trim(), raw);
            return new ParsedCondition(matchup, Comparison.AT_OR_BELOW, threshold);
        }
        int gtIdx = expr.indexOf('>');
        if (gtIdx > 0) {
            String matchup = expr.substring(0, gtIdx).trim();
            int threshold = parseSignedInt(expr.substring(gtIdx + 1).trim(), raw);
            return new ParsedCondition(matchup, Comparison.AT_OR_ABOVE, Math.addExact(threshold, 1));
        }
        int ltIdx = expr.indexOf('<');
        if (ltIdx > 0) {
            String matchup = expr.substring(0, ltIdx).trim();
            int threshold = parseSignedInt(expr.substring(ltIdx + 1).trim(), raw);
            return new ParsedCondition(matchup, Comparison.AT_OR_BELOW, Math.subtractExact(threshold, 1));
        }

        // 2. Shell-safe colon notation: "<matchup>:<tc>+" or "<matchup>:<tc>-"
        int colonIdx = expr.lastIndexOf(':');
        if (colonIdx > 0 && colonIdx < expr.length() - 1) {
            String matchup = expr.substring(0, colonIdx).trim();
            String tcToken = expr.substring(colonIdx + 1).trim();
            if (tcToken.endsWith("+") && tcToken.length() >= 2) {
                int threshold = parseSignedInt(tcToken.substring(0, tcToken.length() - 1).trim(), raw);
                return new ParsedCondition(matchup, Comparison.AT_OR_ABOVE, threshold);
            }
            if (tcToken.endsWith("-") && tcToken.length() >= 2) {
                int threshold = parseSignedInt(tcToken.substring(0, tcToken.length() - 1).trim(), raw);
                return new ParsedCondition(matchup, Comparison.AT_OR_BELOW, threshold);
            }
            if (allowUnsignedInsuranceThreshold) {
                int threshold = parseSignedInt(tcToken, raw);
                return new ParsedCondition(matchup, Comparison.AT_OR_ABOVE, threshold);
            }
            throw new IllegalArgumentException(
                    "Missing threshold direction in '" + tcToken + "' (append '+' for >= or '-' for <=, e.g. '0+' or '-1-', or use '>=' / '<=')");
        }

        throw new IllegalArgumentException(
                "Missing count threshold condition in '" + raw + "' (expected '>=<tc>', '<=<tc>', ':<tc>+', or ':<tc>-')");
    }

    private static ParsedMatchup parseMatchup(String matchupRaw, String fullRaw) {
        String text = matchupRaw.trim();
        boolean explicitSurrender = false;
        if (text.toUpperCase(Locale.ROOT).startsWith("SURR:")) {
            explicitSurrender = true;
            text = text.substring("SURR:".length()).trim();
        }

        // Split "<hand>v<upcard>" or "<hand>vs<upcard>" (case-insensitive; neither hand nor upcard contains 'V')
        String upper = text.toUpperCase(Locale.ROOT);
        int vIdx = upper.indexOf("VS");
        int sepLen = 2;
        if (vIdx <= 0) {
            vIdx = upper.indexOf('V');
            sepLen = 1;
        }
        if (vIdx <= 0 || vIdx + sepLen >= text.length()) {
            throw new IllegalArgumentException(
                    "Invalid hand-vs-upcard matchup '" + matchupRaw + "' in '" + fullRaw + "' (expected '<hand>v<upcard>', e.g. '16v10', 'A,8v6', '10,10v5')");
        }
        String rawHand = text.substring(0, vIdx).trim();
        String rawUpcard = text.substring(vIdx + sepLen).trim();
        int dealerUpcard = parseCardRank(rawUpcard, "dealer upcard", fullRaw);

        String handUpper = rawHand.toUpperCase(Locale.ROOT);
        if (explicitSurrender) {
            int score = parseHardScoreToken(handUpper, fullRaw);
            return new ParsedMatchup(HandKind.SURRENDER_EXPLICIT, score, dealerUpcard, rawHand);
        }

        // 1. Comma-separated pair or soft hand ("A,8", "10,10", "A,A")
        int commaIdx = handUpper.indexOf(',');
        if (commaIdx >= 0) {
            String c1 = handUpper.substring(0, commaIdx).trim();
            String c2 = handUpper.substring(commaIdx + 1).trim();
            if (c1.isEmpty() || c2.isEmpty() || c2.indexOf(',') >= 0) {
                throw new IllegalArgumentException("Invalid hand '" + rawHand + "' in '" + fullRaw + "'");
            }
            int r1 = parseCardRank(c1, "player card", fullRaw);
            int r2 = parseCardRank(c2, "player card", fullRaw);
            if (r1 == r2) {
                return new ParsedMatchup(HandKind.PAIR, r1, dealerUpcard, rawHand);
            }
            if (r1 == 1 && r2 >= 2 && r2 <= 9) {
                return new ParsedMatchup(HandKind.SOFT, r2, dealerUpcard, rawHand);
            }
            if (r2 == 1 && r1 >= 2 && r1 <= 9) {
                return new ParsedMatchup(HandKind.SOFT, r1, dealerUpcard, rawHand);
            }
            if ((r1 == 1 && r2 == 10) || (r1 == 10 && r2 == 1)) {
                throw new IllegalArgumentException("Natural Blackjack '" + rawHand + "' cannot have a deviation in '" + fullRaw + "'");
            }
            throw new IllegalArgumentException(
                    "Invalid two-card hand '" + rawHand + "' in '" + fullRaw + "' (use identical ranks like '8,8' for pairs, 'A,8' for soft hands, or total '16' for hard hands)");
        }

        // 2. Explicit Pair prefix: P2..P10, PA, PT
        if (handUpper.startsWith("P") && handUpper.length() >= 2) {
            int rank = parseCardRank(handUpper.substring(1), "pair rank", fullRaw);
            return new ParsedMatchup(HandKind.PAIR, rank, dealerUpcard, rawHand);
        }

        // 3. Explicit Soft prefix: S13..S20
        if (handUpper.startsWith("S") && handUpper.length() >= 2) {
            int softTotal;
            try {
                softTotal = Integer.parseInt(handUpper.substring(1));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid soft hand '" + rawHand + "' in '" + fullRaw + "' (expected S13..S20 or A,2..A,9)");
            }
            if (softTotal < 13 || softTotal > 20) {
                throw new IllegalArgumentException("Soft hand total in '" + rawHand + "' must be between S13 and S20 (or use AA for pair of Aces)");
            }
            return new ParsedMatchup(HandKind.SOFT, softTotal - 11, dealerUpcard, rawHand);
        }

        // 4. Explicit Hard prefix: H4..H21
        if (handUpper.startsWith("H") && handUpper.length() >= 2) {
            int score = parseHardScoreToken(handUpper.substring(1), fullRaw);
            return new ParsedMatchup(HandKind.HARD_EXPLICIT, score, dealerUpcard, rawHand);
        }

        // 5. Two-character soft shorthand: A2..A9, or pair shorthand: AA, TT, JJ, QQ, KK, 22..99
        if (handUpper.length() == 2) {
            char ch0 = handUpper.charAt(0);
            char ch1 = handUpper.charAt(1);
            if (ch0 == 'A' && ch1 >= '2' && ch1 <= '9') {
                return new ParsedMatchup(HandKind.SOFT, ch1 - '0', dealerUpcard, rawHand);
            }
            if (ch0 == ch1 && (ch0 == 'A' || ch0 == 'T' || ch0 == 'J' || ch0 == 'Q' || ch0 == 'K' || (ch0 >= '2' && ch0 <= '9'))) {
                int rank = parseCardRank(String.valueOf(ch0), "pair rank", fullRaw);
                return new ParsedMatchup(HandKind.PAIR, rank, dealerUpcard, rawHand);
            }
        }

        // 6. Plain integer hard/surrender total (4..21)
        int score = parseHardScoreToken(handUpper, fullRaw);
        return new ParsedMatchup(HandKind.HARD_OR_SURRENDER, score, dealerUpcard, rawHand);
    }

    private static int parseHardScoreToken(String token, String fullRaw) {
        String clean = token.startsWith("H") ? token.substring(1) : token;
        try {
            int score = Integer.parseInt(clean);
            if (score < 4 || score > 21) {
                throw new IllegalArgumentException(
                        "Hard player total must be in 4..21 (got " + score + " in '" + fullRaw + "')");
            }
            return score;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Unrecognized player hand '" + token + "' in '" + fullRaw + "'");
        }
    }

    private static int parseCardRank(String token, String role, String fullRaw) {
        return switch (token.trim().toUpperCase(Locale.ROOT)) {
            case "1", "A" -> 1;
            case "2" -> 2;
            case "3" -> 3;
            case "4" -> 4;
            case "5" -> 5;
            case "6" -> 6;
            case "7" -> 7;
            case "8" -> 8;
            case "9" -> 9;
            case "10", "T", "J", "Q", "K" -> 10;
            default -> throw new IllegalArgumentException(
                    "Invalid " + role + " '" + token + "' in '" + fullRaw + "' (expected A, 2-10, or T/J/Q/K)");
        };
    }

    private static DeviationAction parseAction(String token, String fullRaw) {
        return switch (token.trim().toUpperCase(Locale.ROOT)) {
            case "H", "HIT" -> DeviationAction.HIT;
            case "S", "STAND", "STICK" -> DeviationAction.STAND;
            case "D", "DOUBLE" -> DeviationAction.DOUBLE;
            case "SP", "SPLIT" -> DeviationAction.SPLIT;
            case "NOSPLIT", "NO_SPLIT", "DONT_SPLIT" -> DeviationAction.DONT_SPLIT;
            case "SURR", "SURRENDER" -> DeviationAction.SURRENDER;
            case "NOSURR", "NO_SURR", "NO_SURRENDER", "DONT_SURR", "DONT_SURRENDER" -> DeviationAction.DONT_SURRENDER;
            case "INS", "INSURE" -> DeviationAction.INSURE;
            case "NOINS", "NO_INS", "DONT_INSURE" -> DeviationAction.DONT_INSURE;
            default -> throw new IllegalArgumentException(
                    "Invalid deviation action '" + token + "' in '" + fullRaw
                            + "' (expected H, S, D, SPLIT, NOSPLIT, SURR, NOSURR, or OFF)");
        };
    }

    private static ScopedText extractScope(String clean) {
        // Support trailing "[S17]" / "[H17]" / "[ANY]" or "@S17" / "@H17" / "@ANY"
        if (clean.endsWith("]")) {
            int openIdx = clean.lastIndexOf('[');
            if (openIdx > 0) {
                String tag = clean.substring(openIdx + 1, clean.length() - 1).trim();
                RuleScope scope = parseScopeTag(tag, clean);
                return new ScopedText(clean.substring(0, openIdx).trim(), scope);
            }
        }
        int atIdx = clean.lastIndexOf('@');
        if (atIdx > 0 && atIdx > clean.lastIndexOf(':')) {
            String tag = clean.substring(atIdx + 1).trim();
            RuleScope scope = parseScopeTag(tag, clean);
            return new ScopedText(clean.substring(0, atIdx).trim(), scope);
        }
        return new ScopedText(clean, RuleScope.ANY);
    }

    private static RuleScope parseScopeTag(String tag, String fullRaw) {
        return switch (tag.toUpperCase(Locale.ROOT)) {
            case "ANY", "ALL" -> RuleScope.ANY;
            case "S17" -> RuleScope.S17_ONLY;
            case "H17" -> RuleScope.H17_ONLY;
            default -> throw new IllegalArgumentException(
                    "Invalid rule scope '" + tag + "' in '" + fullRaw + "' (expected S17, H17, or ANY)");
        };
    }

    private static int parseSignedInt(String token, String fullRaw) {
        if (token.isEmpty()) {
            throw new IllegalArgumentException("Empty integer threshold in '" + fullRaw + "'");
        }
        try {
            return Integer.parseInt(token);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer threshold '" + token + "' in '" + fullRaw + "'");
        }
    }

    private static String stripComment(String s) {
        int hash = s.indexOf('#');
        return hash >= 0 ? s.substring(0, hash) : s;
    }
}
