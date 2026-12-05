package com.dcaidc.dcmarket;

/** Video aspect ratios accepted by supported models. */
public enum AspectRatio {
    R16_9("16:9"), R9_16("9:16"), R1_1("1:1"), R4_3("4:3"), R3_4("3:4"), R21_9("21:9"), ADAPTIVE("adaptive");

    private final String value;

    AspectRatio(String value) { this.value = value; }

    /** Returns the value used in video requests. */
    public String value() { return value; }
}
