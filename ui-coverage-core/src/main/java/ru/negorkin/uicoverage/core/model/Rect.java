package ru.negorkin.uicoverage.core.model;

/** Element box in page (document) coordinates, CSS pixels — as on the page screenshot. */
public record Rect(int x, int y, int width, int height) {

    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isEmpty() {
        return width <= 0 || height <= 0;
    }
}
