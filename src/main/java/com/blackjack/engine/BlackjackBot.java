package com.blackjack.engine;

import com.blackjack.config.GameConfig;
import com.blackjack.model.Card;
import com.blackjack.model.Hand;
import com.blackjack.strategy.BettingPolicy;
import com.blackjack.strategy.BlackjackStrategyLoader;
import com.blackjack.strategy.CountingPolicy;
import com.blackjack.strategy.StrategyEngine;

/**
 * Automated card-counting Blackjack bot.
 * <p>
 * Composes an injected {@link BlackjackStrategyLoader} and {@link BettingPolicy},
 * delegating hand decisions to {@link StrategyEngine}.
 */
public class BlackjackBot extends Player {
    private final int botId;
    private final BlackjackStrategyLoader strategy;
    private final BettingPolicy bettingPolicy;
    private int lastRoundBet = 0;
    private double lastRoundNet = 0.0;
    private boolean sittingOut = false;

    /**
     * Constructs a counting bot using the legacy global {@link BlackjackStrategyLoader#getInstance()}.
     * Prefer {@link #BlackjackBot(int, BlackjackStrategyLoader)} for dependency injection.
     *
     * @param id bot identifier
     */
    public BlackjackBot(int id) {
        this(id, BlackjackStrategyLoader.getInstance(), CountingPolicy.INSTANCE);
    }

    /**
     * Constructs a counting bot with an explicitly injected {@link BlackjackStrategyLoader}.
     *
     * @param id       bot identifier
     * @param strategy injected strategy table instance
     */
    public BlackjackBot(int id, BlackjackStrategyLoader strategy) {
        this(id, strategy, CountingPolicy.INSTANCE);
    }

    /**
     * Constructs a bot with an injected {@link BlackjackStrategyLoader} and {@link BettingPolicy}.
     *
     * @param id            bot identifier
     * @param strategy      injected strategy table instance
     * @param bettingPolicy wagering and insurance policy
     */
    protected BlackjackBot(int id, BlackjackStrategyLoader strategy, BettingPolicy bettingPolicy) {
        this(id, "BlackjackBot" + id, strategy, bettingPolicy);
    }

    /**
     * Constructs a named bot with an injected {@link BlackjackStrategyLoader} and {@link BettingPolicy}.
     */
    protected BlackjackBot(int id, String name, BlackjackStrategyLoader strategy, BettingPolicy bettingPolicy) {
        super(name);
        if (strategy == null) {
            throw new IllegalArgumentException("BlackjackStrategyLoader must not be null");
        }
        if (bettingPolicy == null) {
            throw new IllegalArgumentException("BettingPolicy must not be null");
        }
        this.botId = id;
        this.strategy = strategy;
        this.bettingPolicy = bettingPolicy;
    }

    protected final BlackjackStrategyLoader strategy() {
        return strategy;
    }

    protected final BettingPolicy bettingPolicy() {
        return bettingPolicy;
    }

    /**
     * Returns {@code true} if this seat is an advantage card-counting bot (false for casual {@link DummyBot}s).
     * Replaces negative-ID conventions with an explicit behavioral contract.
     *
     * @return {@code true} for counting bots
     */
    public boolean isCountingBot() {
        return true;
    }

