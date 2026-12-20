package org.open4goods.api.services.imagetext;

/**
 * One line of text found in an image (GOU-4567). Positions and sizes do not depend on the resolution.
 *
 * @param centerX    horizontal center, as a share of the image width
 * @param centerY    vertical center, as a share of the image height
 * @param width      width of the upright bounding box, as a share of the image <b>height</b>
 * @param height     height of the upright bounding box, as a share of the image height
 * @param characters letters and digits read in the box
 * @param score      mean confidence of the reading, 0 to 1
 */
public record TextBox(double centerX, double centerY, double width, double height, int characters, double score) {
}
