package com.blackjack.cli;

import com.blackjack.config.CountingSystem;
import com.blackjack.config.DeviationSet;
import com.blackjack.config.GameConfig;
import com.blackjack.config.UserDeviationStore;
import com.blackjack.engine.Game;
import com.blackjack.engine.LaunchSimulation;
import com.blackjack.engine.TrainerSession;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Callable;

/**
 * Picocli-powered command-line entry point for the Blackjack card-counting simulator.
 * <p>
 * Supports dedicated subcommands ({@code sim}, {@code sweep}, {@code train}) as well as
 * direct root-level flags for backwards compatibility, auto-generated {@code --help}/{@code --version},
 * typo suggestions, and {@code @argfile} casino-rule presets.
 */
@Command(
        name = "blackjack",
        mixinStandardHelpOptions = true,
        version = "BlackjackSim 1.0",
        description = "High-performance Monte Carlo Blackjack card-counting simulator, penetration sweeper, and interactive trainer.",
        exitCodeOnInvalidInput = 1,
        exitCodeOnExecutionException = 1,
        subcommands = {
                Main.SimCommand.class,
                Main.SweepCommand.class,
                Main.TrainCommand.class,
                Main.DeviationsCommand.class
        }
)
public final class Main implements Callable<Integer> {

    @Mixin
    private TableRulesMixin tableRules = new TableRulesMixin();

    @Mixin
    private CountingAndBettingMixin countingAndBetting = new CountingAndBettingMixin();

    @Mixin
    private SimulationMixin simulation = new SimulationMixin();

    @Option(names = "--sweep-pen", converter = SweepPenetrationConverter.class,
            description = "Comma-separated penetration percentages to sweep (e.g. 60,70,75,80).")
    private List<Double> sweepPen;

    @Option(names = "--train", description = "Launch interactive card-counting trainer mode.")
    private boolean trainMode;

    record CliOptions(
            GameConfig config,
            Path csvPath,
            Path jsonPath,
            List<Double> sweepPen,
            boolean trainMode
    ) {
        CliOptions {
            sweepPen = (sweepPen != null) ? List.copyOf(sweepPen) : null;
        }
    }

