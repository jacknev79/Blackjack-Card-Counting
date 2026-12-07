import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

public class Deck {
    ArrayList<Card> deck = new ArrayList<>();

    @Override
    public String toString() {
        return deck.toString();
    }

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

    public Deck(int shoeSize) {
        this(shoeSize, null);
    }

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
    public ArrayList<Card> getDeck() {
        return deck;
    }
}
