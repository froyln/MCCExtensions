package dev.mccextensions.api.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TextComponent {
    public enum Color {
        BLACK, DARK_BLUE, DARK_GREEN, DARK_AQUA, DARK_RED, DARK_PURPLE, GOLD, GRAY,
        DARK_GRAY, BLUE, GREEN, AQUA, RED, LIGHT_PURPLE, YELLOW, WHITE
    }

    public enum ClickAction {
        RUN_COMMAND, SUGGEST_COMMAND, OPEN_URL
    }

    private final String text;
    private final Color color;
    private final boolean bold;
    private final boolean italic;
    private final boolean underlined;
    private final String hoverText;
    private final ClickAction clickAction;
    private final String clickValue;
    private final List<TextComponent> siblings;

    TextComponent(String text, Color color, boolean bold, boolean italic, boolean underlined,
                  String hoverText, ClickAction clickAction, String clickValue, List<TextComponent> siblings) {
        this.text = text == null ? "" : text;
        this.color = color;
        this.bold = bold;
        this.italic = italic;
        this.underlined = underlined;
        this.hoverText = hoverText;
        this.clickAction = clickAction;
        this.clickValue = clickValue;
        this.siblings = siblings == null ? Collections.<TextComponent>emptyList() : Collections.unmodifiableList(new ArrayList<>(siblings));
    }

    public static TextComponent plain(String text) {
        return new TextComponent(text, null, false, false, false, null, null, null, null);
    }

    public String text() { return text; }
    public Color color() { return color; }
    public boolean bold() { return bold; }
    public boolean italic() { return italic; }
    public boolean underlined() { return underlined; }
    public String hoverText() { return hoverText; }
    public ClickAction clickAction() { return clickAction; }
    public String clickValue() { return clickValue; }
    public List<TextComponent> siblings() { return siblings; }

    public String toPlainText() {
        StringBuilder sb = new StringBuilder(text);
        for (TextComponent sibling : siblings) {
            sb.append(sibling.toPlainText());
        }
        return sb.toString();
    }
}
