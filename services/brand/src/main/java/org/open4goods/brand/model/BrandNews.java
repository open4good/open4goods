package org.open4goods.brand.model;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.databind.JsonNode;

/**
 * A press article about a brand, collected from GDELT and validated by a human
 * before publication, as listed in the {@code news} array of a company file.
 *
 * <pre>{@code
 * "news": [
 *   { "brand": "SAMSUNG", "title": "...", "url": "https://www.example.fr/article", "domain": "example.fr",
 *     "language": "fr", "seenAt": "2026-12-15T08:30:00Z", "collectedFrom": "GDELT",
 *     "review": { "by": "goulven", "at": "2026-12-22T10:15:00Z", "ref": "GOU-4481/<interactionId>" } }
 * ]
 * }</pre>
 *
 * <p>An article is kept only when {@link #rejectionReason()} is empty; the
 * others are dropped with a warning when the company is loaded (see
 * {@link Company#setNews}). An article is never a controversy and never enters
 * the ImpactScore nor {@code BRAND_RELIABILITY}. The 12-month window and the
 * per-brand limit are applied by the consumer, not here.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BrandNews {

    /** The only accepted reviewer. */
    public static final String REVIEWER = "goulven";
    /** The only accepted collection source. */
    public static final String SOURCE_GDELT = "GDELT";
    /** The only accepted article language. */
    public static final String LANGUAGE_FR = "fr";
    /** Longest accepted title, in characters. */
    public static final int MAX_TITLE_LENGTH = 300;

    private static final Pattern REVIEW_REF = Pattern.compile(
            "GOU-[1-9][0-9]*/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /**
     * Opening, closing or special markup tag, as HTML reads it ({@code <} directly followed by a letter):
     * {@code <b>}, {@code </a>}, {@code <!--}, {@code <!DOCTYPE}, {@code <?xml}; {@code "a < b"} is plain text.
     */
    private static final Pattern HTML_TAG = Pattern.compile("<(?:[/!?]?[a-zA-Z]|!--)");
    private static final String WWW = "www.";

    /** Canonical name of the brand the article is about. */
    private String brand;
    /** Original title of the article, plain text. */
    private String title;
    /** {@code https} URL of the article. */
    private String url;
    /** Host of {@link #url} without {@code www.}. */
    private String domain;
    /** Language of the article ({@code fr}). */
    private String language;
    /** GDELT {@code seendate}: when GDELT collected the article (not its publication date), ISO 8601 UTC. */
    private String seenAt;
    /** Collection source ({@code GDELT}). */
    private String collectedFrom;
    /** Human validation of the article. */
    private BrandNewsReview review;

    /**
     * Reads an article leniently: a field of an unexpected JSON type reads as
     * {@code null}, so the article fails its rules instead of failing the load.
     *
     * @param node one element of the {@code news} array
     * @return the article, never {@code null}
     */
    public static BrandNews fromJson(JsonNode node) {
        BrandNews news = new BrandNews();
        news.setBrand(string(node, "brand"));
        news.setTitle(string(node, "title"));
        news.setUrl(string(node, "url"));
        news.setDomain(string(node, "domain"));
        news.setLanguage(string(node, "language"));
        news.setSeenAt(string(node, "seenAt"));
        news.setCollectedFrom(string(node, "collectedFrom"));
        JsonNode review = node.path("review");
        if (review.isObject()) {
            BrandNewsReview read = new BrandNewsReview();
            read.setBy(string(review, "by"));
            read.setAt(string(review, "at"));
            read.setRef(string(review, "ref"));
            news.setReview(read);
        }
        return news;
    }

    /**
     * @return the first rule the article breaks, empty when it can be shown
     */
    public Optional<String> rejectionReason() {
        if (StringUtils.isBlank(brand)) {
            return Optional.of("missing brand");
        }
        if (review == null || !REVIEWER.equals(review.getBy())) {
            return Optional.of("review.by is not " + REVIEWER);
        }
        if (review.getRef() == null || !REVIEW_REF.matcher(review.getRef()).matches()) {
            return Optional.of("review.ref is not GOU-<n>/<interactionId>");
        }
        Optional<Instant> reviewedAt = instant(review.getAt());
        if (reviewedAt.isEmpty()) {
            return Optional.of("review.at is not an ISO 8601 date-time");
        }
        Optional<Instant> seen = seenAtInstant();
        if (seen.isEmpty()) {
            return Optional.of("seenAt is not an ISO 8601 date-time");
        }
        if (reviewedAt.get().isBefore(seen.get())) {
            return Optional.of("review.at is before seenAt");
        }
        Optional<String> host = httpsHost(url);
        if (host.isEmpty()) {
            return Optional.of("url is not an absolute https URL");
        }
        if (!host.get().equals(domain)) {
            return Optional.of("domain " + domain + " does not match url host " + host.get());
        }
        if (!isPlainTitle(title)) {
            return Optional.of("title is blank, longer than " + MAX_TITLE_LENGTH
                    + " characters or holds markup or control characters");
        }
        if (!SOURCE_GDELT.equals(collectedFrom)) {
            return Optional.of("collectedFrom is not " + SOURCE_GDELT);
        }
        if (!LANGUAGE_FR.equals(language)) {
            return Optional.of("language is not " + LANGUAGE_FR);
        }
        return Optional.empty();
    }

    /**
     * @return {@link #seenAt} as an instant, empty when it is not an ISO 8601
     *         date-time with offset
     */
    public Optional<Instant> seenAtInstant() {
        return instant(seenAt);
    }

    /**
     * @param url candidate article URL
     * @return its lower-case host without {@code www.}, empty unless it is an
     *         absolute {@code https} URL with a host
     */
    static Optional<String> httpsHost(String url) {
        if (url == null) {
            return Optional.empty();
        }
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || StringUtils.isBlank(uri.getHost())) {
                return Optional.empty();
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return Optional.of(host.startsWith(WWW) ? host.substring(WWW.length()) : host);
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    private static boolean isPlainTitle(String title) {
        if (StringUtils.isBlank(title) || title.codePointCount(0, title.length()) > MAX_TITLE_LENGTH) {
            return false;
        }
        return title.codePoints().noneMatch(Character::isISOControl) && !HTML_TAG.matcher(title).find();
    }

    private static String string(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.stringValue() : null;
    }

    private static Optional<Instant> instant(String value) {
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(OffsetDateTime.parse(value).toInstant());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getDomain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = domain;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getSeenAt() {
        return seenAt;
    }

    public void setSeenAt(String seenAt) {
        this.seenAt = seenAt;
    }

    public String getCollectedFrom() {
        return collectedFrom;
    }

    public void setCollectedFrom(String collectedFrom) {
        this.collectedFrom = collectedFrom;
    }

    public BrandNewsReview getReview() {
        return review;
    }

    public void setReview(BrandNewsReview review) {
        this.review = review;
    }
}
