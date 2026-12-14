package com.blackjack.strategy;

import com.blackjack.config.CountingSystem;
import com.blackjack.config.DeviationParser;
import com.blackjack.config.DeviationParser.Directive;
import com.blackjack.config.DeviationRule;
import com.blackjack.config.DeviationRule.Comparison;
import com.blackjack.config.DeviationRule.DeviationAction;
import com.blackjack.config.DeviationRule.HandCategory;
import com.blackjack.config.DeviationRule.RuleScope;
import com.blackjack.config.DeviationSet;
import com.blackjack.config.GameConfig;
import com.blackjack.config.UserDeviationStore;
import com.blackjack.engine.BlackjackBot;
import com.blackjack.engine.Dealer;
import com.blackjack.engine.DummyBot;
import com.blackjack.model.Card;
import com.blackjack.model.Hand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

public class DeviationsArchitectureTest {

    @Test
    void testDeviationParserSupportsAllHandCategoriesOperatorsShellSafeSyntaxAndScopes() {
        // 1. Hard hands (operator and shell-safe colon syntax, strict < / >, T/A upcard aliases)
        DeviationRule h16v10 = ((Directive.AddRule) DeviationParser.parseSingleDirective("16v10 >= 0 : S")).rule();
        assertEquals(new DeviationRule(HandCategory.HARD, 16, 10, Comparison.AT_OR_ABOVE, 0, DeviationAction.STAND, RuleScope.ANY), h16v10);
        assertEquals("16v10>=0:S", h16v10.toCanonicalString());

        DeviationRule h16vTShell = ((Directive.AddRule) DeviationParser.parseSingleDirective("H16vT:0+:S")).rule();
        assertEquals(h16v10, h16vTShell);

        DeviationRule h12v4Lt = ((Directive.AddRule) DeviationParser.parseSingleDirective("12v4 < 0 : H")).rule();
        assertEquals(new DeviationRule(HandCategory.HARD, 12, 4, Comparison.AT_OR_BELOW, -1, DeviationAction.HIT, RuleScope.ANY), h12v4Lt);

        DeviationRule h13v3Shell = ((Directive.AddRule) DeviationParser.parseSingleDirective("13vs3:-2-:hit")).rule();
        assertEquals(new DeviationRule(HandCategory.HARD, 13, 3, Comparison.AT_OR_BELOW, -2, DeviationAction.HIT, RuleScope.ANY), h13v3Shell);

        // High-TC beyond legacy [0..5] limit (e.g. 16 vs 8 at TC >= +7, or KO RC >= +16)
        DeviationRule highTc = ((Directive.AddRule) DeviationParser.parseSingleDirective("16v8:7+:S")).rule();
        assertEquals(7, highTc.threshold());
        assertFalse(highTc.matchesCount(6));
        assertTrue(highTc.matchesCount(7));

        // Rule scopes: [S17], [H17], @S17, @H17
        DeviationRule s17Scoped = ((Directive.AddRule) DeviationParser.parseSingleDirective("11vA >= 1 : D [S17]")).rule();
        assertEquals(RuleScope.S17_ONLY, s17Scoped.ruleScope());
        assertEquals("11vA>=1:D [S17]", s17Scoped.toCanonicalString());
        assertEquals(s17Scoped, ((Directive.AddRule) DeviationParser.parseSingleDirective("11vA:1+:D@S17")).rule());

        // 2. Soft hands (A,8 / A8 / S19)
        DeviationRule softComma = ((Directive.AddRule) DeviationParser.parseSingleDirective("A,8v4 >= 3 : D")).rule();
        DeviationRule softCompact = ((Directive.AddRule) DeviationParser.parseSingleDirective("A8v4:3+:D")).rule();
        DeviationRule softTotal = ((Directive.AddRule) DeviationParser.parseSingleDirective("S19v4>=3:DOUBLE")).rule();
        assertEquals(HandCategory.SOFT, softComma.category());
        assertEquals(8, softComma.playerKey());
        assertEquals(4, softComma.dealerUpcard());
        assertEquals(softComma, softCompact);
        assertEquals(softComma, softTotal);
        assertEquals("A,8v4>=3:D", softComma.toCanonicalString());

        // 3. Pairs (10,10 / TT / P10 / 88 / A,A / NOSPLIT)
        DeviationRule pairTens = ((Directive.AddRule) DeviationParser.parseSingleDirective("10,10v6 >= 4 : SPLIT")).rule();
        assertEquals(pairTens, ((Directive.AddRule) DeviationParser.parseSingleDirective("TTv6:4+:SP")).rule());
        assertEquals(pairTens, ((Directive.AddRule) DeviationParser.parseSingleDirective("P10v6>=4:split")).rule());
        assertEquals("10,10v6>=4:SPLIT", pairTens.toCanonicalString());

        DeviationRule noSplit8s = ((Directive.AddRule) DeviationParser.parseSingleDirective("88v10:2+:NOSPLIT")).rule();
        assertEquals(HandCategory.PAIR, noSplit8s.category());
        assertEquals(8, noSplit8s.playerKey());
        assertEquals(DeviationAction.DONT_SPLIT, noSplit8s.action());

        DeviationRule acesPair = ((Directive.AddRule) DeviationParser.parseSingleDirective("AAvA:-5-:NOSPLIT")).rule();
        assertEquals(1, acesPair.playerKey());
        assertEquals(1, acesPair.dealerUpcard());
        assertEquals("A,AvA<=-5:NOSPLIT", acesPair.toCanonicalString());

        // 4. Surrender (SURR & NOSURR)
        DeviationRule surr14 = ((Directive.AddRule) DeviationParser.parseSingleDirective("14v10 >= 3 : SURR")).rule();
        assertEquals(HandCategory.SURRENDER, surr14.category());
        assertEquals(DeviationAction.SURRENDER, surr14.action());

        DeviationRule noSurr15 = ((Directive.AddRule) DeviationParser.parseSingleDirective("15v10 < 0 : NOSURR")).rule();
        assertEquals(HandCategory.SURRENDER, noSurr15.category());
        assertEquals(Comparison.AT_OR_BELOW, noSurr15.comparison());
        assertEquals(-1, noSurr15.threshold());
        assertEquals(DeviationAction.DONT_SURRENDER, noSurr15.action());

        // 5. Insurance
        DeviationRule ins3 = ((Directive.AddRule) DeviationParser.parseSingleDirective("INS >= 3")).rule();
        assertEquals(ins3, ((Directive.AddRule) DeviationParser.parseSingleDirective("INS:3+")).rule());
        assertEquals(ins3, ((Directive.AddRule) DeviationParser.parseSingleDirective("INSURANCE:+3")).rule());
        assertEquals("INS>=3", ins3.toCanonicalString());

        // 6. Semicolon-separated inline batch & comments
        List<Directive> batch = DeviationParser.parseInlineSpec("16v8:7+:S; A,8v5:1+:D # inline comment");
        assertEquals(2, batch.size());
    }

