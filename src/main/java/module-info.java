/**
 * Modular descriptor for the BlackjackSim card-counting simulator and trainer.
 */
module com.blackjack.sim {
    requires info.picocli;

    exports com.blackjack.cli;
    exports com.blackjack.config;
    exports com.blackjack.engine;
    exports com.blackjack.model;
    exports com.blackjack.strategy;

    // Allow Picocli to reflectively inject @Option / @Mixin fields and invoke @Command subcommands
    opens com.blackjack.cli to info.picocli;
}
