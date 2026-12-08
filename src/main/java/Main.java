/*
should create a non-counting bot that plays random moves? akin dummy bot for control.
then have estimated time to play each card, stop a game at e.g. 1hr
to get hourly rate?

flags left to do:
resplit, double after split, split aces
should add betspread? allow testing many different betspreads without changing
blackjack bot hardcoded values
can specify min, max, and step i.e. how much bet increases per TrueCount


should re-add user-player back into new branch. can then have card counting training sim created???
*/

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Command-line entry point for the Blackjack card-counting simulator.
 * Parses casino rules, shoe/shuffle options, bet spreads, anti-heat cover flags,
 * counting systems, Wonging thresholds, CSV/JSON exports, penetration sweeps,
 * interactive training mode, bankroll, and deterministic seeding.
 *
 * @param args command-line flags configuring table rules, bots, and simulation size
 */
public static void main(String[] args) {
    CliOptions options;
    try {
        options = parseCliOptions(args);
    } catch (IllegalArgumentException e) {
        System.err.println(e.getMessage());
        System.exit(1);
        return;
    }

    GameConfig config = options.config();
    BlackjackStrategyLoader.initialize(config);

    if (options.trainMode()) {
        new TrainerSession(config, new Scanner(System.in), System.out).run();
        return;
    }

    System.out.println("Starting Simulation of " + config.numGames() + " Games, with "
            + config.numPlayers() + " players, " + config.numDummy() + " dummy bots, and "
            + config.shoeSize() + " Decks per shoe");
    System.out.println(config.hitSoft17() ? "HitSoft17 is on" : "StandSoft17 is on");
    System.out.println(config.earlySurrender() ? "EarlySurrender is on" : "EarlySurrender is off");
    System.out.println(config.lateSurrender() ? "Late Surrender is on" : "Late Surrender is off");
    System.out.println("Blackjack Payout: " + config.blackjackPayout().label()
            + " | Double On: " + config.doubleRule().cliValue()
            + " | DAS: " + (config.doubleAfterSplit() ? "on" : "off")
            + " | Max Splits: " + (config.maxSplits() == 0 ? "unlimited" : config.maxSplits())
            + " | RSA: " + (config.resplitAces() ? "on" : "off")
            + " | Hit Split Aces: " + (config.hitSplitAces() ? "on" : "off")
            + " | Strict Rank Split: " + (config.strictRankSplit() ? "on" : "off"));
    System.out.println("Penetration: " + config.deckPenetrationPct() + "%"
            + " | Burn Cards: " + config.burnCards()
            + " | CSM: " + (config.csm() ? "on (" + Game.CSM_ROUNDS_PER_GAME + " rounds/game)" : "off")
            + " | Counting: " + config.countingSystem().cliName()
            + (config.wongInTc() != null ? " | Wong-In: TC >= " + config.wongInTc() : "")
            + (config.wongOutTc() != null ? " | Wong-Out: TC <= " + config.wongOutTc() : ""));
    System.out.println("Bet Spread: " + config.betSpread().describe()
            + " | Table Max: " + (config.tableMax() == 0 ? "uncapped" : config.tableMax())
            + (config.bankroll() != null ? " | Bankroll: " + config.bankroll() : "")
            + (config.seed() != null ? " | Seed: " + config.seed() : "")
            + (config.coverRules().anyEnabled() ? " | Cover: " + config.coverRules().describe() : ""));

    List<LaunchSimulation.SimulationResult> results;
    if (options.sweepPen() != null && !options.sweepPen().isEmpty()) {
        results = LaunchSimulation.runPenetrationSweep(config, options.sweepPen());
    } else {
        results = List.of(LaunchSimulation.runAndReport(config, true));
    }

    try {
        if (options.csvPath() != null) {
            LaunchSimulation.exportCsv(options.csvPath(), results);
            System.out.println("Exported CSV results to: " + options.csvPath());
        }
        if (options.jsonPath() != null) {
            LaunchSimulation.exportJson(options.jsonPath(), results);
            System.out.println("Exported JSON results to: " + options.jsonPath());
        }
    } catch (IOException e) {
        System.err.println("Failed to export simulation results: " + e.getMessage());
        System.exit(1);
    }
}

