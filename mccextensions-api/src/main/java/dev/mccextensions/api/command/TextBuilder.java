package dev.mccextensions.api.command;

import java.util.ArrayList;
import java.util.List;

public final class TextBuilder {
    private final List<TextComponent> parts = new ArrayList<>();

    public static TextBuilder create() {
        return new TextBuilder();
    }

    public TextBuilder append(String text) {
        return append(text, null, false, false, false, null, null, null);
    }

    public TextBuilder append(String text, TextComponent.Color color) {
        return append(text, color, false, false, false, null, null, null);
    }

    public TextBuilder appendClickable(String text, TextComponent.Color color, String hover,
                                       TextComponent.ClickAction action, String value) {
        return append(text, color, false, false, false, hover, action, value);
    }

    public TextBuilder append(String text, TextComponent.Color color, boolean bold, boolean italic,
                              boolean underlined, String hover, TextComponent.ClickAction action, String value) {
        parts.add(new TextComponent(text, color, bold, italic, underlined, hover, action, value, null));
        return this;
    }

    public TextComponent build() {
        if (parts.isEmpty()) {
            return TextComponent.plain("");
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return new TextComponent("", null, false, false, false, null, null, null, parts);
    }
}
