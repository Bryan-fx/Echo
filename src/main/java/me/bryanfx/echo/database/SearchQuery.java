package me.bryanfx.echo.database;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A history search: free text, one player, or everything near a point. */
public record SearchQuery(Mode mode, String text, String world, int x, int y, int z, int radius, int limit) {

    public enum Mode { TEXT, PLAYER, NEAR }

    public static SearchQuery text(String text, int limit) {
        return new SearchQuery(Mode.TEXT, text, null, 0, 0, 0, 0, limit);
    }

    public static SearchQuery player(String name, int limit) {
        return new SearchQuery(Mode.PLAYER, name, null, 0, 0, 0, 0, limit);
    }

    public static SearchQuery near(String world, int x, int y, int z, int radius, int limit) {
        return new SearchQuery(Mode.NEAR, null, world, x, y, z, radius, limit);
    }

    /** Search variants so "diamonds" finds DIAMOND and "diamond ore" finds DIAMOND_ORE. */
    public static List<String> variants(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        Set<String> set = new LinkedHashSet<>();
        set.add(t);
        set.add(t.replace(' ', '_'));
        if (t.length() > 3 && t.endsWith("s")) {
            String singular = t.substring(0, t.length() - 1);
            set.add(singular);
            set.add(singular.replace(' ', '_'));
        }
        return List.copyOf(set);
    }

    /** Escapes LIKE wildcards using '!' as the escape character. */
    public static String escapeLike(String input) {
        return input.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
