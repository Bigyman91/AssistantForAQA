package ru.negorkin.uicoverage.core.model;

/**
 * Screenshot of a page taken when it was first scanned; element {@link Rect}s refer to it.
 *
 * @param file     file name inside {@code <output-dir>/screenshots/}
 * @param width    image width in CSS pixels (rects use the same unit)
 * @param height   image height in CSS pixels
 * @param fullPage whole document (Chrome) or just the viewport (other browsers)
 */
public record PageScreenshot(String file, int width, int height, boolean fullPage) {}
