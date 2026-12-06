import java.util.ArrayList;
import java.util.Scanner;

public class Player {
    protected static Scanner inp = new Scanner(System.in);
    ArrayList<Hand> hands;
    double winnings;
    String name;
    int bet;

    @Override
    public String toString() {
        return "Player{" +
                "name='" + name + '\'' +
                ", winnings=" + winnings +
                ", hand=" + hands +
                '}';
    }

    public Player(String name) {
        this.winnings = 0;
        this.name = name;
        this.hands = new ArrayList<>();
    }

    void play(Dealer dealer) {
        if (!hands.isEmpty() && hasBlackjack(hands.getFirst())){
            System.out.println("BlackJack! Hand wins!");
            return;
        }
        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);
            System.out.println("Your hand is: " + hand);
            while (hand.getScore() < 21 && !hand.isSplitAces()) {
                System.out.println(this.name + " Please enter your next move:");
                String move = inp.next();
                move = move.toLowerCase();
                //NB may have to change to if to take adv. of break statement

                if (move.equals("stand") || move.equals("stick")) {
                    break;
                } else if (move.equals("hit")) {
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                } else if (move.equals("double") && hand.getHand().size() == 2 && !hand.isFromSplit()){
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                    hand.bet *= 2;
                    break;
                } else if (move.equals("split")
                        && hand.getCard() != null
                        && hand.getHole() != null
                        && hand.getHand().size() == 2
                        && !hand.isSplitAces()
                        && hand.getCard().getRank() == hand.getHole().getRank()
                        && dealer.deck.getDeck().size() >= 2) {//creates a new hand with card1 = this.holecard and
                    //card2 = arg2. arg3 = replacement card for this.holecard.
                    //new card is then appended to hands list.
                    split(hand, dealer.takeCard(), dealer.takeCard());
                }
                else{
                    System.out.println("Please enter a valid move!");
                }
                System.out.println("Your hand is: " + hand);
            }
        }
    }

    public boolean takeInsurance(int unused) {
        System.out.println(this.name + "Would you like Insurance? y/n");
        String check = inp.next();
        return check.equalsIgnoreCase("y");
    }

    public boolean hasBlackjack(Hand hand){
        return hand.getScore() == 21 && hand.getHand().size() == 2 && !hand.isFromSplit();
    }
    public void split(Hand hand, Card card, Card holeCard){
        if (card == null || holeCard == null) return;
        boolean splittingAces = hand.getCard() != null && hand.getCard().getRank() == 1;
        Hand newHand = new Hand(hand.getHole(), card, hand.getBet());
        newHand.setFromSplit(true);
        newHand.setSplitAces(splittingAces);
        hand.replaceHoleCard(holeCard);
        hand.setFromSplit(true);
        hand.setSplitAces(splittingAces);
        this.hands.add(newHand);
    }

    public void addHand(Hand hand){
        this.hands.add(hand);
    }

    public void finishRound() { this.hands.clear();}

    public double getWinnings() {
        return winnings;
    }

    public ArrayList<Hand> getHands() {
        return hands;
    }

    public String getName() {
        return name;
    }

    public int enterBet(int unused) {
        return inp.nextInt();
    }

    public int getBet() {
        return bet;
    }

    public void setBet(int bet) {
        this.bet = bet;
    }
}
