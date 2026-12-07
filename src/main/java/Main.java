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

public static void main(String[] args) {
    GameConfig config;
    try {
        config = parseArgs(args);
    } catch (IllegalArgumentException e) {
        System.err.println(e.getMessage());
        System.exit(1);
        return;
    }

    BlackjackStrategyLoader.initialize(config);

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
            + " | CSM: " + (config.csm() ? "on (" + Game.CSM_ROUNDS_PER_GAME + " rounds/game)" : "off"));
    LaunchSimulation.main(config);
}

static GameConfig parseArgs(String[] args) {
    // 1. Set default values
    int numPlayers = 3;
    int numDummy = 1;
    double deckPenetrationPct = 75.0;
    Double cutDecksOverride = null;
    int shoeSize = 6;
    int numGames = 1000000;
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

    if (cutDecksOverride != null) {
        if (cutDecksOverride < 0.0 || cutDecksOverride >= shoeSize) {
            throw new IllegalArgumentException("Invalid simulation parameters: --cut-decks must be >= 0 and < shoeSize.");
        }
        deckPenetrationPct = ((shoeSize - cutDecksOverride) / shoeSize) * 100.0;
    }

    if (deckPenetrationPct <= 0.0 || deckPenetrationPct > 100.0) {
        throw new IllegalArgumentException("Invalid simulation parameters: --penetration-pct must be > 0 and <= 100.");
    }

    return new GameConfig(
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
            csm
    );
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