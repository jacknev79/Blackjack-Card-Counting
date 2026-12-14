package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Card;
import com.blackjack.model.Hand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Scanner;

/**
 * Base class representing a Blackjack participant (human console player or automated bot).
 * Manages active {@link Hand}s, cumulative winnings, and shared rule checks for splitting and doubling.
 */
public class Player {
    /** Lazily-initialized console input scanner for interactive human play (not created for headless bots). */
    private static Scanner inp;
    private final ArrayList<Hand> hands;
    private final List<Hand> unmodifiableHands;
    private double winnings;
    private final String name;
    private int bet;

    private static Scanner scanner() {
        if (inp == null) {
            inp = new Scanner(System.in);
        }
        return inp;
    }

    static Scanner getInputScanner() {
        return inp;
    }

    static void setInputScanner(Scanner scanner) {
        inp = scanner;
    }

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
        this.unmodifiableHands = Collections.unmodifiableList(this.hands);
    }

    public void play(Dealer dealer) {
        if (!hands.isEmpty() && hasBlackjack(hands.getFirst())) {
            System.out.println("BlackJack! Hand wins!");
            return;
        }
        GameConfig config = dealer.getConfig();
        for (int i = 0; i < hands.size(); i++) {
            Hand hand = hands.get(i);
            System.out.println("Your hand is: " + hand);
            while (hand.getScore() < 21) {
                boolean splitAcesRestricted = hand.isSplitAces() && !config.hitSplitAces();
                boolean canResplitThisHand = canSplitPair(hand, config) && dealer.getCardsRemaining() >= 2;
                if (splitAcesRestricted && !canResplitThisHand) {
                    break;
                }
                System.out.println(this.name + " Please enter your next move:");
                String move = scanner().next().toLowerCase();

                if (move.equals("stand") || move.equals("stick")) {
                    break;
                } else if (move.equals("hit") && !splitAcesRestricted) {
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                } else if (move.equals("double") && canDoubleHand(hand, config)) {
                    Card drawn = dealer.takeCard();
                    if (drawn == null) break;
                    hand.hit(drawn);
                    hand.doubleBet();
                    break;
                } else if (move.equals("split") && canResplitThisHand) {
                    split(hand, dealer.takeCard(), dealer.takeCard());
                } else {
                    System.out.println("Please enter a valid move!");
                }
                System.out.println("Your hand is: " + hand);
            }
        }
    }

    protected boolean canDoubleHand(Hand hand, GameConfig config) {
        if (hand == null || hand.size() != 2) return false;
        if (hand.isFromSplit() && !config.doubleAfterSplit()) return false;
        if (hand.isSplitAces() && !config.hitSplitAces()) return false;
        return config.doubleRule().isAllowed(hand);
    }

    protected boolean matchesSplitPair(Hand hand, GameConfig config) {
        if (hand == null || hand.getCard() == null || hand.getHole() == null) return false;
        if (config.strictRankSplit()) {
            return Objects.equals(hand.getCard().getRankLabel(), hand.getHole().getRankLabel());
        }
        return hand.getCard().getRank() == hand.getHole().getRank();
    }

    protected boolean isWithinSplitLimit(GameConfig config) {
        return config.maxSplits() <= 0 || this.hands.size() < config.maxSplits();
    }

    protected boolean canSplitPair(Hand hand, GameConfig config) {
        if (hand == null || hand.size() != 2) return false;
        if (hand.isSplitAces() && !config.resplitAces()) return false;
        return isWithinSplitLimit(config) && matchesSplitPair(hand, config);
    }

    public boolean takeInsurance(int unused) {
        System.out.println(this.name + "Would you like Insurance? y/n");
        String check = scanner().next();
        return check.equalsIgnoreCase("y");
    }

    public boolean hasBlackjack(Hand hand) {
        return hand.getScore() == 21 && hand.size() == 2 && !hand.isFromSplit();
    }

    public void split(Hand hand, Card card, Card holeCard) {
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

    public void addHand(Hand hand) {
        Objects.requireNonNull(hand, "hand must not be null");
        this.hands.add(hand);
    }

    public void finishRound() {
        this.hands.clear();
    }

    public double getWinnings() {
        return winnings;
    }

    public void adjustWinnings(double delta) {
        this.winnings += delta;
    }

    void resetWinnings() {
        this.winnings = 0.0;
    }

    /**
     * Returns an unmodifiable view of this player's active hands.
     *
     * @return unmodifiable list of active {@link Hand}s
     */
    public List<Hand> getHands() {
        return unmodifiableHands;
    }

    public int getHandCount() {
        return hands.size();
    }

    public Hand getHand(int index) {
        return hands.get(index);
    }

    public String getName() {
        return name;
    }

    public int enterBet(int unused) {
        return scanner().nextInt();
    }

    public int getBet() {
        return bet;
    }

    public void setBet(int bet) {
        this.bet = bet;
    }
}
