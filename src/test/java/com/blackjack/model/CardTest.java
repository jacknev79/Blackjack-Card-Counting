package com.blackjack.model;

import com.blackjack.cli.*;
import com.blackjack.config.*;
import com.blackjack.engine.*;
import com.blackjack.model.*;
import com.blackjack.strategy.*;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class CardTest {

    @Test
    void testNumberRanksReturnNumericValues() {
        for (int n = 2; n <= 10; n++) {
            Card card = new Card('S', String.valueOf(n));
            assertEquals(n, card.getRank(), "Rank string \"" + n + "\" should have numeric value " + n);
        }
    }

    @Test
    void testFaceCardsReturnTen() {
        assertEquals(10, new Card('H', "J").getRank(), "Jack should have rank value 10");
        assertEquals(10, new Card('D', "Q").getRank(), "Queen should have rank value 10");
        assertEquals(10, new Card('C', "K").getRank(), "King should have rank value 10");
    }

    @Test
    void testAceReturnsOne() {
        assertEquals(1, new Card('S', "A").getRank(), "Ace should have base rank value 1");
    }

    @Test
    void testUnknownOrInvalidRankStringsReturnZero() {
        assertEquals(0, new Card('S', "").getRank(), "Empty rank string should return 0");
        assertEquals(0, new Card('H', "1").getRank(), "\"1\" is not a valid rank label and should return 0");
        assertEquals(0, new Card('D', "11").getRank(), "\"11\" should return 0");
        assertEquals(0, new Card('C', "0").getRank(), "\"0\" should return 0");
        assertEquals(0, new Card('S', "a").getRank(), "Lowercase \"a\" should return 0");
        assertEquals(0, new Card('H', "k").getRank(), "Lowercase \"k\" should return 0");
        assertEquals(0, new Card('D', "Joker").getRank(), "Unknown rank \"Joker\" should return 0");
    }

    @Test
    void testNullRankThrowsNullPointerOnGetRank() {
        Card nullRankCard = new Card('S', null);
        assertThrows(NullPointerException.class, nullRankCard::getRank);
    }

    @Test
    void testGetSuitAndToString() {
        Card aceSpades = new Card('S', "A");
        Card tenHearts = new Card('H', "10");
        Card queenDiamonds = new Card('D', "Q");
        Card twoClubs = new Card('C', "2");

        assertEquals('S', aceSpades.getSuit());
        assertEquals('H', tenHearts.getSuit());
        assertEquals('D', queenDiamonds.getSuit());
        assertEquals('C', twoClubs.getSuit());

        assertEquals("AS", aceSpades.toString());
        assertEquals("10H", tenHearts.toString());
        assertEquals("QD", queenDiamonds.toString());
        assertEquals("2C", twoClubs.toString());
    }

    @Test
    void testEqualsAndHashCodeContract() {
        Card c1 = new Card('S', "A");
        Card c2 = new Card('S', "A");
        Card c3 = new Card('S', "A");

        // Reflexive
        assertEquals(c1, c1);

        // Symmetric & hashCode consistency
        assertEquals(c1, c2);
        assertEquals(c2, c1);
        assertEquals(c1.hashCode(), c2.hashCode());

        // Transitive
        assertEquals(c2, c3);
        assertEquals(c1, c3);

        // Different suit
        assertNotEquals(c1, new Card('H', "A"));

        // Different rank
        assertNotEquals(c1, new Card('S', "K"));

        // Same numeric value (10) but different rank label ("10" vs "K") must NOT be equal
        Card tenSpades = new Card('S', "10");
        Card kingSpades = new Card('S', "K");
        assertEquals(tenSpades.getRank(), kingSpades.getRank());
        assertNotEquals(tenSpades, kingSpades, "10S and KS share numeric value 10 but are distinct cards");

        // Null rank handling in equals and hashCode
        Card nullRank1 = new Card('C', null);
        Card nullRank2 = new Card('C', null);
        assertEquals(nullRank1, nullRank2);
        assertEquals(nullRank1.hashCode(), nullRank2.hashCode());
        assertNotEquals(nullRank1, new Card('C', "A"));

        // Null and non-Card objects
        assertNotEquals(null, c1);
        assertFalse(c1.equals(null));
        assertFalse(c1.equals("AS"));
        assertFalse(c1.equals(1));
    }

    @Test
    void testGameConfigRecordAccessorsEqualityAndHashCode() {
        GameConfig config1 = new GameConfig(2, 3, 75.0, 6, 500, true, false, true);
        GameConfig config2 = new GameConfig(2, 3, 75.0, 6, 500, true, false, true);

        assertEquals(2, config1.numPlayers());
        assertEquals(3, config1.numDummy());
        assertEquals(75.0, config1.deckPenetrationPct());
        assertEquals(78, config1.cutCardThreshold(), "75% penetration on 6 decks (312 cards) leaves 78-card cut card");
        assertEquals(6, config1.shoeSize());
        assertEquals(500, config1.numGames());
        assertTrue(config1.earlySurrender());
        assertFalse(config1.lateSurrender());
        assertTrue(config1.hitSoft17());
        assertFalse(config1.doubleAfterSplit());
        assertEquals(0, config1.maxSplits());
        assertFalse(config1.resplitAces());
        assertFalse(config1.hitSplitAces());
        assertFalse(config1.strictRankSplit());
        assertEquals(GameConfig.DoubleRule.ANY, config1.doubleRule());
        assertEquals(GameConfig.BlackjackPayout.THREE_TO_TWO, config1.blackjackPayout());
        assertEquals(0, config1.burnCards());
        assertFalse(config1.csm());

        // Record equality & hashCode
        assertEquals(config1, config1);
        assertEquals(config1, config2);
        assertEquals(config1.hashCode(), config2.hashCode());
        assertNotNull(config1.toString());
        assertTrue(config1.toString().contains("shoeSize=6"));

        // Distinct components produce non-equal configs
        assertNotEquals(config1, new GameConfig(1, 3, 75.0, 6, 500, true, false, true));
        assertNotEquals(config1, new GameConfig(2, 0, 75.0, 6, 500, true, false, true));
        assertNotEquals(config1, new GameConfig(2, 3, 80.0, 6, 500, true, false, true));
        assertNotEquals(config1, new GameConfig(2, 3, 75.0, 8, 500, true, false, true));
        assertNotEquals(config1, new GameConfig(2, 3, 75.0, 6, 100, true, false, true));
        assertNotEquals(config1, new GameConfig(2, 3, 75.0, 6, 500, false, false, true));
        assertNotEquals(config1, new GameConfig(2, 3, 75.0, 6, 500, true, true, true));
        assertNotEquals(config1, new GameConfig(2, 3, 75.0, 6, 500, true, false, false));
        assertFalse(config1.equals(null));
        assertFalse(config1.equals("GameConfig"));

        // Enum parsers & null defaults in compact constructor
        assertEquals(GameConfig.DoubleRule.NINE_TO_ELEVEN, GameConfig.DoubleRule.fromCli("9-11"));
        assertEquals(GameConfig.DoubleRule.TEN_TO_ELEVEN, GameConfig.DoubleRule.fromCli("10-11"));
        assertEquals(GameConfig.DoubleRule.ANY, GameConfig.DoubleRule.fromCli("ANY"));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.DoubleRule.fromCli("8-11"));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.DoubleRule.fromCli(null));

        assertEquals(GameConfig.BlackjackPayout.THREE_TO_TWO, GameConfig.BlackjackPayout.fromCli("3:2"));
        assertEquals(GameConfig.BlackjackPayout.SIX_TO_FIVE, GameConfig.BlackjackPayout.fromCli("6:5"));
        assertEquals(GameConfig.BlackjackPayout.ONE_TO_ONE, GameConfig.BlackjackPayout.fromCli("1:1"));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BlackjackPayout.fromCli("2:1"));
        assertThrows(IllegalArgumentException.class, () -> GameConfig.BlackjackPayout.fromCli(null));

        GameConfig nullEnums = new GameConfig(1, 0, 75.0, 2, 1, false, false, false,
                true, 4, true, true, true, null, null, 1, true);
        assertEquals(GameConfig.DoubleRule.ANY, nullEnums.doubleRule());
        assertEquals(GameConfig.BlackjackPayout.THREE_TO_TWO, nullEnums.blackjackPayout());
    }
}
