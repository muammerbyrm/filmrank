package com.animeswipe.model;
public enum Reaction {
    LIKE(1.0),
    DISLIKE(-1.0),
    ADD_TO_LIBRARY(2.0),
    WATCHING(2.0),
    WATCHED(3.0);

    private final double weightDelta;

    Reaction(double weightDelta) {
        this.weightDelta = weightDelta;
    }

    public double getWeightDelta() {
        return weightDelta;
    }
}
