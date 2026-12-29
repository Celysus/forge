package forge.game.ability.effects;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import forge.card.CardStateName;
import forge.game.Game;
import forge.game.GameLogEntryType;
import forge.game.ability.SpellAbilityEffect;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCopyService;
import forge.game.card.CardFactoryUtil;
import forge.game.card.CardLists;
import forge.game.event.GameEventAddLog;
import forge.game.event.GameEventCardStatsChanged;
import forge.game.player.Player;
import forge.game.player.PlayerActionConfirmMode;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.util.Localizer;
import forge.util.TextUtil;

public class SetStateAllEffect extends SpellAbilityEffect {

    @Override
    protected String getStackDescription(final SpellAbility sa) {
        final Card host = sa.getHostCard();
        final String mode = sa.getParam("Mode");
        return TextUtil.fastReplace(sa.getDescription(), "CARDNAME", host.getTranslatedName());
    }

    @Override
    public void resolve(final SpellAbility sa) {
        final Player p = sa.getActivatingPlayer();
        final String mode = sa.getParam("Mode");
        final Card host = sa.getHostCard();
        final Game game = host.getGame();
        final boolean remChanged = sa.hasParam("RememberChanged");
        final boolean optional = sa.hasParam("Optional");

        // Get all cards matching ValidCards$ filter
        CardCollection cardsToProcess = CardLists.getValidCards(
            game.getCardsIn(ZoneType.Battlefield),
            sa.getParam("ValidCards"),
            p, host, sa
        );

        if (cardsToProcess.isEmpty()) {
            return;
        }

        final boolean revealFirst = sa.hasParam("RevealFirst");
        final String validNewFace = sa.getParam("ValidNewFace");
        final Set<Card> invalidNewFaceCards = new HashSet<>();
        if (revealFirst) {
            final Map<Player, CardCollection> revealByOwner = new LinkedHashMap<>();
            for (final Card gameCard : cardsToProcess) {
                // Check if still in game
                Card gameCardState = game.getCardState(gameCard, null);
                if (gameCardState == null || !gameCard.equalsWithGameTimestamp(gameCardState)) {
                    continue;
                }

                // Only battlefield cards can transform (except TurnFaceUp/Down, Specialize, Unspecialize)
                if (!"TurnFaceUp".equals(mode) && !"TurnFaceDown".equals(mode)
                        && !"Unspecialize".equals(mode) && !"Specialize".equals(mode)
                        && !gameCard.isInPlay() && !sa.hasParam("ETB")) {
                    continue;
                }

                Card lki = CardCopyService.getLKICopy(gameCard);
                lki.forceTurnFaceUp();
                revealByOwner.computeIfAbsent(lki.getOwner(), k -> new CardCollection()).add(lki);
                if (validNewFace != null && !lki.isValid(validNewFace.split(","), p, host, sa)) {
                    invalidNewFaceCards.add(gameCard);
                }
            }
            for (Map.Entry<Player, CardCollection> entry : revealByOwner.entrySet()) {
                game.getAction().reveal(entry.getValue(), entry.getKey(), true, Localizer.getInstance().getMessage("lblRevealFaceDownCards"));
            }
        }

        for (final Card gameCard : cardsToProcess) {
            // Check if still in game
            Card gameCardState = game.getCardState(gameCard, null);
            if (gameCardState == null || !gameCard.equalsWithGameTimestamp(gameCardState)) {
                continue;
            }

            // Only battlefield cards can transform (except TurnFaceUp/Down, Specialize, Unspecialize)
            if (!"TurnFaceUp".equals(mode) && !"TurnFaceDown".equals(mode)
                    && !"Unspecialize".equals(mode) && !"Specialize".equals(mode)
                    && !gameCard.isInPlay() && !sa.hasParam("ETB")) {
                continue;
            }

            if (revealFirst && invalidNewFaceCards.contains(gameCard)) {
                continue;
            }

            // facedown non-Permanent can't turn faceup
            if ("TurnFaceUp".equals(mode) && gameCard.isFaceDown() && gameCard.isInPlay()) {
                boolean skipCard = false;
                if (gameCard.hasMergedCard()) {
                    for (final Card c : gameCard.getMergedCards()) {
                        if (!c.getState(CardStateName.Original).getType().isPermanent()) {
                            Card lki = CardCopyService.getLKICopy(c);
                            lki.forceTurnFaceUp();
                            game.getAction().reveal(new CardCollection(lki), lki.getOwner(), true, Localizer.getInstance().getMessage("lblFaceDownCardCantTurnFaceUp"));
                            skipCard = true;
                            break;
                        }
                    }
                } else if (!gameCard.getRules().getType().isPermanent()) {
                    Card lki = CardCopyService.getLKICopy(gameCard);
                    lki.forceTurnFaceUp();
                    game.getAction().reveal(new CardCollection(lki), lki.getOwner(), true, Localizer.getInstance().getMessage("lblFaceDownCardCantTurnFaceUp"));
                    skipCard = true;
                }
                if (skipCard) {
                    continue;
                }
            }

            if ("Transform".equals(mode) && !gameCard.canTransform(sa)) {
                continue;
            }

            if (optional) {
                String message = TextUtil.concatWithSpace("Transform", gameCard.getDisplayName(), "?");
                if (!p.getController().confirmAction(sa, PlayerActionConfirmMode.Random, message, gameCard, null)) {
                    return;
                }
            }

            boolean hasTransformed;
            if (sa.isTurnFaceUp()) {
                hasTransformed = gameCard.turnFaceUp(sa);
            } else if ("Specialize".equals(mode)) {
                hasTransformed = gameCard.changeCardState(mode, host.getChosenColor(), sa);
                host.setChosenColors(null);
            } else {
                hasTransformed = gameCard.changeCardState(mode, sa.getParam("NewState"), sa);
                if (hasTransformed && (sa.hasParam("FaceDownPower") || sa.hasParam("FaceDownToughness")
                        || sa.hasParam("FaceDownSetType") || sa.hasParam("FaceDownKeyword"))) {
                    CardFactoryUtil.setFaceDownState(gameCard, sa);
                }
            }

            if (hasTransformed) {
                if (sa.isMorphUp()) {
                    game.fireEvent(new GameEventAddLog(GameLogEntryType.STACK_RESOLVE, p + " has unmorphed " + gameCard.getDisplayName()));
                }
                if (sa.isManifestUp()) {
                    game.fireEvent(new GameEventAddLog(GameLogEntryType.STACK_RESOLVE, p + " has unmanifested " + gameCard.getDisplayName()));
                }
                game.fireEvent(new GameEventCardStatsChanged(gameCard));
                if (remChanged) {
                    host.addRemembered(gameCard);
                }
            }
        }
    }
}
