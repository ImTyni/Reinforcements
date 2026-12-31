package me.reinforce;

import java.util.Locale;

public enum Tier {
    WOODEN, STONE, IRON, DIAMOND, NETHERITE;

    public int level() { return ordinal() + 1; }
    public String id() { return name().toLowerCase(Locale.ROOT); }

    public static Tier parse(String s) {
        if (s == null) return null;
        for (Tier t : values()) if (t.name().equalsIgnoreCase(s)) return t;
        return null;
    }
}
