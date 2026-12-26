package org.open4goods.model.vertical;

import java.time.LocalDate;

/**
 * Buying guide listed for one edition, read from the front matter of its Markdown file.
 *
 * @param slug         last segment of its URL: the file name without {@code .md}
 * @param title        title, {@code null} when the front matter has none
 * @param lastModified date of its last change, {@code null} when the front matter has none
 */
public record BuyingGuide(String slug, String title, LocalDate lastModified) {
}
