package com.dcaidc.dcmarket;

/** Video resolution presets accepted by supported models. */
public enum Resolution {
    P480("480p"), P720("720p"), P1080("1080p");

    private final String value;

    Resolution(String value) { this.value = value; }

    /** Returns the value used in video requests. */
    public String value() { return value; }
}
