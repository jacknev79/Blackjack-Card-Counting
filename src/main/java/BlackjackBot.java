/* NB card counting implemented by tracking running/ true
counts. Then will have multiple hashmaps of hashmaps of Strings,
one for each truecount level bot will be deviating at.
Each hashmap has as key dealer upcard and value = hashmap of strings.
The key of second hashmap = score of own card, while the value is the move
to pass into super.play() method.
NB will need a separate hashmap for splitting, should create an isSplittable()
method to determine if so, then use that hashmap for lookup.
Also may need hashmap if having aces? For hard/ soft values.
If ace in hand, check if hand.score + 10 <= 21, if true then hand is soft?
NB each hand can be in one of three states:
Hard
Soft (ace exists and has value of 11)
Doubles (Splitting is allowed)
so should have separate funcs to determine 1 if spittable, 2 if hard/soft
 */

import java.util.ArrayList;
import java.util.HashMap;

public class BlackjackBot extends Player {
    private int botId;
    protected final BlackjackStrategyLoader strategy;

    public BlackjackBot(int id) {
        super(";");
        this.botId = id;
        this.strategy = BlackjackStrategyLoader.getInstance();
    }

    @Override
    public void play(Dealer dealer) {
        String upcardKey = String.valueOf(dealer.upCard());
        // Standard for-loop allows hands.size() to grow dynamically if we split
        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);
            // NB for early surrender only, not correct for late surrender
            //  Safe: Handles null checks internally and returns a clean primitive false
            while (hand.getScore() < 21) {
                String move = null;
                String pairKey = String.valueOf(hand.getCard().getRank());
                String scoreKey = String.valueOf(hand.getScore());

                int truecount = dealer.getTrueCount();
                if (truecount >= 0) {
                    HashMap<String, HashMap<String, String>>[] deviations = strategy.getDeviationStrategies();
                    if (truecount >= 6) truecount = 5;
                    for (int j = truecount; j >= 0; j--) {
                        if (deviations[j].get(upcardKey) != null) {
                            if (deviations[j].get(upcardKey).get(scoreKey) != null) {
                                move = deviations[j].get(upcardKey).get(scoreKey);
                                if (move != null) {
                                    if (move.equals("split") && !isSplittable(hand)){
                                        move = "S";
                                    }
                                    break;
                                }
                            }
                        }
                    }
                }
                if (move == null) {


                    // 2. CHECK SPLIT STRATEGY
                    if (isSplittable(hand)) {

                        // Directly query the Singleton, checking for null on the fly
                        if (strategy.getSplitStrategy().get(upcardKey) != null) {
                            String decision = strategy.getSplitStrategy().get(upcardKey).get(pairKey);

                            if ("split".equalsIgnoreCase(decision)) {
                                split(hand, dealer.takeCard(), dealer.takeCard());
                                continue; // (or continue, depending on your loop structure)
                            }
                        }
                    }

// 3. CHECK HARD/SOFT STRATEGY

// 4. EXTRACT MOVE WITH DIRECT NULL SAFETY
                    if (isSoft(hand) && (hand.getScore() - 11) > 9) {
                        if (strategy.getSoftStrategy().get(upcardKey) != null) {
                            move = strategy.getSoftStrategy().get(upcardKey).get(String.valueOf(getScoresExceptFirstAce(hand)));
                        }
                    } else {
                        if (strategy.getHardStrategy().get(upcardKey) != null) {
                            move = strategy.getHardStrategy().get(upcardKey).get(scoreKey);
                        }
                    }

// 5. FAILSAFE
                    if (move == null) {
                        //System.out.println("Move not found");
                        //System.out.println(String.valueOf(hand) + ' ' + hand.getScore());
                        move = (hand.getScore() >= 17) ? "S" : "H";
                    }
                }

                // NB should have array in a for loop from truecount --> 5
                // loop through each deviation hashmap

                // 6. EXECUTE MOVE
                if (move.equals("S")) {
                    break;
                } else if (move.equals("H")) {
                    Card card = dealer.takeCard();
                    if (card == null) break;
                    hand.hit(card);
                    // if gotten null card, deck is empty!
                    /*if (hand.getHand().getLast() == null) {
                        hand.getHand().removeLast();
                        break;
                    }*/
                } else if (move.equals("D")) {
                    // Standard Double Down: Hit once and force stand
                    Card card = dealer.takeCard();
                    if (card == null) break;
                    if (hand.getHand().size() == 2) {
                        hand.hit(card);
                        hand.bet *= 2;
                        break;
                    }
                    else {
                        // Cannot double after hitting; default to Hit
                        hand.hit(card);
                    }

                }
            }
        }
    }

    public boolean takeInsurance(int trueCount) {
        // Nb will be changed when true/ running count is implemented
        if (trueCount >= 3) return true;
        return false;
    }

    @Override
    public int enterBet(int trueCount) {
        // bet increases by 100 for each truecount
        if (trueCount <= 0) return 25;
        if (trueCount > 5) return 400 + 100 * (trueCount - 4);
        return 100 * trueCount;
    }

    public void checkSurrender(Dealer dealer) {
        if (hands.isEmpty()) return;

        Hand initialHand = hands.getFirst();
        String upcardKey = String.valueOf(dealer.upCard());

        // Only allow surrender if we haven't split and have exactly 2 cards
        if (hands.size() == 1 && initialHand.getHand().size() == 2) {
            if (strategy.shouldSurrender(upcardKey, String.valueOf(initialHand.getScore()))) {

                // Remove the hardcoded isSplittable check; trust the strategy tables!
                this.winnings -= 0.5 * initialHand.getBet();
                hands.clear(); // Safe to clear here since it's the only hand
            }
        }
    }

    boolean isSplittable(Hand hand) {
        if (hand.getHole() == null || hand.getCard() == null) return false;
        return hand.getCard() == hand.getHole() && hand.hand.size() == 2;
    }

    boolean isSoft(Hand hand) {
        boolean hasAce = false;

        // Iterate over all cards in the hand list, not just hole and upcard
        for (int i = 0; i < hand.getHand().size(); i++) {
            // Assuming your Card object uses rank 1 for an Ace
            if (hand.getHand().get(i).getRank() == 1) {
                hasAce = true;
                break;
            }
        }

        return hasAce && hand.getScore() <= 21;
    }

    public int getScoresExceptFirstAce(Hand hand) {
        boolean aceSkipped = false;
        int score = 0;
        ArrayList<Card> cards = hand.getHand();

        for (int i = 0; i < cards.size(); i++) {
            if (cards.get(i).getRank() == 1 && !aceSkipped) {
                aceSkipped = true;
                continue;
            }
            score += cards.get(i).getRank();
        }

        return score;
    }

    public int getBotId() {
        return botId;
    }
}



