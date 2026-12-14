/**
 * Modular descriptor for the BlackjackSim card-counting simulator and trainer.
 */
module com.blackjack.sim {
    requires info.picocli;

    exports com.blackjack.cli;

    // Allow Picocli to reflectively inject @Option / @Mixin fields and invoke @Command subcommands
    opens com.blackjack.cli to info.picocli;
}
