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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package forge.game.cost;

import forge.game.ability.AbilityKey;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.card.CardLists;
import forge.game.card.CardPredicates;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

import java.util.Map;

/**
 * SacrificeOrDiscard&lt;Amount/Type&gt;: pay by sacrificing matching permanents
 * and/or discarding matching cards from hand. The player makes a single choice
 * covering both options, which keeps the alternate cost a single playable
 * option instead of one option per sacrifice/discard combination.
 */
public class CostSacrificeOrDiscard extends CostPartWithList {

    private static final long serialVersionUID = 1L;

    public CostSacrificeOrDiscard(final String amount, final String type, final String description) {
        super(amount, type, description);
    }

    @Override
    public int paymentOrder() { return 15; }

    /** Type used for the battlefield half of the cost. */
    public String getSacrificeType() {
        final String type = getType();
        return type == null || type.isEmpty() ? "Permanent" : type;
    }

    /** Type used for the hand half of the cost; null means any card. */
    public String getDiscardType() {
        final String type = getType();
        if (type == null || type.isEmpty() || type.equals("Permanent") || type.equals("Card")) {
            return null;
        }
        return type;
    }

    public CardCollectionView getSacrificePool(final SpellAbility ability, final Player payer, final boolean effect) {
        CardCollectionView list = payer.getCardsIn(ZoneType.Battlefield);
        list = CardLists.getValidCards(list, getSacrificeType().split(";"), payer, ability.getHostCard(), ability);
        return CardLists.filter(list, CardPredicates.canBeSacrificedBy(ability, effect));
    }

    public CardCollectionView getDiscardPool(final SpellAbility ability, final Player payer, final boolean effect) {
        if (!payer.canDiscardBy(ability, effect)) {
            return CardCollection.EMPTY;
        }
        CardCollectionView hand = payer.getCardsIn(ZoneType.Hand);
        final String discardType = getDiscardType();
        if (discardType == null) {
            return hand;
        }
        return CardLists.getValidCards(hand, discardType.split(";"), payer, ability.getHostCard(), ability);
    }

    public CardCollection getCombinedPool(final SpellAbility ability, final Player payer, final boolean effect) {
        final CardCollection pool = new CardCollection(getSacrificePool(ability, payer, effect));
        pool.addAll(getDiscardPool(ability, payer, effect));
        return pool;
    }

    @Override
    public boolean canPay(final SpellAbility ability, final Player payer, final boolean effect) {
        return getCombinedPool(ability, payer, effect).size() >= getAbilityAmount(ability);
    }

    @Override
    protected Card doPayment(final Player payer, final SpellAbility ability, final Card targetCard, final boolean effect) {
        if (targetCard.isInZone(ZoneType.Battlefield)) {
            final Map<AbilityKey, Object> moveParams = AbilityKey.newMap();
            AbilityKey.addCardZoneTableParams(moveParams, table);
            final CardCollection toSacrifice = new CardCollection(targetCard);
            final CardCollectionView moved = ability.getHostCard().getGame().getAction()
                    .sacrifice(toSacrifice, ability, effect, moveParams);
            return moved.isEmpty() ? null : moved.getFirst();
        }

        final Map<AbilityKey, Object> runParams = AbilityKey.newMap();
        AbilityKey.addCardZoneTableParams(runParams, table);
        final SpellAbility cause = targetCard.getGame().getStack().isResolving(ability.getHostCard()) ? ability : null;
        return payer.discard(targetCard, cause, effect, runParams);
    }

    @Override
    public String getHashForLKIList() {
        return "SacrificedOrDiscarded";
    }

    @Override
    public String getHashForCardList() {
        return "SacrificedOrDiscardedCards";
    }

    @Override
    public String toString() {
        final Integer i = convertAmount();
        final String desc = getTypeDescription() != null ? getTypeDescription() : getType();
        final String sacType = desc == null || desc.isEmpty() ? "permanent" : desc;
        final String sacrifice = i == null ? sacType : Cost.convertIntAndTypeToWords(i, sacType);

        final String discardType = getDiscardType();
        final String discard;
        if (discardType == null) {
            discard = i == null ? "cards" : Cost.convertIntAndTypeToWords(i, "card");
        } else {
            final String dDesc = getTypeDescription() != null ? getTypeDescription() : discardType;
            discard = i == null ? dDesc + " cards" : Cost.convertIntAndTypeToWords(i, dDesc + " card");
        }
        return "Sacrifice " + sacrifice + " and/or discard " + discard;
    }

    @Override
    public <T> T accept(final ICostVisitor<T> visitor) {
        return visitor.visit(this);
    }
}
