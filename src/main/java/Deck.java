import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Represents a multi-deck Blackjack shoe containing {@code shoeSize * 52} shuffled {@link Card}s.
 */
public class Deck {
    ArrayList<Card> deck = new ArrayList<>();

    /**
     * Returns the string representation of all remaining cards in the shoe.
     *
     * @return string representation of the underlying card list
     */
    @Override
    public String toString() {
        return deck.toString();
    }

    /**
     * Draws and removes the next card from the top (end) of the shoe.
     *
     * @return the drawn {@link Card}, or {@code null} if the shoe is empty
     */
    public Card takeCard(){
        if (deck.isEmpty()) return null;
        return deck.removeLast();
    }

    private void shuffle(){
        shuffle(null);
    }

    private void shuffle(Random random){
        Collections.shuffle(deck, random != null ? random : ThreadLocalRandom.current());
    }

    /**
     * Constructs and shuffles a shoe using {@link ThreadLocalRandom}.
     *
     * @param shoeSize number of standard 52-card decks in the shoe
     */
    public Deck(int shoeSize) {
        this(shoeSize, null);
    }

    /**
     * Constructs and shuffles a shoe using the supplied {@link Random} instance for deterministic runs.
     *
     * @param shoeSize number of standard 52-card decks in the shoe
     * @param random   optional RNG for shuffling; falls back to {@link ThreadLocalRandom#current()} if {@code null}
     */
    public Deck(int shoeSize, Random random) {
        for (int i = 0; i != shoeSize; i++){
            for (int j = 0; j != 4; j++){
                char suit = switch (j) {
                    case 0 -> 'C';
                    case 1 -> 'D';
                    case 2 -> 'S';
                    case 3 -> 'H';
                    default -> 0;
                };
                for (int n = 1; n < 14; n++){
                    String rank;
                    if (n == 11) rank = "J";
                    else if (n == 12) rank = "Q";
                    else if (n == 13) rank = "K";
                    else if (n == 1) rank = "A";
                    else {
                        rank = String.valueOf(n);
                    }
                    deck.add(new Card(suit, rank));
                }
            }
        }
        shuffle(random);
    }

    /**
     * Returns the mutable backing list of remaining cards in the shoe.
     *
     * @return list of remaining {@link Card}s
     */
    public ArrayList<Card> getDeck() {
        return deck;
    }
}