    @Override
    public void play(Dealer dealer) {
        int upcard = dealer.upCard();
        GameConfig config = dealer.getConfig();
        for (int i = 0; i < getHandCount(); i++) {
            Hand hand = getHand(i);
            while (hand.getScore() < 21) {
                // Split Aces receive 1 card only unless --hit-split-aces is enabled (may still resplit if --rsa)
                if (hand.isSplitAces() && !config.hitSplitAces()) {
                    if (config.resplitAces() && canSplit(hand, dealer)) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        continue;
                    }
                    break;
                }

                byte action = StrategyEngine.recommendAction(
                        strategy, hand, upcard, dealer.getTrueCount(), canSplit(hand, dealer), true);

                if (action == BlackjackStrategyLoader.ACTION_SPLIT) {
                    split(hand, dealer.takeCard(), dealer.takeCard());
                    continue;
                }
                if (!executeAction(hand, dealer, action, config)) {
                    break;
                }
            }
        }
    }

    /**
     * Executes a non-split primitive action ({@code H}, {@code S}, or {@code D}).
     *
     * @return {@code true} if the hand should continue taking actions, {@code false} if the turn ends
     */
    protected boolean executeAction(Hand hand, Dealer dealer, byte action, GameConfig config) {
        if (action == BlackjackStrategyLoader.ACTION_STAND) {
            return false;
        } else if (action == BlackjackStrategyLoader.ACTION_HIT) {
            Card card = dealer.takeCard();
            if (card == null) return false;
            hand.hit(card);
            return true;
        } else if (action == BlackjackStrategyLoader.ACTION_DOUBLE) {
            if (canDoubleHand(hand, config)) {
                Card card = dealer.takeCard();
                if (card == null) return false;
                hand.hit(card);
                hand.doubleBet();
                return false;
            } else if (hand.getScore() >= 18) {
                return false;
            } else {
                Card card = dealer.takeCard();
                if (card == null) return false;
                hand.hit(card);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean takeInsurance(int trueCount) {
        if (bettingPolicy == CountingPolicy.INSTANCE) {
            return strategy.shouldTakeInsuranceFast(trueCount);
        }
        return bettingPolicy.takeInsurance(strategy.getConfig(), trueCount);
    }

    @Override
    public int enterBet(int trueCount) {
        return bettingPolicy.chooseBet(strategy.getConfig(), trueCount, lastRoundBet, lastRoundNet);
    }

    public void recordRoundOutcome(int initialBet, double netWinnings) {
        this.lastRoundBet = initialBet;
        this.lastRoundNet = netWinnings;
    }

    public void checkSurrender(Dealer dealer) {
        if (getHandCount() == 0) return;
        Hand initialHand = getHand(0);
        if (StrategyEngine.shouldSurrender(
                strategy, initialHand, getHandCount(), dealer.upCard(),
                dealer.getTrueCount(), isSplittable(initialHand), isCountingBot())) {
            adjustWinnings(-0.5 * initialHand.getBet());
            finishRound();
        }
    }

    protected boolean canSplit(Hand hand, Dealer dealer) {
        GameConfig config = dealer.getConfig();
        return isSplittable(hand, config)
                && isWithinSplitLimit(config)
                && dealer.getCardsRemaining() >= 2;
    }

    boolean isSplittable(Hand hand) {
        return isSplittable(hand, strategy.getConfig());
    }

    boolean isSplittable(Hand hand, GameConfig config) {
        if (hand == null || hand.getHole() == null || hand.getCard() == null) return false;
        if (hand.isSplitAces() && !config.resplitAces()) return false;
        return hand.size() == 2 && matchesSplitPair(hand, config);
    }

    boolean isSoft(Hand hand) {
        return hand != null && hand.isSoft();
    }

    public int getScoresExceptFirstAce(Hand hand) {
        return StrategyEngine.scoresExceptFirstAce(hand);
    }

    public boolean updateWongStatus(int preDealTrueCount) {
        if (!isCountingBot()) {
            this.sittingOut = false;
            return false;
        }
        GameConfig cfg = strategy.getConfig();
        Integer wongIn = cfg.wongInTc();
        Integer wongOut = cfg.wongOutTc();

        if (this.sittingOut) {
            if (wongIn != null) {
                this.sittingOut = preDealTrueCount < wongIn;
            } else if (wongOut != null) {
                this.sittingOut = preDealTrueCount <= wongOut;
            } else {
                this.sittingOut = false;
            }
        } else {
            if (wongOut != null && preDealTrueCount <= wongOut) {
                this.sittingOut = true;
            } else if (wongIn != null && lastRoundBet == 0 && preDealTrueCount < wongIn) {
                this.sittingOut = true;
            }
        }
        return this.sittingOut;
    }

    public boolean isSittingOut() {
        return sittingOut;
    }

    public int getBotId() {
        return botId;
    }
}