record CliOptions(
        GameConfig config,
        Path csvPath,
        Path jsonPath,
        List<Double> sweepPen,
        boolean trainMode
) {}

/**
 * Parses command-line arguments into an immutable {@link GameConfig}.
 *
 * @param args CLI flags and values
 * @return validated {@link GameConfig}
 * @throws IllegalArgumentException if any flag or value is invalid
 */
static GameConfig parseArgs(String[] args) {
    return parseCliOptions(args).config();
}

/**
 * Parses command-line arguments into {@link CliOptions} (including {@link GameConfig},
 * export paths, penetration sweep values, and trainer mode).
 *
 * @param args CLI flags and values
 * @return parsed {@link CliOptions}
 * @throws IllegalArgumentException if any flag or value is invalid
 */
static CliOptions parseCliOptions(String[] args) {
    // 1. Set default values
    int numPlayers = 1;
    int numDummy = 4;
    double deckPenetrationPct = 75.0;
    Double cutDecksOverride = null;
    int shoeSize = 6;
    int numGames = 10000000;
    boolean earlySurrender = false;
    boolean lateSurrender = false;
    boolean hitSoft17 = false;
    boolean doubleAfterSplit = false;
    int maxSplits = 0; // 0 = unlimited for counting bots
    boolean resplitAces = false;
    boolean hitSplitAces = false;
    boolean strictRankSplit = false;
    GameConfig.DoubleRule doubleRule = GameConfig.DoubleRule.ANY;
    GameConfig.BlackjackPayout blackjackPayout = GameConfig.BlackjackPayout.THREE_TO_TWO;
    int burnCards = 0;
    boolean csm = false;
    int minBet = 25;
    int betPerTc = 100;
    int maxBet = 0;
    String rampSpec = null;
    int tableMax = 0;
    Double bankroll = null;
    Long seed = null;
    boolean noSplitTens = false;
    boolean noInsurance = false;
    double maxBetJump = 0.0;
    boolean noRaiseAfterLoss = false;
    boolean noDropAfterWin = false;
    CountingSystem countingSystem = CountingSystem.HILO;
    Integer wongInTc = null;
    Integer wongOutTc = null;
    Path csvPath = null;
    Path jsonPath = null;
    List<Double> sweepPen = null;
    boolean trainMode = false;

    // 2. Parse arguments
    for (int i = 0; i < args.length; i++) {
        switch (args[i]) {
            case "--players":
            case "-p":
                numPlayers = parseRequiredInt(args, ++i, "--players");
                break;
            case "--dummy":
            case "-d":
                numDummy = parseRequiredInt(args, ++i, "--dummy");
                break;
            case "--penetration-pct":
            case "-pen":
                deckPenetrationPct = parseRequiredDouble(args, ++i, "--penetration-pct");
                cutDecksOverride = null;
                break;
            case "--cut-decks":
                cutDecksOverride = parseRequiredDouble(args, ++i, "--cut-decks");
                break;
            case "--shoe":
            case "-s":
                shoeSize = parseRequiredInt(args, ++i, "--shoe");
                break;
            case "--games":
            case "-g":
                numGames = parseRequiredInt(args, ++i, "--games");
                break;
            case "--late-surrender":
            case "-lsurr":
                lateSurrender = true;
                earlySurrender = false;
                break;
            case "--early-surrender":
            case "-esurr":
                earlySurrender = true;
                lateSurrender = false;
                break;
            case "--no-surrender":
                earlySurrender = false;
                lateSurrender = false;
                break;
            case "--hit-soft-17":
            case "-h17":
                hitSoft17 = true;
                break;
            case "--stand-soft-17":
            case "-s17":
                hitSoft17 = false;
                break;
            case "--das":
                doubleAfterSplit = true;
                break;
            case "--no-das":
                doubleAfterSplit = false;
                break;
            case "--max-splits":
            case "-ms":
                maxSplits = parseRequiredInt(args, ++i, "--max-splits");
                break;
            case "--rsa":
                resplitAces = true;
                break;
            case "--no-rsa":
                resplitAces = false;
                break;
            case "--hit-split-aces":
            case "-hsa":
                hitSplitAces = true;
                break;
            case "--no-hit-split-aces":
                hitSplitAces = false;
                break;
            case "--strict-rank-split":
                strictRankSplit = true;
                break;
            case "--double-on":
                doubleRule = GameConfig.DoubleRule.fromCli(parseRequiredString(args, ++i, "--double-on"));
                break;
            case "--bj-payout":
            case "-bjp":
                blackjackPayout = GameConfig.BlackjackPayout.fromCli(parseRequiredString(args, ++i, "--bj-payout"));
                break;
            case "--burn":
                burnCards = parseRequiredInt(args, ++i, "--burn");
                break;
            case "--csm":
                csm = true;
                break;
            case "--min-bet":
                minBet = parseRequiredInt(args, ++i, "--min-bet");
                break;
            case "--bet-per-tc":
                betPerTc = parseRequiredInt(args, ++i, "--bet-per-tc");
                break;
            case "--max-bet":
                maxBet = parseRequiredInt(args, ++i, "--max-bet");
                break;
            case "--ramp":
                rampSpec = parseRequiredString(args, ++i, "--ramp");
                break;
            case "--table-max":
                tableMax = parseRequiredInt(args, ++i, "--table-max");
                break;
            case "--bankroll":
                bankroll = parseRequiredDouble(args, ++i, "--bankroll");
                break;
            case "--seed":
                seed = parseRequiredLong(args, ++i, "--seed");
                break;
            case "--no-split-tens":
                noSplitTens = true;
                break;
            case "--no-insurance":
                noInsurance = true;
                break;
            case "--max-bet-jump":
                maxBetJump = parseRequiredDouble(args, ++i, "--max-bet-jump");
                break;
            case "--no-raise-after-loss":
                noRaiseAfterLoss = true;
                break;
            case "--no-drop-after-win":
                noDropAfterWin = true;
                break;
            case "--count-system":
                countingSystem = CountingSystem.fromCli(parseRequiredString(args, ++i, "--count-system"));
                break;
            case "--wong-in":
                wongInTc = parseRequiredInt(args, ++i, "--wong-in");
                break;
            case "--wong-out":
                wongOutTc = parseRequiredInt(args, ++i, "--wong-out");
                break;
            case "--csv":
                csvPath = Path.of(parseRequiredString(args, ++i, "--csv"));
                break;
            case "--json":
                jsonPath = Path.of(parseRequiredString(args, ++i, "--json"));
                break;
            case "--sweep-pen":
                sweepPen = parseSweepPenetration(parseRequiredString(args, ++i, "--sweep-pen"));
                break;
            case "--train":
                trainMode = true;
                break;
            default:
                throw new IllegalArgumentException("Unknown argument: " + args[i]);
        }
    }

    if (numPlayers < 0 || numDummy < 0 || (numPlayers == 0 && numDummy == 0) || shoeSize <= 0 || numGames <= 0) {
        throw new IllegalArgumentException("Invalid simulation parameters: shoeSize and numGames must be > 0, and at least one player/dummy bot is required.");
    }
    if (maxSplits < 0) {
        throw new IllegalArgumentException("Invalid simulation parameters: --max-splits must be >= 0.");
    }
    if (burnCards < 0 || burnCards >= shoeSize * 52) {
        throw new IllegalArgumentException("Invalid simulation parameters: --burn must be between 0 and shoeSize*52 - 1.");
    }
    if (tableMax < 0) {
        throw new IllegalArgumentException("Invalid simulation parameters: --table-max must be >= 0.");
    }
    if (bankroll != null && bankroll <= 0.0) {
        throw new IllegalArgumentException("Invalid simulation parameters: --bankroll must be > 0.");
    }
    if (wongInTc != null && wongOutTc != null && wongInTc <= wongOutTc) {
        throw new IllegalArgumentException("Invalid simulation parameters: --wong-in must be strictly greater than --wong-out.");
    }

    if (cutDecksOverride != null) {
        if (cutDecksOverride < 0.0 || cutDecksOverride >= shoeSize) {
            throw new IllegalArgumentException("Invalid simulation parameters: --cut-decks must be >= 0 and < shoeSize.");
        }
        deckPenetrationPct = ((shoeSize - cutDecksOverride) / shoeSize) * 100.0;
    }

    if (deckPenetrationPct <= 0.0 || deckPenetrationPct > 100.0) {
        throw new IllegalArgumentException("Invalid simulation parameters: --penetration-pct must be > 0 and <= 100.");
    }

    GameConfig.BetSpread betSpread = (rampSpec != null)
            ? GameConfig.BetSpread.parseRamp(rampSpec)
            : GameConfig.BetSpread.linear(minBet, betPerTc, maxBet);

    GameConfig.CoverRules coverRules = new GameConfig.CoverRules(
            noSplitTens,
            noInsurance,
            maxBetJump,
            noRaiseAfterLoss,
            noDropAfterWin
    );

    GameConfig config = new GameConfig(
            numPlayers,
            numDummy,
            deckPenetrationPct,
            shoeSize,
            numGames,
            earlySurrender,
            lateSurrender,
            hitSoft17,
            doubleAfterSplit,
            maxSplits,
            resplitAces,
            hitSplitAces,
            strictRankSplit,
            doubleRule,
            blackjackPayout,
            burnCards,
            csm,
            betSpread,
            tableMax,
            bankroll,
            seed,
            coverRules,
            countingSystem,
            wongInTc,
            wongOutTc
    );
    return new CliOptions(config, csvPath, jsonPath, sweepPen, trainMode);
}

