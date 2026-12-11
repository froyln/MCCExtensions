package dev.mccextensions.api.command;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class CommandCompletions {
    private CommandCompletions() {}

    public static List<String> matchingPrefix(String input, Collection<String> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        String prefix = input == null ? "" : input.toLowerCase(Locale.ENGLISH);
        List<String> out = new ArrayList<>();
        for (String c : candidates) {
            if (c != null && c.toLowerCase(Locale.ENGLISH).startsWith(prefix)) {
                out.add(c);
            }
        }
        Collections.sort(out);
        return out;
    }

    public static List<String> matchingPrefix(String input, String... candidates) {
        List<String> list = new ArrayList<>();
        if (candidates != null) {
            Collections.addAll(list, candidates);
        }
        return matchingPrefix(input, list);
    }
}
