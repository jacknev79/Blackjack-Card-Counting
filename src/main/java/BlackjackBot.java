import java.util.ArrayList;

/**
 * Automated card-counting Blackjack bot.
 * <p>
 * Selects wagers via {@link GameConfig.BetSpread}, applies {@link GameConfig.CoverRules}
 * anti-heat constraints, takes insurance at {@code trueCount >= 3}, surrenders according to
 * {@link BlackjackStrategyLoader}, and plays hands using split, soft, hard, and
 * true-count deviation strategy tables.
 */
public class BlackjackBot extends Player {
    private int botId;
    /** Global rule-adapted strategy tables shared across all bots. */
    protected final BlackjackStrategyLoader strategy;
    private int lastRoundBet = 0;
    private double lastRoundNet = 0.0;
    private boolean sittingOut = false;

    /**
     * Constructs a counting bot with the given identifier.
     *
     * @param id bot identifier (non-negative for counting bots; negative for {@link DummyBot})
     */
    public BlackjackBot(int id) {
        super(";");
        this.botId = id;
        this.strategy = BlackjackStrategyLoader.getInstance();
    }

    @Override
    public void play(Dealer dealer) {
        int upcard = dealer.upCard();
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

                int score = hand.getScore();
                int truecount = dealer.getTrueCount();

                // 1. CHECK SPLIT STRATEGY (including count-based split deviations like 10,10 vs 5/6)
                if (canSplit(hand, dealer)) {
                    byte splitDev = strategy.lookupDeviationFast(upcard, score, truecount);
                    if (splitDev == BlackjackStrategyLoader.ACTION_SPLIT
                            || strategy.shouldSplitFast(upcard, hand.getCard().getRank())) {
                        split(hand, dealer.takeCard(), dealer.takeCard());
                        continue;
                    }
                }

                byte action = BlackjackStrategyLoader.ACTION_NONE;

                // 2. CHECK SOFT STRATEGY (count deviations in deviationStrategies apply to hard totals / pairs, not soft hands)
                if (isSoft(hand)) {
                    int scoreWithoutFirstAce = getScoresExceptFirstAce(hand);
                    if (scoreWithoutFirstAce == 1) {
                        // Unsplit A,A (Soft 12): always Hit
                        action = BlackjackStrategyLoader.ACTION_HIT;
                    } else {
                        action = strategy.lookupSoftFast(upcard, scoreWithoutFirstAce);
                    }
                } else {
                    // 3. CHECK HARD DEVIATIONS THEN BASIC HARD STRATEGY
                    action = strategy.lookupDeviationFast(upcard, score, truecount);
                    if (action == BlackjackStrategyLoader.ACTION_SPLIT) {
                        action = BlackjackStrategyLoader.ACTION_STAND;
                    }
                    if (action == BlackjackStrategyLoader.ACTION_NONE) {
                        action = strategy.lookupHardFast(upcard, score);
                    }
                }

                // 4. FAILSAFE
                if (action == BlackjackStrategyLoader.ACTION_NONE) {
                    action = (score >= 17) ? BlackjackStrategyLoader.ACTION_STAND : BlackjackStrategyLoader.ACTION_HIT;
                }

                // 5. EXECUTE MOVE
                if (action == BlackjackStrategyLoader.ACTION_STAND) {
                    break;
                } else if (action == BlackjackStrategyLoader.ACTION_HIT) {
                    Card card = dealer.takeCard();
                    if (card == null) break;
                    hand.hit(card);
                } else if (action == BlackjackStrategyLoader.ACTION_DOUBLE) {
                    // Standard Double Down: Hit once and force stand (subject to DAS & DoubleRule)
                    if (canDoubleHand(hand, config)) {
                        Card card = dealer.takeCard();
                        if (card == null) break;
                        hand.hit(card);
                        hand.bet *= 2;
                        break;
                    } else if (score >= 18) {
                        // Soft 18/19 (Ds): Stand when doubling is not permitted
                        break;
                    } else {
                        // Hard 9-11 & Soft 13-17 (Dh): Hit when doubling is not permitted
                        Card card = dealer.takeCard();
                        if (card == null) break;
                        hand.hit(card);
                    }
                } else {
                    break;
                }
            }
        }
    }

    /**
     * Decides whether to purchase Insurance at the current true count.
     * Respects {@link GameConfig.CoverRules#noInsurance()}.
     *
     * @param trueCount current shoe true count
     * @return {@code true} if {@code trueCount >= 3} and insurance is not suppressed by cover rules
     */
    @Override
    public boolean takeInsurance(int trueCount) {
        if (strategy.getConfig().coverRules().noInsurance()) {
            return false;
        }
        return trueCount >= 3;
    }

    /**
     * Computes the pre-deal wager for the given true count, applying {@link GameConfig.BetSpread},
     * {@link GameConfig.CoverRules#applyBetCover(int, int, double)}, and {@link GameConfig#applyTableMax(int)}.
     *
     * @param trueCount current pre-deal shoe true count
     * @return wager amount to place
     */
    @Override
    public int enterBet(int trueCount) {
        GameConfig cfg = strategy.getConfig();
        int targetBet = cfg.betSpread().betForTrueCount(trueCount);
        int coveredBet = cfg.coverRules().applyBetCover(targetBet, lastRoundBet, lastRoundNet);
        return cfg.applyTableMax(coveredBet);
    }

    /**
     * Records the previous round's initial bet and net outcome for anti-heat bet-progression cover rules.
     *
     * @param initialBet  initial wager placed on the round
     * @param netWinnings net profit or loss from the round
     */
    public void recordRoundOutcome(int initialBet, double netWinnings) {
        this.lastRoundBet = initialBet;
        this.lastRoundNet = netWinnings;
    }

    /**
     * Evaluates whether the bot should surrender its initial two-card hard hand against the dealer's upcard.
     * Never surrenders soft hands, natural Blackjacks, post-split hands, or pairs scheduled to split.
     *
     * @param dealer active dealer holding the upcard
     */
    public void checkSurrender(Dealer dealer) {
        if (hands.isEmpty()) return;

        Hand initialHand = hands.getFirst();
        int upcard = dealer.upCard();

        // Only allow surrender on initial 2-card unsplit hard hands (never surrender Blackjack, Soft hands, or Splitting Pairs)
        if (hands.size() == 1
                && initialHand.getHand().size() == 2
                && !initialHand.isFromSplit()
                && initialHand.getScore() < 21
                && !isSoft(initialHand)) {
            if (isSplittable(initialHand) && strategy.shouldSplitFast(upcard, initialHand.getCard().getRank())) {
                return;
            }
            if (strategy.shouldSurrenderFast(upcard, initialHand.getScore())) {
                this.winnings -= 0.5 * initialHand.getBet();
                hands.clear(); // Safe to clear here since it's the only hand
            }
        }
    }

    /**
     * Checks whether {@code hand} can be split right now given table split rules and remaining shoe cards.
     *
     * @param hand   the hand to evaluate
     * @param dealer active dealer providing table rules and shoe state
     * @return {@code true} if the hand can be split
     */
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

    /**
     * Sums the rank values of all cards in {@code hand} except the first Ace,
     * used as the lookup key in {@code softStrategy}.
     *
     * @param hand soft hand to evaluate
     * @return total point value excluding the first Ace
     */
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

    /**
     * Evaluates Wonging ({@code --wong-in} / {@code --wong-out}) for the upcoming round
     * and updates whether this counting bot is sitting out.
     *
     * @param preDealTrueCount true count prior to dealing the round
     * @return {@code true} if the bot should sit out this round
     */
    public boolean updateWongStatus(int preDealTrueCount) {
        if (botId < 0) {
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
                // On shoe entry (before placing first bet), wait until wongIn threshold is met
                this.sittingOut = true;
            }
        }
        return this.sittingOut;
    }

    /**
     * Returns whether this bot is currently sitting out the current round via Wonging.
     *
     * @return {@code true} if sitting out
     */
    public boolean isSittingOut() {
        return sittingOut;
    }

    /**
     * Returns this bot's identifier ({@code >= 0} for counting bots, {@code < 0} for dummy bots).
     *
     * @return bot identifier
     */
    public int getBotId() {
        return botId;
    }
}



