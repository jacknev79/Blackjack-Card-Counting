package com.blackjack.engine;

import com.blackjack.config.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class DealerTest {
    private Dealer dealer;
    private ArrayList<BlackjackBot> players;
    private GameConfig config;

    @BeforeEach
    void setUp() {
        config = new GameConfig(1, 0, 0, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(config);
        players = new ArrayList<>();
        players.add(new BlackjackBot(1));
        dealer = new Dealer(players, config);
    }

    private void stackDeckBackwards(Card... cards) {
        dealer.stackDeck(cards);
    }

    private void stackDeckWithNeutralFiller(Dealer target, int fillerCount, Card... topCardsInDrawOrder) {
        target.stackDeckWithFiller(fillerCount, new Card('C', "8"), topCardsInDrawOrder);
    }

    @Test
    void testDealDistributesCardsCorrectly() {
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "9"),
                new Card('S', "8"), new Card('D', "8")
        );

        dealer.deal();

        assertEquals(19, dealer.getHand().getScore(), "Dealer should have 19");
        assertEquals("10", dealer.getHand().getCard().getRankLabel(), "Dealer upcard should be 10");
        assertEquals(16, players.get(0).getHands().get(0).getScore(), "Player should have 16");
    }

    @Test
    void testCardCountingLogic() {
        dealer.setDeckCards(List.of(
                new Card('H', "A"),
                new Card('S', "K"),
                new Card('C', "8"),
                new Card('D', "2"),
                new Card('H', "6")
        ));

        while (dealer.getCardsRemaining() > 0) {
            dealer.takeCard();
        }

        assertEquals(0, dealer.getRunningCount(), "Running count should equal 0");
    }

    @Test
    void testIsSoft() {
        dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "6"), 0));
        assertTrue(dealer.isSoft(), "A + 6 is a soft 17");

        dealer.getHand().hit(new Card('D', "10"));
        assertFalse(dealer.isSoft(), "A + 6 + 10 is a hard 17");
    }

    @Test
    void testDealerHitsSoft17() {
        dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "6"), 0));
        stackDeckBackwards(new Card('C', "2"));

        int finalScore = dealer.play();

        assertEquals(19, finalScore, "Dealer should hit soft 17 and get 19");
    }

    @Test
    void testDealerStandsHard17() {
        dealer.setHand(new Hand(new Card('H', "10"), new Card('S', "7"), 0));
        stackDeckBackwards(new Card('C', "2"));

        int finalScore = dealer.play();

        assertEquals(17, finalScore, "Dealer should stand on hard 17");
        assertTrue(dealer.getCardsRemaining() > 0, "Deck should not be empty, dealer stood");
    }

    @Test
    void testHasBlackjack() {
        dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "K"), 0));
        assertTrue(dealer.hasBlackjack(), "A + K is Blackjack");

        dealer.setHand(new Hand(new Card('H', "10"), new Card('S', "10"), 0));
        assertFalse(dealer.hasBlackjack(), "10 + 10 is 20, not Blackjack");
    }

    @Test
    void testHoleCardNotCountedUntilRevealedAndBetsUsePreDealCount() {
        stackDeckWithNeutralFiller(dealer, 52,
                new Card('H', "2"), new Card('S', "K"),
                new Card('C', "3"), new Card('D', "4")
        );

        dealer.setRunningCount(0);
        dealer.deal();

        assertEquals(25, players.getFirst().getBet(), "Player must size bet before round cards are dealt");
        assertEquals(3, dealer.getRunningCount(), "Unrevealed dealer hole card must not be included in runningCount");

        dealer.revealHoleCard();
        assertEquals(2, dealer.getRunningCount(), "Revealing dealer hole card K (-1) updates runningCount to +2");
    }

    @Test
    void testTrueCountUsesFloatingPointDecksRemaining() {
        stackDeckWithNeutralFiller(dealer, 103);
        dealer.setRunningCount(3);
        assertEquals(1, dealer.getTrueCount(), "103 cards (~1.98 decks) with RC +3 should yield TC 1, not 3");

        stackDeckWithNeutralFiller(dealer, 26);
        dealer.setRunningCount(3);
        assertEquals(6, dealer.getTrueCount(), "26 cards (0.5 decks) with RC +3 should yield TC 6");
    }

    @Test
    void testEarlySurrenderedPlayerDoesNotTakeInsurance() {
        GameConfig earlySurrConfig = new GameConfig(1, 0, 0, 1, 1, true, false, true);
        BlackjackStrategyLoader.initialize(earlySurrConfig);
        BlackjackBot bot = new BlackjackBot(1);
        Dealer d = new Dealer(List.of(bot), earlySurrConfig);

        stackDeckWithNeutralFiller(d, 48,
                new Card('H', "A"), new Card('C', "5"),
                new Card('S', "10"), new Card('D', "6")
        );
        d.setRunningCount(10);

        d.deal();

        assertEquals(-500.0, bot.getWinnings(), 1e-9, "Early surrendered player must not buy or lose insurance");
    }

    @Test
    void testDealerStandsOnSoft17WhenS17Configured() {
        GameConfig s17Config = new GameConfig(1, 0, 0, 1, 1, false, true, false);
        BlackjackStrategyLoader.initialize(s17Config);
        Dealer s17Dealer = new Dealer(players, s17Config);

        s17Dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "6"), 0));
        s17Dealer.stackDeck(new Card('C', "2"));

        int finalScore = s17Dealer.play();
        assertEquals(17, finalScore, "S17 dealer must stand on initial Soft 17");
        assertEquals(1, s17Dealer.getCardsRemaining(), "S17 dealer must not draw a card on Soft 17");

        s17Dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "5"), 0));
        s17Dealer.stackDeck(new Card('C', "A"), new Card('D', "3"));

        int hitToSoft17Score = s17Dealer.play();
        assertEquals(17, hitToSoft17Score, "S17 dealer hitting Soft 16 to Soft 17 must stand");
        assertTrue(s17Dealer.isSoft(), "A + 5 + A is still Soft 17");
        assertEquals(1, s17Dealer.getCardsRemaining(), "Only one card should have been drawn");
    }

    @Test
    void testDealerHitsSoft17MultipleTimesWhenH17Configured() {
        dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "6"), 0));
        stackDeckBackwards(new Card('C', "5"), new Card('D', "7"));

        int finalScore = dealer.play();
        assertEquals(19, finalScore, "H17 dealer must hit Soft 17, convert to Hard 12, and hit to 19");
        assertFalse(dealer.isSoft(), "Final hand A + 6 + 5 + 7 is Hard 19");
        assertEquals(0, dealer.getCardsRemaining(), "Both stacked cards should have been drawn");
    }

    @Test
    void testWinningInsurancePaysFullBetAndImmediatelyRevealsHoleCard() {
        stackDeckWithNeutralFiller(dealer, 48,
                new Card('H', "A"), new Card('C', "K"),
                new Card('S', "5"), new Card('D', "6")
        );
        dealer.setRunningCount(4);

        dealer.deal();

        BlackjackBot bot = players.getFirst();
        assertEquals(400, bot.getBet(), "Pre-deal TC +4 sets bet to 400");
        assertEquals(400.0, bot.getWinnings(), 1e-9, "Winning insurance against dealer Blackjack pays +1.0 * bet");
        assertTrue(dealer.hasBlackjack(), "Dealer has A + K Blackjack");

        assertEquals(4, dealer.getRunningCount(), "Dealer hole card K (-1) must be immediately counted when dealer has Blackjack");
        dealer.revealHoleCard();
        assertEquals(4, dealer.getRunningCount(), "Subsequent revealHoleCard() must not double-count hole card");
    }

    @Test
    void testLosingInsuranceDeductsHalfBetIncludingFractionalAmountOnMinimumBet() {
        stackDeckWithNeutralFiller(dealer, 13,
                new Card('H', "A"), new Card('C', "5"),
                new Card('S', "2"), new Card('D', "3")
        );
        dealer.setRunningCount(0);

        dealer.deal();

        BlackjackBot bot = players.getFirst();
        assertEquals(25, bot.getBet(), "Pre-deal TC 0 must produce $25 minimum bet");
        assertFalse(dealer.hasBlackjack(), "Dealer A + 5 is Soft 16, not Blackjack");
        assertEquals(-12.5, bot.getWinnings(), 1e-9, "Losing insurance on $25 bet must deduct exact fractional $12.50");

        assertEquals(1, dealer.getRunningCount(), "Hole card must remain uncounted when dealer lacks Blackjack");
        dealer.revealHoleCard();
        assertEquals(2, dealer.getRunningCount(), "Revealing hole card 5 (+1) increments runningCount to +2");
    }

    @Test
    void testDecliningInsuranceWhenTrueCountBelowThree() {
        stackDeckWithNeutralFiller(dealer, 48,
                new Card('H', "A"), new Card('C', "K"),
                new Card('S', "6"), new Card('D', "8")
        );
        dealer.setRunningCount(2);

        dealer.deal();

        BlackjackBot bot = players.getFirst();
        assertEquals(200, bot.getBet());
        assertTrue(dealer.hasBlackjack());
        assertEquals(0.0, bot.getWinnings(), 1e-9, "Bot must decline insurance when TC < 3 even if dealer has Blackjack");
    }

    @Test
    void testDealerTenUpBlackjackDoesNotOfferInsuranceButStillRevealsHoleAce() {
        stackDeckWithNeutralFiller(dealer, 48,
                new Card('H', "10"), new Card('C', "A"),
                new Card('S', "5"), new Card('D', "6")
        );
        dealer.setRunningCount(6);

        dealer.deal();

        assertEquals(0.0, players.getFirst().getWinnings(), 1e-9, "Insurance is never offered on a 10 upcard");
        assertTrue(dealer.hasBlackjack(), "10 + A is still dealer Blackjack");
        assertEquals(6, dealer.getRunningCount(), "Dealer hole Ace must be revealed immediately on 10-up Blackjack");
    }

    @Test
    void testProcessLateSurrenderPhaseTriggersWhenEnabledAndDealerLacksBlackjack() {
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "7"),
                new Card('S', "10"), new Card('D', "6")
        );

        dealer.deal();
        BlackjackBot bot = players.getFirst();
        assertEquals(1, bot.getHands().size());

        dealer.processLateSurrenderPhase();

        assertTrue(bot.getHands().isEmpty());
        assertEquals(-12.5, bot.getWinnings(), 1e-9);
    }

    @Test
    void testProcessLateSurrenderPhaseBlockedWhenDealerHasBlackjack() {
        stackDeckBackwards(
                new Card('H', "10"), new Card('C', "A"),
                new Card('S', "10"), new Card('D', "6")
        );

        dealer.deal();
        dealer.processLateSurrenderPhase();

        BlackjackBot bot = players.getFirst();
        assertEquals(1, bot.getHands().size());
        assertEquals(0.0, bot.getWinnings(), 1e-9);
    }

    @Test
    void testProcessLateSurrenderPhaseNoOpWhenLateSurrenderDisabled() {
        GameConfig noSurrConfig = new GameConfig(1, 0, 0, 1, 1, false, false, true);
        BlackjackStrategyLoader.initialize(noSurrConfig);
        BlackjackBot bot = new BlackjackBot(1);
        Dealer noSurrDealer = new Dealer(List.of(bot), noSurrConfig);

        noSurrDealer.stackDeck(
                new Card('H', "10"), new Card('C', "7"),
                new Card('S', "10"), new Card('D', "6")
        );

        noSurrDealer.deal();
        noSurrDealer.processLateSurrenderPhase();

        assertEquals(1, bot.getHands().size());
        assertEquals(0.0, bot.getWinnings(), 1e-9);
    }

    @Test
    void testDealWithEmptyOrInsufficientCardsHandlesGracefully() {
        dealer.clearDeck();
        dealer.deal();
        assertNull(dealer.getHand());
        assertTrue(players.getFirst().getHands().isEmpty());

        stackDeckBackwards(new Card('H', "10"));
        dealer.deal();
        assertNull(dealer.getHand());
        assertTrue(players.getFirst().getHands().isEmpty());

        stackDeckBackwards(new Card('H', "10"), new Card('C', "7"), new Card('S', "8"));
        dealer.deal();
        assertNotNull(dealer.getHand());
        assertEquals(17, dealer.getHand().getScore());
        assertTrue(players.getFirst().getHands().isEmpty());
    }

    @Test
    void testPlayAndTakeCardOnEmptyShoe() {
        dealer.clearDeck();
        dealer.setRunningCount(5);

        assertNull(dealer.takeCard());
        assertEquals(5, dealer.getRunningCount());

        dealer.setHand(new Hand(new Card('H', "10"), new Card('C', "4"), 0));
        int score = dealer.play();
        assertEquals(14, score);
    }

    @Test
    void testGetTrueCountEdgeCasesZeroCardsQuarterDeckFloorAndNegativeFloor() {
        dealer.clearDeck();
        dealer.setRunningCount(7);
        assertEquals(7, dealer.getTrueCount());
        dealer.setRunningCount(-4);
        assertEquals(-4, dealer.getTrueCount());

        stackDeckWithNeutralFiller(dealer, 5);
        dealer.setRunningCount(2);
        assertEquals(8, dealer.getTrueCount());
        dealer.setRunningCount(-1);
        assertEquals(-4, dealer.getTrueCount());

        stackDeckWithNeutralFiller(dealer, 104);
        dealer.setRunningCount(-1);
        assertEquals(-1, dealer.getTrueCount());

        dealer.setRunningCount(-3);
        assertEquals(-2, dealer.getTrueCount());
    }

    @Test
    void testRevealHoleCardIdempotencyAndDefensivePlayersAccessors() {
        dealer.setHand(null);
        dealer.setRunningCount(0);
        assertDoesNotThrow(() -> dealer.revealHoleCard());
        assertFalse(dealer.isSoft());
        assertFalse(dealer.hasBlackjack());

        stackDeckBackwards(
                new Card('H', "6"), new Card('C', "K"),
                new Card('S', "8"), new Card('D', "9")
        );
        dealer.setRunningCount(0);
        dealer.deal();

        assertEquals(6, dealer.upCard());
        assertEquals(players, dealer.getPlayers());
        assertThrows(UnsupportedOperationException.class, () -> dealer.getPlayers().clear(),
                "Dealer.getPlayers() must return an unmodifiable view");
        assertEquals(1, dealer.getRunningCount());

        dealer.revealHoleCard();
        assertEquals(0, dealer.getRunningCount());

        dealer.revealHoleCard();
        dealer.revealHoleCard();
        assertEquals(0, dealer.getRunningCount());

        dealer.setHand(new Hand(new Card('H', "7"), new Card('C', "7"), 0));
        dealer.getHand().hit(new Card('D', "7"));
        assertEquals(21, dealer.getHand().getScore());
        assertFalse(dealer.hasBlackjack());
    }

    @Test
    void testMultiPlayerEarlySurrenderAndInsuranceMixWithDealerBlackjackAndNoBlackjack() {
        GameConfig earlySurrConfig = new GameConfig(2, 1, 0, 1, 1, true, false, true);
        BlackjackStrategyLoader.initialize(earlySurrConfig);

        BlackjackBot surrenderingBot = new BlackjackBot(1);
        BlackjackBot insuredBot = new BlackjackBot(2);
        DummyBot uninsuredDummy = new DummyBot(-1, new Random(1L), 0.0);

        Dealer multiDealer = new Dealer(List.of(surrenderingBot, insuredBot, uninsuredDummy), earlySurrConfig);

        stackDeckWithNeutralFiller(multiDealer, 44,
                new Card('H', "A"), new Card('C', "K"),
                new Card('S', "10"), new Card('D', "6"),
                new Card('S', "2"), new Card('D', "3"),
                new Card('S', "5"), new Card('D', "4")
        );
        multiDealer.setRunningCount(4);

        multiDealer.deal();

        assertTrue(surrenderingBot.getHands().isEmpty());
        assertEquals(-200.0, surrenderingBot.getWinnings(), 1e-9);
        assertEquals(1, insuredBot.getHands().size());
        assertEquals(400.0, insuredBot.getWinnings(), 1e-9);
        assertEquals(1, uninsuredDummy.getHands().size());
        assertEquals(0.0, uninsuredDummy.getWinnings(), 1e-9);

        surrenderingBot.finishRound();
        insuredBot.finishRound();
        uninsuredDummy.finishRound();
        surrenderingBot.resetWinnings();
        insuredBot.resetWinnings();
        uninsuredDummy.resetWinnings();

        stackDeckWithNeutralFiller(multiDealer, 44,
                new Card('H', "A"), new Card('C', "5"),
                new Card('S', "10"), new Card('D', "6"),
                new Card('S', "2"), new Card('D', "3"),
                new Card('S', "5"), new Card('D', "4")
        );
        multiDealer.setRunningCount(4);

        multiDealer.deal();

        assertTrue(surrenderingBot.getHands().isEmpty());
        assertEquals(-200.0, surrenderingBot.getWinnings(), 1e-9);
        assertEquals(-200.0, insuredBot.getWinnings(), 1e-9);
        assertEquals(0.0, uninsuredDummy.getWinnings(), 1e-9);
    }

    @Test
    void testMultiPlayerLateSurrenderMixAndAceUpNoInsuranceNoBlackjack() {
        GameConfig lateSurrConfig = new GameConfig(2, 1, 0, 1, 1, false, true, true);
        BlackjackStrategyLoader.initialize(lateSurrConfig);

        BlackjackBot surrenderBot = new BlackjackBot(1);
        BlackjackBot splitPairBot = new BlackjackBot(2);
        Random declineInsuranceSkipSurrender = new Random(1L) {
            private int doubleCalls = 0;

            @Override
            public double nextDouble() {
                return (doubleCalls++ == 0) ? 0.9 : 0.1;
            }
        };
        DummyBot nonSurrenderDummy = new DummyBot(-1, declineInsuranceSkipSurrender, 1.0);

        Dealer multiDealer = new Dealer(List.of(surrenderBot, splitPairBot, nonSurrenderDummy), lateSurrConfig);

        stackDeckWithNeutralFiller(multiDealer, 44,
                new Card('H', "A"), new Card('C', "6"),
                new Card('S', "10"), new Card('D', "6"),
                new Card('S', "8"), new Card('D', "8"),
                new Card('S', "10"), new Card('D', "6")
        );
        multiDealer.setRunningCount(0);

        multiDealer.deal();
        assertEquals(0.0, surrenderBot.getWinnings(), 1e-9);
        assertEquals(0.0, splitPairBot.getWinnings(), 1e-9);
        assertEquals(0.0, nonSurrenderDummy.getWinnings(), 1e-9);

        multiDealer.processLateSurrenderPhase();

        assertTrue(surrenderBot.getHands().isEmpty());
        assertEquals(-12.5, surrenderBot.getWinnings(), 1e-9);
        assertEquals(1, splitPairBot.getHands().size());
        assertEquals(0.0, splitPairBot.getWinnings(), 1e-9);
        assertEquals(1, nonSurrenderDummy.getHands().size());
        assertEquals(0.0, nonSurrenderDummy.getWinnings(), 1e-9);
    }

    @Test
    void testDealerStandsAbove17AndPartialMultiPlayerDealBreaksCleanly() {
        dealer.setHand(new Hand(new Card('H', "10"), new Card('S', "8"), 0));
        stackDeckBackwards(new Card('C', "2"));
        assertEquals(18, dealer.play());
        assertEquals(1, dealer.getCardsRemaining());

        dealer.setHand(new Hand(new Card('H', "A"), new Card('S', "7"), 0));
        assertEquals(18, dealer.play());
        assertEquals(1, dealer.getCardsRemaining());

        BlackjackBot p1 = new BlackjackBot(1);
        BlackjackBot p2 = new BlackjackBot(2);
        Dealer twoPlayerDealer = new Dealer(List.of(p1, p2), config);
        twoPlayerDealer.stackDeck(
                new Card('H', "10"), new Card('C', "7"),
                new Card('S', "9"), new Card('D', "9")
        );
        twoPlayerDealer.deal();
        assertNotNull(twoPlayerDealer.getHand());
        assertEquals(1, p1.getHands().size());
        assertTrue(p2.getHands().isEmpty());

        dealer.setRunningCount(0);
        stackDeckBackwards(
                new Card('H', "J"), new Card('S', "Q"),
                new Card('C', "7"), new Card('D', "9"),
                new Card('H', "3"), new Card('S', "4"), new Card('C', "5")
        );
        while (dealer.getCardsRemaining() > 0) {
            dealer.takeCard();
        }
        assertEquals(1, dealer.getRunningCount());
    }

    @Test
    void testBurnCardsRemovesUnseenCardsWithoutChangingRunningCount() {
        GameConfig burnConfig = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                false, 0, false, false, false, GameConfig.DoubleRule.ANY, GameConfig.BlackjackPayout.THREE_TO_TWO, 3, false);
        BlackjackStrategyLoader.initialize(burnConfig);
        Dealer burnDealer = new Dealer(players, burnConfig);

        assertEquals(101, burnDealer.getCardsRemaining());
        assertEquals(0, burnDealer.getRunningCount());

        burnDealer.setRunningCount(5);
        burnDealer.resetShoeForCsm();
        assertEquals(101, burnDealer.getCardsRemaining());
        assertEquals(0, burnDealer.getRunningCount());
    }
}
