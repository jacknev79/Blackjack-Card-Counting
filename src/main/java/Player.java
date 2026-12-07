import java.util.ArrayList;
import java.util.Objects;
import java.util.Scanner;

/**
 * Base class representing a Blackjack participant (human console player or automated bot).
 * Manages active {@link Hand}s, cumulative winnings, and shared rule checks for splitting and doubling.
 */
public class Player {
    /** Shared console input scanner for interactive human play. */
    protected static Scanner inp = new Scanner(System.in);
    ArrayList<Hand> hands;
    double winnings;
    String name;
    int bet;

    /**
     * Returns a string summary of the player's name, cumulative winnings, and active hands.
     *
     * @return formatted player state
     */
    @Override
    public String toString() {
        return "Player{" +
                "name='" + name + '\'' +
                ", winnings=" + winnings +
                ", hand=" + hands +
                '}';
    }

    /**
     * Creates a new player with zero initial winnings and an empty hand list.
     *
     * @param name display name for this player
     */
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
        GameConfig config = dealer.getConfig();
        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);
            System.out.println("Your hand is: " + hand);
            while (hand.getScore() < 21) {
                boolean splitAcesRestricted = hand.isSplitAces() && !config.hitSplitAces();
                boolean canResplitThisHand = canSplitPair(hand, config) && dealer.deck.getDeck().size() >= 2;
                if (splitAcesRestricted && !canResplitThisHand) {
                    break;
                }
                System.out.println(this.name + " Please enter your next move:");
                String move = inp.next();
                move = move.toLowerCase();
                //NB may have to change to if to take adv. of break statement

                if (move.equals("stand") || move.equals("stick")) {
                    break;
                } else if (move.equals("hit") && !splitAcesRestricted) {
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                } else if (move.equals("double") && canDoubleHand(hand, config)){
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                    hand.bet *= 2;
                    break;
                } else if (move.equals("split") && canResplitThisHand) {//creates a new hand with card1 = this.holecard and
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

    /**
     * Checks whether doubling down is legal on the given hand under the active table configuration.
     *
     * @param hand   the hand to evaluate
     * @param config active table rules
     * @return {@code true} if doubling down is permitted
     */
    protected boolean canDoubleHand(Hand hand, GameConfig config) {
        if (hand == null || hand.getHand().size() != 2) return false;
        if (hand.isFromSplit() && !config.doubleAfterSplit()) return false;
        if (hand.isSplitAces() && !config.hitSplitAces()) return false;
        return config.doubleRule().isAllowed(hand);
    }

    /**
     * Checks whether a two-card hand's cards match as a splittable pair under {@code config}.
     *
     * @param hand   the hand to evaluate
     * @param config active table rules (controls strict rank matching vs ten-value matching)
     * @return {@code true} if the two cards form a valid pair
     */
    protected boolean matchesSplitPair(Hand hand, GameConfig config) {
        if (hand == null || hand.getCard() == null || hand.getHole() == null) return false;
        if (config.strictRankSplit()) {
            return Objects.equals(hand.getCard().rank, hand.getHole().rank);
        }
        return hand.getCard().getRank() == hand.getHole().getRank();
    }

    /**
     * Checks whether the player has not yet reached the configured maximum number of split hands.
     *
     * @param config active table rules ({@code maxSplits <= 0} denotes unlimited splits)
     * @return {@code true} if another split is allowed
     */
    protected boolean isWithinSplitLimit(GameConfig config) {
        return config.maxSplits() <= 0 || this.hands.size() < config.maxSplits();
    }

    /**
     * Checks whether the given hand is eligible to be split under {@code config}.
     *
     * @param hand   the hand to evaluate
     * @param config active table rules
     * @return {@code true} if the hand can be split
     */
    protected boolean canSplitPair(Hand hand, GameConfig config) {
        if (hand == null || hand.getHand().size() != 2) return false;
        if (hand.isSplitAces() && !config.resplitAces()) return false;
        return isWithinSplitLimit(config) && matchesSplitPair(hand, config);
    }

    /**
     * Prompts the player whether to purchase Insurance when the dealer shows an Ace.
     *
     * @param unused true count parameter used by counting subclasses
     * @return {@code true} if the player accepts insurance
     */
    public boolean takeInsurance(int unused) {
        System.out.println(this.name + "Would you like Insurance? y/n");
        String check = inp.next();
        return check.equalsIgnoreCase("y");
    }

    /**
     * Checks whether a hand is a natural Blackjack (two-card 21 on an unsplit hand).
     *
     * @param hand the hand to check
     * @return {@code true} if the hand is a natural Blackjack
     */
    public boolean hasBlackjack(Hand hand){
        return hand.getScore() == 21 && hand.getHand().size() == 2 && !hand.isFromSplit();
    }

    /**
     * Splits a two-card hand into two separate hands using two newly drawn cards.
     *
     * @param hand     the original pair hand to split
     * @param card     replacement second card for the newly created split hand
     * @param holeCard replacement second card for the original hand
     */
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

    /**
     * Adds a dealt hand to this player's active hands for the current round.
     *
     * @param hand the hand to add
     */
    public void addHand(Hand hand){
        this.hands.add(hand);
    }

    /**
     * Clears all active hands at the end of a round.
     */
    public void finishRound() { this.hands.clear();}

    /**
     * Returns this player's cumulative net winnings.
     *
     * @return cumulative net winnings
     */
    public double getWinnings() {
        return winnings;
    }

    /**
     * Returns the list of hands held by this player in the current round.
     *
     * @return active {@link Hand} list
     */
    public ArrayList<Hand> getHands() {
        return hands;
    }

    /**
     * Returns this player's name.
     *
     * @return player name
     */
    public String getName() {
        return name;
    }

    /**
     * Reads the next wager from console input.
     *
     * @param unused true count parameter used by counting subclasses
     * @return wager amount entered by the player
     */
    public int enterBet(int unused) {
        return inp.nextInt();
    }

    /**
     * Returns the initial wager recorded for the current round.
     *
     * @return current round bet
     */
    public int getBet() {
        return bet;
    }

    /**
     * Sets the initial wager for the current round.
     *
     * @param bet wager amount
     */
    public void setBet(int bet) {
        this.bet = bet;
    }
}