    public static void main(String[] args) {
        int exitCode = execute(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    public static int execute(String... args) {
        return createCommandLine().execute(args);
    }

    static CommandLine createCommandLine() {
        CommandLine cmd = new CommandLine(new Main());
        cmd.setOverwrittenOptionsAllowed(true);
        cmd.setPosixClusteredShortOptionsAllowed(false);
        return cmd;
    }

    static GameConfig parseArgs(String[] args) {
        return parseCliOptions(args).config();
    }

    static CliOptions parseCliOptions(String[] args) {
        Main root = new Main();
        CommandLine cmd = new CommandLine(root);
        cmd.setOverwrittenOptionsAllowed(true);
        cmd.setPosixClusteredShortOptionsAllowed(false);
        try {
            CommandLine.ParseResult parseResult = cmd.parseArgs(args);
            if (parseResult.hasSubcommand()) {
                Object sub = parseResult.subcommand().commandSpec().userObject();
                if (sub instanceof SimCommand simCmd) {
                    return simCmd.toCliOptions();
                } else if (sub instanceof SweepCommand sweepCmd) {
                    return sweepCmd.toCliOptions();
                } else if (sub instanceof TrainCommand trainCmd) {
                    return trainCmd.toCliOptions();
                }
            }
            return root.toCliOptions();
        } catch (ParameterException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    @Override
    public Integer call() {
        return executeOptions(toCliOptions());
    }

    CliOptions toCliOptions() {
        GameConfig config = buildValidatedConfig(tableRules, countingAndBetting, simulation, trainMode);
        return new CliOptions(config, simulation.csvPath, simulation.jsonPath, sweepPen, trainMode);
    }

    private static int executeOptions(CliOptions options) {
        GameConfig config = options.config();

        if (options.trainMode()) {
            new TrainerSession(config, new Scanner(System.in), System.out).run();
            return 0;
        }

        printBanner(config);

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
            return 1;
        }
        return 0;
    }

    private static void printBanner(GameConfig config) {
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
                + " | Deviations: " + config.deviations().describe(config.hitSoft17())
                + (config.wongInTc() != null ? " | Wong-In: TC >= " + config.wongInTc() : "")
                + (config.wongOutTc() != null ? " | Wong-Out: TC <= " + config.wongOutTc() : ""));
        System.out.println("Bet Spread: " + config.betSpread().describe()
                + " | Table Max: " + (config.tableMax() == 0 ? "uncapped" : config.tableMax())
                + (config.bankroll() != null ? " | Bankroll: " + config.bankroll() : "")
                + (config.seed() != null ? " | Seed: " + config.seed() : "")
                + (config.coverRules().anyEnabled() ? " | Cover: " + config.coverRules().describe() : ""));
    }

    static GameConfig buildValidatedConfig(
            TableRulesMixin rules,
            CountingAndBettingMixin cb,
            SimulationMixin sim,
            boolean trainMode
    ) {
        int numPlayers = sim != null ? sim.numPlayers : 1;
        int numDummy = sim != null ? sim.numDummy : 0;
        int numGames = sim != null ? sim.numGames : 1;

        if (!trainMode && (numPlayers < 0 || numDummy < 0 || (numPlayers == 0 && numDummy == 0) || numGames <= 0)) {
            throw new IllegalArgumentException(
                    "Invalid simulation parameters: shoeSize and numGames must be > 0, and at least one player/dummy bot is required.");
        }
        if (rules.shoeSize <= 0) {
            throw new IllegalArgumentException(
                    "Invalid simulation parameters: shoeSize and numGames must be > 0, and at least one player/dummy bot is required.");
        }
        if (rules.maxSplits < 0) {
            throw new IllegalArgumentException("Invalid simulation parameters: --max-splits must be >= 0.");
        }
        if (rules.burnCards < 0 || rules.burnCards >= rules.shoeSize * 52) {
            throw new IllegalArgumentException(
                    "Invalid simulation parameters: --burn must be between 0 and shoeSize*52 - 1.");
        }
        if (cb.tableMax < 0) {
            throw new IllegalArgumentException("Invalid simulation parameters: --table-max must be >= 0.");
        }
        if (cb.bankroll != null && (Double.isNaN(cb.bankroll) || Double.isInfinite(cb.bankroll) || cb.bankroll <= 0.0)) {
            throw new IllegalArgumentException("Invalid simulation parameters: --bankroll must be > 0.");
        }
        if (cb.wongInTc != null && cb.wongOutTc != null && cb.wongInTc <= cb.wongOutTc) {
            throw new IllegalArgumentException(
                    "Invalid simulation parameters: --wong-in must be strictly greater than --wong-out.");
        }

        double deckPenetrationPct = rules.deckPenetrationPct;
        if (rules.cutDecksOverride != null) {
            if (Double.isNaN(rules.cutDecksOverride) || Double.isInfinite(rules.cutDecksOverride)
                    || rules.cutDecksOverride < 0.0 || rules.cutDecksOverride >= rules.shoeSize) {
                throw new IllegalArgumentException(
                        "Invalid simulation parameters: --cut-decks must be >= 0 and < shoeSize.");
            }
            deckPenetrationPct = ((rules.shoeSize - rules.cutDecksOverride) / rules.shoeSize) * 100.0;
        }
        if (Double.isNaN(deckPenetrationPct) || Double.isInfinite(deckPenetrationPct)
                || deckPenetrationPct <= 0.0 || deckPenetrationPct > 100.0) {
            throw new IllegalArgumentException(
                    "Invalid simulation parameters: --penetration-pct must be > 0 and <= 100.");
        }

        GameConfig.BetSpread betSpread = (cb.rampSpec != null)
                ? GameConfig.BetSpread.parseRamp(cb.rampSpec)
                : GameConfig.BetSpread.linear(cb.minBet, cb.betPerTc, cb.maxBet);

        GameConfig.CoverRules coverRules = new GameConfig.CoverRules(
                cb.noSplitTens,
                cb.noInsurance,
                cb.maxBetJump,
                cb.noRaiseAfterLoss,
                cb.noDropAfterWin
        );

        UserDeviationStore userStore = (cb.userDeviationsFile != null)
                ? new UserDeviationStore(cb.userDeviationsFile)
                : UserDeviationStore.atDefaultPath();
        if (cb.clearUserDeviations) {
            userStore.clear();
        }
        if (cb.persistentDeviationsToAdd != null && !cb.persistentDeviationsToAdd.isEmpty()) {
            userStore.addSpecs(cb.persistentDeviationsToAdd);
        }

        DeviationSet deviations;
        if (cb.disableAllDeviations) {
            deviations = DeviationSet.NONE;
        } else {
            deviations = DeviationSet.fromPresets(cb.deviationsPreset);
            if (!cb.ignoreUserDeviations) {
                deviations = deviations.withUserStore(userStore);
            }
        }
        if (cb.deviationsFile != null) {
            deviations = deviations.withFile(cb.deviationsFile);
        }
        if (cb.inlineDeviations != null && !cb.inlineDeviations.isEmpty()) {
            deviations = deviations.withInlineSpecs(cb.inlineDeviations);
        }

        return GameConfig.builder()
                .numPlayers(numPlayers)
                .numDummy(numDummy)
                .deckPenetrationPct(deckPenetrationPct)
                .shoeSize(rules.shoeSize)
                .numGames(numGames)
                .earlySurrender(rules.earlySurrender)
                .lateSurrender(rules.lateSurrender)
                .hitSoft17(rules.hitSoft17)
                .doubleAfterSplit(rules.doubleAfterSplit)
                .maxSplits(rules.maxSplits)
                .resplitAces(rules.resplitAces)
                .hitSplitAces(rules.hitSplitAces)
                .strictRankSplit(rules.strictRankSplit)
                .doubleRule(rules.doubleRule)
                .blackjackPayout(rules.blackjackPayout)
                .burnCards(rules.burnCards)
                .csm(rules.csm)
                .betSpread(betSpread)
                .tableMax(cb.tableMax)
                .bankroll(cb.bankroll)
                .seed(cb.seed)
                .coverRules(coverRules)
                .countingSystem(cb.countingSystem)
                .wongInTc(cb.wongInTc)
                .wongOutTc(cb.wongOutTc)
                .deviations(deviations)
                .build();
    }

    @Command(
            name = "sim",
            mixinStandardHelpOptions = true,
            description = "Run a multi-threaded Monte Carlo Blackjack simulation.",
            exitCodeOnInvalidInput = 1,
            exitCodeOnExecutionException = 1
    )
    static final class SimCommand implements Callable<Integer> {
        @Mixin private TableRulesMixin tableRules = new TableRulesMixin();
        @Mixin private CountingAndBettingMixin countingAndBetting = new CountingAndBettingMixin();
        @Mixin private SimulationMixin simulation = new SimulationMixin();

        CliOptions toCliOptions() {
            GameConfig config = buildValidatedConfig(tableRules, countingAndBetting, simulation, false);
            return new CliOptions(config, simulation.csvPath, simulation.jsonPath, null, false);
        }

        @Override
        public Integer call() {
            return executeOptions(toCliOptions());
        }
    }

    @Command(
            name = "sweep",
            mixinStandardHelpOptions = true,
            description = "Run a deck-penetration parameter sweep and compare EV, SD, N0, and SCORE.",
            exitCodeOnInvalidInput = 1,
            exitCodeOnExecutionException = 1
    )
    static final class SweepCommand implements Callable<Integer> {
        @Mixin private TableRulesMixin tableRules = new TableRulesMixin();
        @Mixin private CountingAndBettingMixin countingAndBetting = new CountingAndBettingMixin();
        @Mixin private SimulationMixin simulation = new SimulationMixin();

        @Option(names = {"--penetrations", "--sweep-pen"}, required = true,
                converter = SweepPenetrationConverter.class,
                description = "Comma-separated penetration percentages to evaluate (e.g. 60,70,75,80).")
        private List<Double> penetrations;

        CliOptions toCliOptions() {
            GameConfig config = buildValidatedConfig(tableRules, countingAndBetting, simulation, false);
            return new CliOptions(config, simulation.csvPath, simulation.jsonPath, penetrations, false);
        }

        @Override
        public Integer call() {
            return executeOptions(toCliOptions());
        }
    }

    @Command(
            name = "train",
            mixinStandardHelpOptions = true,
            description = "Launch the interactive CLI card-counting trainer with real-time optimal-play feedback.",
            exitCodeOnInvalidInput = 1,
            exitCodeOnExecutionException = 1
    )
    static final class TrainCommand implements Callable<Integer> {
        @Mixin private TableRulesMixin tableRules = new TableRulesMixin();
        @Mixin private CountingAndBettingMixin countingAndBetting = new CountingAndBettingMixin();

        CliOptions toCliOptions() {
            GameConfig config = buildValidatedConfig(tableRules, countingAndBetting, null, true);
            return new CliOptions(config, null, null, null, true);
        }

        @Override
        public Integer call() {
            return executeOptions(toCliOptions());
        }
    }

    @Command(
            name = "deviations",
            mixinStandardHelpOptions = true,
            description = "Manage persistent user-added deviations stored separately from standard presets.",
            exitCodeOnInvalidInput = 1,
            exitCodeOnExecutionException = 1,
            subcommands = {
                    DeviationsCommand.AddCommand.class,
                    DeviationsCommand.ListCommand.class,
                    DeviationsCommand.RemoveCommand.class,
                    DeviationsCommand.ClearCommand.class
            }
    )
    static final class DeviationsCommand implements Callable<Integer> {
        @Option(names = "--user-deviations-file",
                description = "Path to the persistent user-added deviations file (default: ~/.blackjack/user-deviations.deviations).")
        private Path userDeviationsFile;

        private UserDeviationStore resolveStore(Path localOverride) {
            Path target = (localOverride != null) ? localOverride : userDeviationsFile;
            return (target != null) ? new UserDeviationStore(target) : UserDeviationStore.atDefaultPath();
        }

        @Override
        public Integer call() {
            return listEntries(resolveStore(null));
        }

        private static int listEntries(UserDeviationStore store) {
            List<String> entries = store.listCanonicalEntries();
            if (entries.isEmpty()) {
                System.out.println("No user-added deviations saved (" + store.getStoragePath() + "). Standard deviations remain active.");
                return 0;
            }
            System.out.println("User-added deviations (" + store.getStoragePath() + "):");
            for (String entry : entries) {
                System.out.println("  " + entry);
            }
            return 0;
        }

        @Command(
                name = "add",
                mixinStandardHelpOptions = true,
                description = "Add or override one or more persistent user deviations (overrides clashing standard deviations).",
                exitCodeOnInvalidInput = 1,
                exitCodeOnExecutionException = 1
        )
        static final class AddCommand implements Callable<Integer> {
            @CommandLine.ParentCommand
            private DeviationsCommand parent;

            @Option(names = "--user-deviations-file",
                    description = "Path to the persistent user-added deviations file.")
            private Path userDeviationsFile;

            @Parameters(arity = "1..*", paramLabel = "<rule>",
                    description = "One or more deviation rules to save (e.g. '16v8:7+:S', '16v10>=2:S', '12v4:OFF').")
            private List<String> rules;

            @Override
            public Integer call() {
                UserDeviationStore store = parent.resolveStore(userDeviationsFile);
                List<String> saved = store.addSpecs(rules);
                System.out.println("Saved " + saved.size() + " user deviation(s) to: " + store.getStoragePath());
                for (String entry : saved) {
                    System.out.println("  " + entry);
                }
                return 0;
            }
        }

        @Command(
                name = "list",
                mixinStandardHelpOptions = true,
                description = "List all currently saved user-added deviations.",
                exitCodeOnInvalidInput = 1,
                exitCodeOnExecutionException = 1
        )
        static final class ListCommand implements Callable<Integer> {
            @CommandLine.ParentCommand
            private DeviationsCommand parent;

            @Option(names = "--user-deviations-file",
                    description = "Path to the persistent user-added deviations file.")
            private Path userDeviationsFile;

            @Override
            public Integer call() {
                return listEntries(parent.resolveStore(userDeviationsFile));
            }
        }

        @Command(
                name = "remove",
                mixinStandardHelpOptions = true,
                description = "Remove specific hand matchups from user-added deviations, reverting them to standard deviations.",
                exitCodeOnInvalidInput = 1,
                exitCodeOnExecutionException = 1
        )
        static final class RemoveCommand implements Callable<Integer> {
            @CommandLine.ParentCommand
            private DeviationsCommand parent;

            @Option(names = "--user-deviations-file",
                    description = "Path to the persistent user-added deviations file.")
            private Path userDeviationsFile;

            @Parameters(arity = "1..*", paramLabel = "<matchup>",
                    description = "Hand matchups to remove from user deviations (e.g. '16v10', 'A,8v4', 'INS').")
            private List<String> targets;

            @Override
            public Integer call() {
                UserDeviationStore store = parent.resolveStore(userDeviationsFile);
                int removed = store.removeTargets(targets);
                System.out.println("Removed " + removed + " user deviation(s) from: " + store.getStoragePath()
                        + ". Standard deviations are untouched.");
                return 0;
            }
        }

        @Command(
                name = "clear",
                mixinStandardHelpOptions = true,
                description = "Clear all user-added deviations without touching built-in standard deviations.",
                exitCodeOnInvalidInput = 1,
                exitCodeOnExecutionException = 1
        )
        static final class ClearCommand implements Callable<Integer> {
            @CommandLine.ParentCommand
            private DeviationsCommand parent;

            @Option(names = "--user-deviations-file",
                    description = "Path to the persistent user-added deviations file.")
            private Path userDeviationsFile;

            @Override
            public Integer call() {
                UserDeviationStore store = parent.resolveStore(userDeviationsFile);
                boolean cleared = store.clear();
                if (cleared) {
                    System.out.println("Cleared all user-added deviations (" + store.getStoragePath()
                            + "). Standard deviations are untouched.");
                } else {
                    System.out.println("No user-added deviations to clear (" + store.getStoragePath()
                            + "). Standard deviations are untouched.");
                }
                return 0;
            }
        }
    }

    static final class TableRulesMixin {
        @Option(names = {"--shoe", "-s"}, defaultValue = "6",
                description = "Number of 52-card decks per shoe (default: ${DEFAULT-VALUE}).")
        private int shoeSize = 6;

        private double deckPenetrationPct = 75.0;
        private Double cutDecksOverride = null;

        @Option(names = {"--penetration-pct", "-pen"},
                description = "Percentage of the shoe dealt before reshuffling, in (0, 100] (default: 75.0).")
        private void setDeckPenetrationPct(double pct) {
            this.deckPenetrationPct = pct;
            this.cutDecksOverride = null;
        }

        @Option(names = "--cut-decks",
                description = "Decks remaining behind the cut card (overrides --penetration-pct).")
        private void setCutDecks(double cutDecks) {
            this.cutDecksOverride = cutDecks;
        }

        private boolean earlySurrender = false;
        private boolean lateSurrender = false;

        @Option(names = {"--late-surrender", "-lsurr"}, description = "Enable Late Surrender.")
        private void setLateSurrender(boolean enabled) {
            if (enabled) {
                this.lateSurrender = true;
                this.earlySurrender = false;
            }
        }

        @Option(names = {"--early-surrender", "-esurr"}, description = "Enable Early Surrender.")
        private void setEarlySurrender(boolean enabled) {
            if (enabled) {
                this.earlySurrender = true;
                this.lateSurrender = false;
            }
        }

        @Option(names = "--no-surrender", description = "Disable both Early and Late Surrender (default).")
        private void setNoSurrender(boolean enabled) {
            if (enabled) {
                this.earlySurrender = false;
                this.lateSurrender = false;
            }
        }

        private boolean hitSoft17 = false;

        @Option(names = {"--hit-soft-17", "-h17"}, description = "Dealer hits Soft 17 (H17).")
        private void setHitSoft17(boolean enabled) {
            if (enabled) this.hitSoft17 = true;
        }

        @Option(names = {"--stand-soft-17", "-s17"}, description = "Dealer stands on Soft 17 (S17, default).")
        private void setStandSoft17(boolean enabled) {
            if (enabled) this.hitSoft17 = false;
        }

        private boolean doubleAfterSplit = false;

        @Option(names = "--das", description = "Allow Double After Split (DAS).")
        private void setDas(boolean enabled) {
            if (enabled) this.doubleAfterSplit = true;
        }

        @Option(names = "--no-das", description = "Disallow Double After Split (NDAS, default).")
        private void setNoDas(boolean enabled) {
            if (enabled) this.doubleAfterSplit = false;
        }

        @Option(names = {"--max-splits", "-ms"}, defaultValue = "0",
                description = "Maximum hands per seat after splitting; 0 = unlimited (default: ${DEFAULT-VALUE}).")
        private int maxSplits = 0;

        private boolean resplitAces = false;

        @Option(names = "--rsa", description = "Allow resplitting Aces (RSA).")
        private void setRsa(boolean enabled) {
            if (enabled) this.resplitAces = true;
        }

        @Option(names = "--no-rsa", description = "Disallow resplitting Aces (default).")
        private void setNoRsa(boolean enabled) {
            if (enabled) this.resplitAces = false;
        }

        private boolean hitSplitAces = false;

        @Option(names = {"--hit-split-aces", "-hsa"}, description = "Allow hitting split Aces.")
        private void setHitSplitAces(boolean enabled) {
            if (enabled) this.hitSplitAces = true;
        }

        @Option(names = "--no-hit-split-aces", description = "Restrict split Aces to one card (default).")
        private void setNoHitSplitAces(boolean enabled) {
            if (enabled) this.hitSplitAces = false;
        }

        @Option(names = "--strict-rank-split",
                description = "Require identical rank labels to split 10-value pairs (e.g. K+K only).")
        private boolean strictRankSplit = false;

        @Option(names = "--double-on", defaultValue = "any", converter = DoubleRuleConverter.class,
                description = "Allowed double-down totals: any, 9-11, or 10-11 (default: ${DEFAULT-VALUE}).")
        private GameConfig.DoubleRule doubleRule = GameConfig.DoubleRule.ANY;

        @Option(names = {"--bj-payout", "-bjp"}, defaultValue = "3:2", converter = BlackjackPayoutConverter.class,
                description = "Natural Blackjack payout ratio: 3:2, 6:5, or 1:1 (default: ${DEFAULT-VALUE}).")
        private GameConfig.BlackjackPayout blackjackPayout = GameConfig.BlackjackPayout.THREE_TO_TWO;

        @Option(names = "--burn", defaultValue = "0",
                description = "Number of unseen cards burned at the start of each shoe (default: ${DEFAULT-VALUE}).")
        private int burnCards = 0;

        @Option(names = "--csm",
                description = "Enable Continuous Shuffling Machine mode (reshuffles every round).")
        private boolean csm = false;
    }

    static final class CountingAndBettingMixin {
        @Option(names = "--count-system", defaultValue = "hilo", converter = CountingSystemConverter.class,
                description = "Card-counting system: hilo, ko, hiopt1, hiopt2, omega2, halves, or zen (default: ${DEFAULT-VALUE}).")
        private CountingSystem countingSystem = CountingSystem.HILO;

        @Option(names = "--min-bet", defaultValue = "25",
                description = "Minimum wager at TC <= 0 for linear spread (default: ${DEFAULT-VALUE}).")
        private int minBet = 25;

        @Option(names = "--bet-per-tc", defaultValue = "100",
                description = "Linear wager step per True Count unit (default: ${DEFAULT-VALUE}).")
        private int betPerTc = 100;

        @Option(names = "--max-bet", defaultValue = "0",
                description = "Maximum linear wager cap; 0 = uncapped (default: ${DEFAULT-VALUE}).")
        private int maxBet = 0;

        @Option(names = "--ramp",
                description = "Explicit floor-indexed bet ramp, e.g. \"0:25,1:100,2:200,4:400\" (overrides linear spread).")
        private String rampSpec;

        @Option(names = "--table-max", defaultValue = "0",
                description = "Table maximum single-hand wager; 0 = uncapped (default: ${DEFAULT-VALUE}).")
        private int tableMax = 0;

        @Option(names = "--bankroll",
                description = "Optional bankroll for theoretical Risk of Ruin (RoR) calculation.")
        private Double bankroll;

        @Option(names = "--seed",
                description = "Optional deterministic RNG seed for reproducible runs.")
        private Long seed;

        @Option(names = "--wong-in",
                description = "True Count threshold to enter a shoe (sit out below this TC).")
        private Integer wongInTc;

        @Option(names = "--wong-out",
                description = "True Count threshold at or below which to sit out.")
        private Integer wongOutTc;

        @Option(names = "--no-split-tens",
                description = "Anti-heat cover: suppress 10,10 vs 5/6 split deviations.")
        private boolean noSplitTens = false;

        @Option(names = "--no-insurance",
                description = "Anti-heat cover: never purchase Insurance.")
        private boolean noInsurance = false;

        @Option(names = "--max-bet-jump", defaultValue = "0.0",
                description = "Anti-heat cover: cap round-over-round bet jump multiplier (0 = off, or >= 1.0).")
        private double maxBetJump = 0.0;

        @Option(names = "--no-raise-after-loss",
                description = "Anti-heat cover: do not raise bet after a losing round.")
        private boolean noRaiseAfterLoss = false;

        @Option(names = "--no-drop-after-win",
                description = "Anti-heat cover: do not lower bet after a winning round.")
        private boolean noDropAfterWin = false;

        private String deviationsPreset = "i18";
        private boolean disableAllDeviations = false;

        @Option(names = "--deviations",
                description = "Comma-separated built-in standard deviation presets: i18 (default), fab4, none, or custom classpath preset.")
        private void setDeviationsPreset(String preset) {
            this.deviationsPreset = preset;
            this.disableAllDeviations = false;
        }

        @Option(names = "--no-deviations",
                description = "Disable all True Count playing, surrender, and insurance deviations (pure Basic Strategy).")
        private void setNoDeviations(boolean enabled) {
            if (enabled) {
                this.deviationsPreset = "none";
                this.disableAllDeviations = true;
            }
        }

        @Option(names = "--user-deviations-file",
                description = "Path to the separate persistent user-added deviations file (default: ~/.blackjack/user-deviations.deviations).")
        private Path userDeviationsFile;

        @Option(names = "--add-deviation",
                description = "Persistently save a user deviation rule to the user deviations file before running (repeatable).")
        private List<String> persistentDeviationsToAdd = new ArrayList<>();

        @Option(names = "--clear-user-deviations",
                description = "Clear all saved user-added deviations before running without touching standard deviations.")
        private boolean clearUserDeviations = false;

        @Option(names = "--ignore-user-deviations",
                description = "Ignore saved user-added deviations for this run without deleting them.")
        private boolean ignoreUserDeviations = false;

        @Option(names = "--deviations-file",
                description = "Path to a one-off .deviations file layered on top of active standard and user deviations.")
        private Path deviationsFile;

        @Option(names = {"--deviation", "--dev"},
                description = "One-off inline deviation rule addition, override, or :OFF removal for this run (repeatable).")
        private List<String> inlineDeviations = new ArrayList<>();
    }

    static final class SimulationMixin {
        @Option(names = {"--players", "-p"}, defaultValue = "1",
                description = "Number of card-counting bot seats (default: ${DEFAULT-VALUE}).")
        private int numPlayers = 1;

        @Option(names = {"--dummy", "-d"}, defaultValue = "4",
                description = "Number of casual non-counting dummy bot seats (default: ${DEFAULT-VALUE}).")
        private int numDummy = 4;

        @Option(names = {"--games", "-g"}, defaultValue = "1000000",
                description = "Number of shoes (or CSM sessions) to simulate (default: ${DEFAULT-VALUE}).")
        private int numGames = 1_000_000;

        @Option(names = "--csv", description = "Export simulation results to the specified CSV file.")
        private Path csvPath;

        @Option(names = "--json", description = "Export simulation results to the specified JSON file.")
        private Path jsonPath;
    }

    private static final class DoubleRuleConverter implements ITypeConverter<GameConfig.DoubleRule> {
        @Override
        public GameConfig.DoubleRule convert(String value) {
            return GameConfig.DoubleRule.fromCli(value);
        }
    }

    private static final class BlackjackPayoutConverter implements ITypeConverter<GameConfig.BlackjackPayout> {
        @Override
        public GameConfig.BlackjackPayout convert(String value) {
            return GameConfig.BlackjackPayout.fromCli(value);
        }
    }

    private static final class CountingSystemConverter implements ITypeConverter<CountingSystem> {
        @Override
        public CountingSystem convert(String value) {
            return CountingSystem.fromCli(value);
        }
    }

    private static final class SweepPenetrationConverter implements ITypeConverter<List<Double>> {
        @Override
        public List<Double> convert(String spec) {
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
    }
}
