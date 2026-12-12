package dev.mccextensions.adapter.kisde1122.bridge;

import com.google.gson.JsonObject;
import dev.mccextensions.api.command.TextBuilder;
import dev.mccextensions.api.command.TextComponent;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class TextTest {
    @Test
    public void retainsSiblingStyleAndInteractions() {
        TextComponent text = TextBuilder.create().append("prefix")
                .appendClickable("go", TextComponent.Color.DARK_BLUE, "hint",
                        TextComponent.ClickAction.SUGGEST_COMMAND, "/help").build();
        JsonObject part = KisdeServerBridge.textJson(text).getAsJsonArray("extra").get(1).getAsJsonObject();
        assertEquals("dark_blue", part.get("color").getAsString());
        assertEquals("hint", part.getAsJsonObject("hoverEvent").get("value").getAsString());
        assertEquals("suggest_command", part.getAsJsonObject("clickEvent").get("action").getAsString());
    }
}
