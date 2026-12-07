import java.util.Objects;

/**
 * Represents a single playing card with a suit and rank.
 * <p>
 * Aces are assigned a base rank value of {@code 1}; when evaluating a hand,
 * {@link Hand} promotes one Ace by {@code +10} when the total does not exceed {@code 21}.
 */
public class Card {
    /** Single-character suit code ({@code 'C'}, {@code 'D'}, {@code 'S'}, or {@code 'H'}). */
    char suit;
    /** Face rank string ({@code "A"}, {@code "2"}..{@code "10"}, {@code "J"}, {@code "Q"}, or {@code "K"}). */
    String rank;

    /**
     * Returns the compact string representation of this card (e.g., {@code "AS"} or {@code "10H"}).
     *
     * @return the rank concatenated with the suit
     */
    @Override
    public String toString() {
        return rank + suit;
    }

    /**
     * Compares this card to another object for equality based on both suit and rank.
     *
     * @param o the object to compare with
     * @return {@code true} if {@code o} is a {@link Card} with the same suit and rank
     */
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Card card)) return false;
        return suit == card.suit && Objects.equals(rank, card.rank);
    }

    /**
     * Computes a hash code consistent with {@link #equals(Object)}.
     *
     * @return hash code derived from suit and rank
     */
    @Override
    public int hashCode() {
        return Objects.hash(suit, rank);
    }

    /**
     * Creates a new playing card with the given suit and rank.
     *
     * @param suit single-character suit identifier
     * @param rank card rank string
     */
    public Card(char suit, String rank) {
        this.suit = suit;
        this.rank = rank;
    }

    /**
     * Returns the Blackjack point value of this card's rank.
     * Ten-value cards ({@code "10"}, {@code "J"}, {@code "Q"}, {@code "K"}) return {@code 10},
     * Aces ({@code "A"}) return {@code 1}, numeric cards return their face value, and
     * unrecognized ranks return {@code 0}.
     *
     * @return Blackjack rank value ({@code 1}–{@code 10}, or {@code 0} if unknown)
     */
    public int getRank() {
        switch (this.rank){
            case "10", "J", "Q", "K":
                return 10;
            case "2":
                return 2;
            case "3":
                return 3;
            case "4":
                return 4;
            case "5":
                return 5;
            case "6":
                return 6;
            case "7":
                return 7;
            case "8":
                return 8;
            case "9":
                return 9;
            case "A":
                return 1;

        }
        return 0;
    }

    /**
     * Returns the suit character of this card.
     *
     * @return the suit character
     */
    public char getSuit() {
        return suit;
    }
}
