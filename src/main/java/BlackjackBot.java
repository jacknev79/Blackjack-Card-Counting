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
    private int lastRoundBet = 0;
    private double lastRoundNet = 0.0;

    public BlackjackBot(int id) {
        super(";");
        this.botId = id;
        this.strategy = BlackjackStrategyLoader.getInstance();
    }

    @Override
    public void play(Dealer dealer) {
        String upcardKey = String.valueOf(dealer.upCard());
        GameConfig config = dealer.getConfig();
        // Standard for-loop allows hands.size() to grow dynamically if we split
        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);
            while (hand.getScore() < 21) {
                // Split Aces receive 1 card only unless --hit-split-aces is enabled (may still resplit if --rsa)
                if (hand.isSplitAces() && !config.hitSplitAces()) {
                    if (config.resplitAces() && canSplit(hand, dealer)) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        continue;
                    }
                    break;
                }

                String move = null;
                String pairKey = String.valueOf(hand.getCard().getRank());
                String scoreKey = String.valueOf(hand.getScore());
                int truecount = dealer.getTrueCount();

                // 1. CHECK SPLIT STRATEGY (including count-based split deviations like 10,10 vs 5/6)
                if (canSplit(hand, dealer)) {
                    boolean shouldSplit = false;
                    String splitDeviation = lookupDeviation(upcardKey, scoreKey, truecount);
                    if ("split".equalsIgnoreCase(splitDeviation)) {
                        shouldSplit = true;
                    } else if (strategy.getSplitStrategy().get(upcardKey) != null) {
                        String decision = strategy.getSplitStrategy().get(upcardKey).get(pairKey);
                        if ("split".equalsIgnoreCase(decision)) {
                            shouldSplit = true;
                        }
                    }

                    if (shouldSplit) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        continue;
                    }
                }

                // 2. CHECK SOFT STRATEGY (count deviations in deviationStrategies apply to hard totals / pairs, not soft hands)
                if (isSoft(hand)) {
                    int scoreWithoutFirstAce = getScoresExceptFirstAce(hand);
                    if (scoreWithoutFirstAce == 1) {
                        // Unsplit A,A (Soft 12): always Hit
                        move = "H";
                    } else if (strategy.getSoftStrategy().get(upcardKey) != null) {
                        move = strategy.getSoftStrategy().get(upcardKey).get(String.valueOf(scoreWithoutFirstAce));
                    }
                } else {
                    // 3. CHECK HARD DEVIATIONS THEN BASIC HARD STRATEGY
                    move = lookupDeviation(upcardKey, scoreKey, truecount);
                    if ("split".equalsIgnoreCase(move)) {
                        move = "S";
                    }
                    if (move == null && strategy.getHardStrategy().get(upcardKey) != null) {
                        move = strategy.getHardStrategy().get(upcardKey).get(scoreKey);
                    }
                }

                // 4. FAILSAFE
                if (move == null) {
                    move = (hand.getScore() >= 17) ? "S" : "H";
                }

                // 5. EXECUTE MOVE
                if (move.equals("S")) {
                    break;
                } else if (move.equals("H")) {
                    Card card = dealer.takeCard();
                    if (card == null) break;
                    hand.hit(card);
                } else if (move.equals("D")) {
                    // Standard Double Down: Hit once and force stand (subject to DAS & DoubleRule)
                    if (canDoubleHand(hand, config)) {
                        Card card = dealer.takeCard();
                        if (card == null) break;
                        hand.hit(card);
                        hand.bet *= 2;
                        break;
                    } else if (hand.getScore() >= 18) {
                        // Soft 18/19 (Ds): Stand when doubling is not permitted
                        break;
                    } else {
                        // Hard 9-11 & Soft 13-17 (Dh): Hit when doubling is not permitted
                        Card card = dealer.takeCard();
                        if (card == null) break;
                        hand.hit(card);
                    }
                }
            }
        }
    }

    private String lookupDeviation(String upcardKey, String scoreKey, int trueCount) {
        HashMap<String, HashMap<String, String>>[] deviations = strategy.getDeviationStrategies();
        if (trueCount >= 0) {
            int maxIndex = Math.min(trueCount, deviations.length - 1);
            for (int j = maxIndex; j >= 0; j--) {
                HashMap<String, String> dealerMap = deviations[j].get(upcardKey);
                if (dealerMap != null) {
                    String devMove = dealerMap.get(scoreKey);
                    if (devMove != null) {
                        return devMove;
                    }
                }
            }
        } else {
            // Negative true counts: TC 0 index plays (e.g. 16v10, 12v4/5/6, 13v2/3) Hit below TC 0
            HashMap<String, String> tcZeroMap = deviations[0].get(upcardKey);
            if (tcZeroMap != null && "S".equals(tcZeroMap.get(scoreKey))) {
                return "H";
            }
        }
        return null;
    }

    public boolean takeInsurance(int trueCount) {
        if (strategy.getConfig().coverRules().noInsurance()) {
            return false;
        }
        return trueCount >= 3;
    }

    @Override
    public int enterBet(int trueCount) {
        GameConfig cfg = strategy.getConfig();
        int targetBet = cfg.betSpread().betForTrueCount(trueCount);
        int coveredBet = cfg.coverRules().applyBetCover(targetBet, lastRoundBet, lastRoundNet);
        return cfg.applyTableMax(coveredBet);
    }

    public void recordRoundOutcome(int initialBet, double netWinnings) {
        this.lastRoundBet = initialBet;
        this.lastRoundNet = netWinnings;
    }

    public void checkSurrender(Dealer dealer) {
        if (hands.isEmpty()) return;

        Hand initialHand = hands.getFirst();
        String upcardKey = String.valueOf(dealer.upCard());

        // Only allow surrender on initial 2-card unsplit hard hands (never surrender Blackjack, Soft hands, or Splitting Pairs)
        if (hands.size() == 1
                && initialHand.getHand().size() == 2
                && !initialHand.isFromSplit()
                && initialHand.getScore() < 21
                && !isSoft(initialHand)) {
            if (isSplittable(initialHand) && strategy.getSplitStrategy().get(upcardKey) != null) {
                String pairKey = String.valueOf(initialHand.getCard().getRank());
                if ("split".equalsIgnoreCase(strategy.getSplitStrategy().get(upcardKey).get(pairKey))) {
                    return;
                }
            }
            if (strategy.shouldSurrender(upcardKey, String.valueOf(initialHand.getScore()))) {
                this.winnings -= 0.5 * initialHand.getBet();
                hands.clear(); // Safe to clear here since it's the only hand
            }
        }
    }

    protected boolean canSplit(Hand hand, Dealer dealer) {
        GameConfig config = dealer.getConfig();
        return isSplittable(hand, config)
                && isWithinSplitLimit(config)
                && dealer.deck.getDeck().size() >= 2;
    }

    boolean isSplittable(Hand hand) {
        return isSplittable(hand, strategy.getConfig());
    }

    boolean isSplittable(Hand hand, GameConfig config) {
        if (hand == null || hand.getHole() == null || hand.getCard() == null) return false;
        if (hand.isSplitAces() && !config.resplitAces()) return false;
        return hand.getHand().size() == 2 && matchesSplitPair(hand, config);
    }

    boolean isSoft(Hand hand) {
        return hand != null && hand.isSoft();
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



