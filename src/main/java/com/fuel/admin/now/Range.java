package com.fuel.admin.now;

/** Periodo que elige el selector de la web: hoy, 7 días o 30 días. */
public enum Range {
    TODAY("today", 1),
    DAYS_7("7d", 7),
    DAYS_30("30d", 30);

    private final String code;
    private final int days;

    Range(String code, int days) {
        this.code = code;
        this.days = days;
    }

    public String code() {
        return code;
    }

    public int days() {
        return days;
    }

    public static Range parse(String value) {
        for (Range r : values()) {
            if (r.code.equalsIgnoreCase(value)) {
                return r;
            }
        }
        throw new IllegalArgumentException("range debe ser today, 7d o 30d");
    }
}
