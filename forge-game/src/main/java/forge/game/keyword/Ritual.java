package forge.game.keyword;

import forge.game.cost.Cost;

/**
 * Ritual keyword, scripted as {@code K:Ritual:<CMC>:<mana cost>} (e.g. {@code K:Ritual:4:W W}).
 * Two values are supplied to the reminder text: the CMC threshold and the mana cost.
 */
public class Ritual extends KeywordWithCost {
    private String ritualCMC;

    public Ritual() {
    }

    @Override
    protected void parse(String details) {
        // details is "<CMC>:<mana cost>", e.g. "4:W W"
        String[] parts = details.split(":", 2);
        ritualCMC = parts.length > 0 ? parts[0].trim() : "";
        if (parts.length > 1 && !parts[1].trim().isEmpty()) {
            super.parse(parts[1].trim());
        } else {
            costString = "";
        }
    }

    @Override
    public String costReminderText() {
        if (costString == null || costString.isEmpty()) {
            return new Cost(getHostCard().getManaCost(), false).toSimpleString();
        }
        return super.costReminderText();
    }

    @Override
    protected String formatReminderText(String reminderText) {
        if (reminderText.contains("%")) {
            return String.format(reminderText, ritualCMC, costReminderText());
        }
        return reminderText;
    }

    @Override
    public String getTitle() {
        return getKeyword().toString() + " " + ritualCMC + " — " + getTitleCost();
    }
}