private static List<Double> parseSweepPenetration(String spec) {
    if (spec == null || spec.isBlank()) {
        throw new IllegalArgumentException("--sweep-pen must not be empty");
    }
    String[] tokens = spec.split(",");
    List<Double> values = new ArrayList<>(tokens.length);
    for (String token : tokens) {
        double pct;
        try {
            pct = Double.parseDouble(token.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid numeric value in --sweep-pen: " + token);
        }
        if (Double.isNaN(pct) || Double.isInfinite(pct) || pct <= 0.0 || pct > 100.0) {
            throw new IllegalArgumentException("--sweep-pen percentages must be > 0 and <= 100: " + token);
        }
        values.add(pct);
    }
    return values;
}

private static String parseRequiredString(String[] args, int index, String flagName) {
    if (index >= args.length) {
        throw new IllegalArgumentException("Missing value after " + flagName);
    }
    return args[index];
}

private static int parseRequiredInt(String[] args, int index, String flagName) {
    if (index >= args.length) {
        throw new IllegalArgumentException("Missing integer value after " + flagName);
    }
    try {
        return Integer.parseInt(args[index]);
    } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Invalid integer value for " + flagName + ": " + args[index]);
    }
}

private static long parseRequiredLong(String[] args, int index, String flagName) {
    if (index >= args.length) {
        throw new IllegalArgumentException("Missing long value after " + flagName);
    }
    try {
        return Long.parseLong(args[index]);
    } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Invalid long value for " + flagName + ": " + args[index]);
    }
}

private static double parseRequiredDouble(String[] args, int index, String flagName) {
    if (index >= args.length) {
        throw new IllegalArgumentException("Missing numeric value after " + flagName);
    }
    try {
        double val = Double.parseDouble(args[index]);
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            throw new IllegalArgumentException("Invalid numeric value for " + flagName + ": " + args[index]);
        }
        return val;
    } catch (NumberFormatException e) {
        throw new IllegalArgumentException("Invalid numeric value for " + flagName + ": " + args[index]);
    }
}