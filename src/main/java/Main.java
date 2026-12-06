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
    // 1. Set default values
    int numPlayers = 4;
    int numDummy = 0;
    int deckPenetration = 5;
    int shoeSize = 2;
    int numGames = 1000000;
    boolean earlySurrender = false;
    boolean lateSurrender = false;
    boolean hitSoft17 = false;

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
            case "--penetration":
            case "-pen":
                deckPenetration = parseRequiredInt(args, ++i, "--penetration");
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
            case "--hit-soft-17":
            case "-h17":
                hitSoft17 = true;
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
            default:
                System.out.println("Unknown argument: " + args[i]);
                System.exit(1);
        }
    }

    if (numPlayers < 0 || numDummy < 0 || (numPlayers == 0 && numDummy == 0) || shoeSize <= 0 || numGames <= 0) {
        System.err.println("Invalid simulation parameters: shoeSize and numGames must be > 0, and at least one player/dummy bot is required.");
        System.exit(1);
    }

    // 3. Create the immutable config ONCE
    GameConfig config = new GameConfig(numPlayers, numDummy, deckPenetration, shoeSize, numGames, earlySurrender, lateSurrender, hitSoft17);

    BlackjackStrategyLoader.initialize(config);

    System.out.println("Starting Simulation of " + numGames +  " Games, with " + numPlayers + " players, " + numDummy + " dummy bots, and " + shoeSize + " Decks per shoe");
    if (hitSoft17) System.out.println("HitSoft17 is on");
    else System.out.println("StandSoft17 is on");
    if (earlySurrender) System.out.println("EarlySurrender is on");
    else System.out.println("EarlySurrender is off");
    if (lateSurrender) System.out.println("Late Surrender is on");
    else System.out.println("Late Surrender is off");
    LaunchSimulation.main(config);
}

private static int parseRequiredInt(String[] args, int index, String flagName) {
    if (index >= args.length) {
        System.err.println("Missing integer value after " + flagName);
        System.exit(1);
    }
    try {
        return Integer.parseInt(args[index]);
    } catch (NumberFormatException e) {
        System.err.println("Invalid integer value for " + flagName + ": " + args[index]);
        System.exit(1);
        return 0;
    }
}