    @Test
    void testDeviationParserRejectsInvalidOrAmbiguousInputsWithClearDiagnostics() {
        // Ambiguous bare number with SPLIT must ask for explicit pair syntax
        IllegalArgumentException pairErr = assertThrows(IllegalArgumentException.class,
                () -> DeviationParser.parseSingleDirective("20v6>=4:SPLIT"));
        assertTrue(pairErr.getMessage().contains("10,10"));

        // Ambiguous colon threshold without trailing + or -
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("12v4:-1:H"));

        // Natural Blackjack A,10
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("A,10v6>=1:D"));

        // Out-of-range totals, upcards, actions, and scopes
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("22v10>=0:S")); // 22 is pair of 2s needing SPLIT/NOSPLIT
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("3v10>=0:H"));
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("S12v6>=1:D"));
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("16v11>=0:S"));
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("16v10>=0:FLY"));
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseSingleDirective("16v10>=0:S [BAD]"));
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseInlineSpec("   # comment only"));
        assertThrows(IllegalArgumentException.class, () -> DeviationParser.parseInlineSpec(null));

        // Multi-line file error includes line number
        String badFile = "# header\n16v10 >= 0 : S\n15v10 >= bogus : S\n";
        IllegalArgumentException lineErr = assertThrows(IllegalArgumentException.class,
                () -> DeviationParser.parseText(badFile, "custom.deviations"));
        assertTrue(lineErr.getMessage().contains("custom.deviations:3"));
    }

    @Test
    void testSoftPairHighTcFab4SurrenderAndCustomInsuranceDeviationsInEngineAndBots(@TempDir Path tempDir) throws Exception {
        Path customFile = tempDir.resolve("expanded.deviations");
        Files.writeString(customFile, String.join("\n",
                "# Custom expanded deviations",
                "INS >= 4",                   // Override Insurance from +3 to +4
                "16v8 >= 7 : S",              // High-TC hard play beyond old TC 5 limit
                "A,8v4 >= 3 : D",             // Soft 19 vs 4 double at TC >= +3
                "9,9v7 >= 3 : SPLIT",         // Pair 9,9 vs 7 split at TC >= +3 (does NOT collide with Hard 18!)
                "8,8v10 >= 2 : NOSPLIT",      // Suppress 8,8 vs 10 split at TC >= +2 (falls through to 16v10 SURR!)
                "12v4 : OFF"                  // Remove 12v4 negative deviation -> always Stand per Basic Strategy
        ), StandardCharsets.UTF_8);

        DeviationSet devs = DeviationSet.fromPresets("i18,fab4")
                .withFile(customFile)
                .withInlineSpecs(List.of("16v10:2+:S")); // Override 16v10 Stand threshold from 0 to +2

        GameConfig cfg = GameConfig.builder()
                .shoeSize(1)
                .lateSurrender(true)
                .hitSoft17(false)
                .deviations(devs)
                .build();
        BlackjackStrategyLoader strategy = BlackjackStrategyLoader.forConfig(cfg);
        BlackjackBot counter = new BlackjackBot(1, strategy);
        DummyBot dummy = new DummyBot(-1, new Random(1L), 0.0, strategy); // 0% random -> strict Basic Strategy

        // 1. Insurance overridden to TC >= 4
        assertFalse(counter.takeInsurance(3));
        assertTrue(counter.takeInsurance(4));

        // 2. 16v10 threshold overridden to TC >= 2 (when surrender not used, e.g. 3-card 16 vs 10)
        Hand threeCard16 = new Hand(new Card('H', "7"), new Card('C', "4"), 25);
        threeCard16.hit(new Card('D', "5"));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT,
                StrategyEngine.recommendAction(strategy, threeCard16, 10, 1, false, true));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND,
                StrategyEngine.recommendAction(strategy, threeCard16, 10, 2, false, true));

        // 3. 12v4 : OFF removed negative deviation -> Stands even at TC = -3
        Hand hard12 = new Hand(new Card('H', "10"), new Card('C', "2"), 25);
        assertEquals(BlackjackStrategyLoader.ACTION_STAND,
                StrategyEngine.recommendAction(strategy, hard12, 4, -3, false, true));

        // 4. High-TC 16 vs 8 -> Hits at TC +6, Stands at TC +7 and +15
        assertEquals(BlackjackStrategyLoader.ACTION_HIT,
                StrategyEngine.recommendAction(strategy, threeCard16, 8, 6, false, true));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND,
                StrategyEngine.recommendAction(strategy, threeCard16, 8, 7, false, true));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND,
                StrategyEngine.recommendAction(strategy, threeCard16, 8, 15, false, true));

        // 5. Soft 19 (A,8) vs 4 -> Stands at TC +2, Doubles at TC +3 (and 3-card Soft 19 falls back to Ds Stand in trainer)
        Hand soft19 = new Hand(new Card('H', "A"), new Card('C', "8"), 25);
        assertEquals("S", StrategyEngine.recommendOptimalMove(strategy, cfg, soft19, 1, 4, 2, 50));
        assertEquals("D", StrategyEngine.recommendOptimalMove(strategy, cfg, soft19, 1, 4, 3, 50));
        Hand threeCardSoft19 = new Hand(new Card('H', "A"), new Card('C', "5"), 25);
        threeCardSoft19.hit(new Card('D', "3"));
        assertEquals("S", StrategyEngine.recommendOptimalMove(strategy, cfg, threeCardSoft19, 1, 4, 4, 50),
                "3-card Soft 19 double deviation must fall back to Stand (Ds), not Hit");

        // 6. Pair 9,9 vs 7 -> Stands at TC +2, Splits at TC +3, while Hard 18 (10+8) vs 7 ALWAYS Stands!
        Hand pair9 = new Hand(new Card('H', "9"), new Card('C', "9"), 25);
        Hand hard18 = new Hand(new Card('H', "10"), new Card('C', "8"), 25);
        assertEquals(BlackjackStrategyLoader.ACTION_STAND,
                StrategyEngine.recommendAction(strategy, pair9, 7, 2, true, true));
        assertEquals(BlackjackStrategyLoader.ACTION_SPLIT,
                StrategyEngine.recommendAction(strategy, pair9, 7, 3, true, true));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND,
                StrategyEngine.recommendAction(strategy, hard18, 7, 5, false, true));

        // 7. Pair 8,8 vs 10 NOSPLIT at TC >= +2 falls through to Surrender 16 vs 10!
        Hand pair8 = new Hand(new Card('H', "8"), new Card('C', "8"), 100);
        assertEquals("SPLIT", StrategyEngine.recommendOptimalMove(strategy, cfg, pair8, 1, 10, 1, 50));
        assertEquals("SURR", StrategyEngine.recommendOptimalMove(strategy, cfg, pair8, 1, 10, 2, 50));

        // 8. Fab 4 Surrender: 14 vs 10 surrenders at TC >= +3 for counting bot, NEVER for casual DummyBot;
        //    15 vs 10 suppresses surrender at TC = -1 for counting bot, while DummyBot still surrenders via Basic Strategy!
        ArrayList<BlackjackBot> seats = new ArrayList<>(List.of(counter, dummy));
        Dealer dealer = new Dealer(seats, cfg);
        ArrayList<Card> stacked = new ArrayList<>(56);
        for (int i = 0; i < 52; i++) stacked.add(new Card('C', "8"));
        // Top of shoe (drawn LIFO): three low cards (+3 RC -> TC +3 with 52 cards left), then four high cards (-4 -> RC -1 -> TC -1)
        stacked.add(new Card('H', "10"));
        stacked.add(new Card('S', "K"));
        stacked.add(new Card('D', "Q"));
        stacked.add(new Card('C', "J"));
        stacked.add(new Card('H', "2"));
        stacked.add(new Card('S', "3"));
        stacked.add(new Card('D', "4"));
        dealer.getDeck().resetWithCards(stacked);
        dealer.setHandWithUnrevealedHole(new Card('S', "10"), new Card('D', "7"));

        // Draw 3 low cards -> runningCount = +3, 56 cards left -> TC = +2? Wait: use 48 filler cards so 52 cards left!
        stacked.clear();
        for (int i = 0; i < 48; i++) stacked.add(new Card('C', "8"));
        stacked.add(new Card('H', "10"));
        stacked.add(new Card('S', "K"));
        stacked.add(new Card('D', "Q"));
        stacked.add(new Card('C', "J"));
        stacked.add(new Card('H', "2"));
        stacked.add(new Card('S', "3"));
        stacked.add(new Card('D', "4"));
        dealer.getDeck().resetWithCards(stacked);
        // Draw 3 low cards (+1 each) -> RC = +3, 52 cards left (1.0 deck) -> TC = +3
        dealer.takeCard();
        dealer.takeCard();
        dealer.takeCard();
        assertEquals(3, dealer.getTrueCount());

        counter.addHand(new Hand(new Card('H', "10"), new Card('D', "4"), 100));
        dummy.addHand(new Hand(new Card('H', "10"), new Card('D', "4"), 100));
        counter.checkSurrender(dealer);
        dummy.checkSurrender(dealer);
        assertTrue(counter.getHands().isEmpty(), "Counting bot must surrender 14 vs 10 at TC +3 (Fab 4)");
        assertEquals(1, dummy.getHands().size(), "Casual DummyBot must NOT use Fab 4 surrender deviations");

        // Draw 4 high cards (-1 each) -> RC = -1, 48 cards left (~0.923 decks) -> TC = floor(-1 / 0.923) = -2 (< 0)
        counter.finishRound();
        dummy.finishRound();
        dealer.takeCard();
        dealer.takeCard();
        dealer.takeCard();
        dealer.takeCard();
        assertTrue(dealer.getTrueCount() < 0);
        counter.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        dummy.addHand(new Hand(new Card('H', "10"), new Card('D', "5"), 100));
        counter.checkSurrender(dealer);
        dummy.checkSurrender(dealer);
        assertEquals(1, counter.getHands().size(), "Counting bot must NOT surrender 15 vs 10 at TC < 0 (Fab 4 NOSURR)");
        assertTrue(dummy.getHands().isEmpty(), "Casual DummyBot still surrenders 15 vs 10 per Basic Strategy");
    }

    @Test
    void testNoDeviationsAndRuleOverlaysOnSoftAndCustomDoubleDeviations() {
        // 1. DeviationSet.NONE disables all play, pair, surrender, and insurance deviations
        GameConfig noneCfg = GameConfig.builder()
                .lateSurrender(true)
                .deviations(DeviationSet.NONE)
                .build();
        BlackjackStrategyLoader noneLoader = BlackjackStrategyLoader.forConfig(noneCfg);
        assertTrue(noneLoader.getActiveDeviations().isEmpty());
        assertFalse(noneLoader.shouldTakeInsuranceFast(10));
        assertFalse(CountingPolicy.INSTANCE.takeInsurance(noneCfg, 10));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, noneLoader.lookupHardDeviationFast(10, 16, 5));

        // 2. --double-on 10-11 downgrades Soft 19 double deviation to Stand (Ds), Soft 17 double deviation to Hit (Dh),
        //    and custom Hard 8 double deviation to Hit!
        DeviationSet doubleDevs = DeviationSet.NONE.withInlineSpecs(List.of(
                "A,8v4:3+:D",
                "A,6v2:1+:D",
                "8v6:2+:D",
                "10v10:4+:D"
        ));
        GameConfig restricted = GameConfig.builder()
                .doubleRule(GameConfig.DoubleRule.TEN_TO_ELEVEN)
                .countingSystem(CountingSystem.KO)
                .deviations(doubleDevs)
                .build();
        BlackjackStrategyLoader restrictedLoader = BlackjackStrategyLoader.forConfig(restricted);

        assertEquals(BlackjackStrategyLoader.ACTION_STAND, restrictedLoader.lookupSoftDeviationFast(4, 8, 3),
                "Soft 19 (A,8) double deviation must downgrade to Stand under --double-on 10-11");
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, restrictedLoader.lookupSoftDeviationFast(2, 6, 1),
                "Soft 17 (A,6) double deviation must downgrade to Hit under --double-on 10-11");
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, restrictedLoader.lookupHardDeviationFast(6, 8, 2),
                "Custom Hard 8 double deviation must downgrade to Hit under --double-on 10-11");
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, restrictedLoader.lookupHardDeviationFast(10, 10, 4),
                "Hard 10 double deviation remains permitted under --double-on 10-11");
    }

    @Test
    void testUserDeviationStoreSeparateStorageClashResolutionAndCleanClear(@TempDir Path tempDir) {
        Path userFile = tempDir.resolve("separate/user-deviations.deviations");
        UserDeviationStore store = new UserDeviationStore(userFile);
        assertFalse(store.exists());
        assertTrue(store.loadDirectives().isEmpty());

        // 1. Add user deviations that BOTH add new plays and clash with standard Illustrious 18
        //    (same direction threshold clash, opposite direction clash, action clash, pair clash, insurance clash)
        store.addSpecs(List.of(
                "16v10 >= 2 : S",        // Clashes with standard 16v10 >= 0 : S (threshold clash)
                "12v4 >= 2 : S",         // Clashes with standard 12v4 < 0 : H (opposite direction clash!)
                "15v10 >= 4 : D",        // Clashes with standard 15v10 >= 4 : S (action clash)
                "10,10v6 >= 6 : SPLIT",  // Clashes with standard 10,10v6 >= 4 : SPLIT (pair clash)
                "INS >= 4",              // Clashes with standard INS >= 3 (insurance clash)
                "16v8 >= 7 : S"          // Brand-new user deviation not in standard i18
        ));
        assertTrue(store.exists(), "User deviations must be persisted in their own separate file");
        assertEquals(6, store.listCanonicalEntries().size());

        // 2. Layer user store over standard i18: user deviations must win EVERY clash
        DeviationSet merged = DeviationSet.defaultSet().withUserStore(store);
        GameConfig cfg = GameConfig.builder().hitSoft17(false).deviations(merged).build();
        BlackjackStrategyLoader loader = BlackjackStrategyLoader.forConfig(cfg);

        // 16v10: standard >=0 replaced by user >=2
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupHardDeviationFast(10, 16, 0));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupHardDeviationFast(10, 16, 1));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(10, 16, 2));

        // 12v4: standard <0:H completely replaced by user >=2:S (must NOT hit at TC -1!)
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupHardDeviationFast(4, 12, -1),
                "User deviation on 12v4 must replace clashing standard opposite-direction 12v4<0:H");
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(4, 12, 2));

        // 15v10: user action DOUBLE replaces standard STAND
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(10, 15, 4));

        // 10,10v6: user threshold >=6 replaces standard >=4
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, loader.lookupPairDeviationFast(6, 10, 4));
        assertEquals(BlackjackStrategyLoader.ACTION_SPLIT, loader.lookupPairDeviationFast(6, 10, 6));

        // INS: user >=4 replaces standard >=3
        assertFalse(loader.shouldTakeInsuranceFast(3));
        assertTrue(loader.shouldTakeInsuranceFast(4));

        // Brand-new user deviation active alongside untouched non-clashing standard deviations (e.g. 9v2>=1:D)
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, loader.lookupHardDeviationFast(8, 16, 7));
        assertEquals(BlackjackStrategyLoader.ACTION_DOUBLE, loader.lookupHardDeviationFast(2, 9, 1));

        // 3. Updating an existing user rule deduplicates in the user file (no duplicate lines)
        store.addSpecs(List.of("16v10 >= 3 : S"));
        assertEquals(6, store.listCanonicalEntries().size());
        BlackjackStrategyLoader updatedLoader = BlackjackStrategyLoader.forConfig(
                GameConfig.builder().deviations(DeviationSet.defaultSet().withUserStore(store)).build());
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, updatedLoader.lookupHardDeviationFast(10, 16, 2));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, updatedLoader.lookupHardDeviationFast(10, 16, 3));

        // 4. Removing one target reverts only that target to standard without touching other user rules
        assertEquals(1, store.removeTargets(List.of("16v10")));
        BlackjackStrategyLoader afterRemove = BlackjackStrategyLoader.forConfig(
                GameConfig.builder().deviations(DeviationSet.defaultSet().withUserStore(store)).build());
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, afterRemove.lookupHardDeviationFast(10, 16, 0),
                "Removing 16v10 from user store must restore standard 16v10>=0:S");
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, afterRemove.lookupHardDeviationFast(8, 16, 7),
                "Other user deviations must remain intact");

        // 5. Clearing all user deviations deletes the user file and leaves standard deviations 100% untouched
        assertTrue(store.clear());
        assertFalse(store.exists());
        assertFalse(store.clear(), "Clearing an already empty store returns false cleanly");

        BlackjackStrategyLoader restored = BlackjackStrategyLoader.forConfig(
                GameConfig.builder().deviations(DeviationSet.defaultSet().withUserStore(store)).build());
        assertEquals(18, restored.getActiveDeviations().size());
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, restored.lookupHardDeviationFast(10, 16, 0));
        assertEquals(BlackjackStrategyLoader.ACTION_HIT, restored.lookupHardDeviationFast(4, 12, -1));
        assertEquals(BlackjackStrategyLoader.ACTION_STAND, restored.lookupHardDeviationFast(10, 15, 4));
        assertEquals(BlackjackStrategyLoader.ACTION_SPLIT, restored.lookupPairDeviationFast(6, 10, 4));
        assertTrue(restored.shouldTakeInsuranceFast(3));
        assertEquals(BlackjackStrategyLoader.ACTION_NONE, restored.lookupHardDeviationFast(8, 16, 7));
    }
}
