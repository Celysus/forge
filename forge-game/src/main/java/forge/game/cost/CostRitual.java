/*
 * Forge: Play Magic: the Gathering.
 * Copyright (C) 2011  Forge Team
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS for a PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package forge.game.cost;

import forge.game.spellability.SpellAbility;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.card.CardLists;
import forge.game.card.CardPredicates;
import forge.game.player.Player;
import forge.game.zone.ZoneType;
import forge.game.ability.AbilityKey;

import java.util.Map;

/**
 * Ritual&lt;CMC/Type&gt;: pay by sacrificing or discarding creatures whose total
 * converted mana cost meets or exceeds the Ritual threshold. The player may select
 * creatures from both the battlefield and their hand (mixed allowed), just like
 * {@link CostSacrificeOrDiscard}, but the validation is based on summed CMC rather
 * than raw quantity.
 */
public class CostRitual extends CostPartWithList {

    private static final long serialVersionUID = 1L;
    private final int ritualCMC;

    /**
     * @param amount the CMC threshold (e.g. "4")
     * @param type   the creature type filter (e.g. "Creature")
     * @param description
     */
    public CostRitual(final String amount, final String type, final String description) {
        super(amount, type, description);
        this.ritualCMC = parseCMC(amount);
    }

    private static int parseCMC(String amount) {
        int result = 0;
        try {
            result = Integer.parseInt(amount);
        } catch (NumberFormatException ignored) {
            // Will be calculated dynamically via ability amount
        }
        return result;
    }

    @Override
    public int paymentOrder() { return 15; }

    /**
     * Returns the CMC threshold for this ritual cost.
     * Returns ritualCMC if it was parsed from the string, otherwise delegates
     * to the ability amount for dynamic calculation (e.g. via SVar).
     */
    public int getRitualCMC(SpellAbility ability) {
        if (ritualCMC > 0) {
            return ritualCMC;
        }
        return getAbilityAmount(ability);
    }

    /**
     * Gets the creature types that are valid for sacrifice (battlefield half).
     * Defaults to "Creature" if no type is specified.
     */
    public String[] getSacrificeTypes() {
        String type = getType();
        if (type == null || type.isEmpty()) {
            return new String[]{"Creature"};
        }
        return type.split(";");
    }

    /**
     * Gets the creature types that are valid for discarding (hand half).
     * For Ritual, we restrict to creature-type cards in hand.
     */
    public String[] getDiscardTypes() {
        String type = getType();
        if (type == null || type.isEmpty()) {
            return new String[]{"Creature"};
        }
        return type.split(";");
    }

    public CardCollectionView getCreaturePool(SpellAbility ability, Player payer) {
        CardCollectionView list = new CardCollection();
        // Battlefield creatures
        CardCollectionView bf = payer.getCardsIn(ZoneType.Battlefield);
        bf = CardLists.getValidCards(bf, getSacrificeTypes(), payer, ability.getHostCard(), ability);
        list.addAll(CardLists.filter(bf, CardPredicates.canBeSacrificedBy(ability, false)));
        // Hand creatures
        CardCollectionView hand = payer.getCardsIn(ZoneType.Hand);
        hand = CardLists.getValidCards(hand, getDiscardTypes(), payer, ability.getHostCard(), ability);
        list.addAll(hand);
        return list;
    }

    @Override
    public boolean canPay(SpellAbility ability, Player payer, boolean effect) {
        CardCollectionView pool = getCreaturePool(ability, payer);
        int threshold = getRitualCMC(ability);
        if (threshold <= 0) {
            return pool.size() > 0;
        }
        // Check if any combination of creatures sums to at least threshold
        return canReachCMC(pool, threshold);
    }

    /**
     * Greedy check: try to reach the CMC threshold by taking the highest-CMC creatures first.
     * This is an approximation — it doesn't find optimal combinations but works for typical cases.
     */
    private boolean canReachCMC(CardCollectionView pool, int targetCMC) {
        if (targetCMC <= 0) {
            return pool.size() > 0;
        }
        // Sort creatures by CMC descending (greedy)
        java.util.ArrayList<Card> sorted = new java.util.ArrayList<>(pool);
        sorted.sort((c1, c2) -> Integer.compare(c2.getCMC(), c1.getCMC()));
        int total = 0;
        for (Card c : sorted) {
            total += c.getCMC();
            if (total >= targetCMC) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean canPayListAtOnce() { return true; }

    /**
     * Selects creatures from the pool to reach the CMC threshold, using a greedy
     * approach: take highest-CMC creatures first until threshold is met.
     */
    private CardCollection selectCreaturesForRitual(SpellAbility ability, Player payer, boolean effect) {
        CardCollectionView pool = getCreaturePool(ability, payer);
        int threshold = getRitualCMC(ability);
        if (threshold <= 0) {
            // No threshold — just pick one creature
            return new CardCollection(pool.get(0));
        }
        // Greedy selection: highest CMC first
        java.util.ArrayList<Card> sorted = new java.util.ArrayList<>(pool);
        sorted.sort((c1, c2) -> Integer.compare(c2.getCMC(), c1.getCMC()));
        CardCollection selected = new CardCollection();
        int total = 0;
        for (Card c : sorted) {
            if (total >= threshold) break;
            selected.add(c);
            total += c.getCMC();
        }
        return selected;
    }

    @Override
    public CardCollectionView doListPayment(Player payer, SpellAbility ability, CardCollectionView targetCards, boolean effect) {
        // If the player has already selected cards (e.g. via UI), use them
        if (targetCards != null && !targetCards.isEmpty()) {
            for (Card c : targetCards) {
                doPaymentForCard(payer, ability, c, effect);
            }
            return targetCards;
        }
        // Otherwise auto-select creatures meeting the threshold
        CardCollection selected = selectCreaturesForRitual(ability, payer, effect);
        for (Card c : selected) {
            doPaymentForCard(payer, ability, c, effect);
        }
        return selected;
    }

    private void doPaymentForCard(Player payer, SpellAbility ability, Card card, boolean effect) {
        final Map<AbilityKey, Object> moveParams = AbilityKey.newMap();
        AbilityKey.addCardZoneTableParams(moveParams, table);
        final SpellAbility cause = ability.getHostCard().getGame().getStack().isResolving(ability.getHostCard()) ? ability : null;

        if (card.isInZone(ZoneType.Battlefield)) {
            final CardCollection toSacrifice = new CardCollection(card);
            card.getGame().getAction().sacrifice(toSacrifice, ability, effect, moveParams);
        } else if (card.isInZone(ZoneType.Hand)) {
            payer.discard(card, cause, effect, moveParams);
        }
    }

    @Override
    protected Card doPayment(Player payer, SpellAbility ability, Card targetCard, boolean effect) {
        // Called when paying card-by-card (not via list payment)
        doPaymentForCard(payer, ability, targetCard, effect);
        return targetCard;
    }

    @Override
    public String getHashForLKIList() {
        return "RitualSacrificedOrDiscarded";
    }

    @Override
    public String getHashForCardList() {
        return "RitualSacrificedOrDiscardedCards";
    }

    @Override
    public String toString() {
        final int i = convertAmount();
        final String desc = getTypeDescription() != null ? getTypeDescription() : getType();
        final String typeDesc = desc == null || desc.isEmpty() ? "creature" : desc;
        if (i > 0) {
            return "Sacrifice creatures with total CMC " + i + " or more";
        }
        return "Sacrifice creatures with total CMC " + (getAmount() != null ? getAmount() : "?") + " or more";
    }

    @Override
    public <T> T accept(final ICostVisitor<T> visitor) {
        return visitor.visit(this);
    }
}
