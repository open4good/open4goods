package org.open4goods.services.feedservice.service;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Import dates of the feeds of one load of the Awin feed list (GOU-5190): reads them, tells the frozen feeds from the
 * others, and counts the old ones in the log, whether or not the frozen feeds are left out.
 *
 * <p>The feed list is cached for a day, so a date can be older than the one of the file downloaded later: it judges a
 * feed over days, never the 48 hours of an offer.
 */
final class AwinImportAges {

    /** Logger of this class alone, kept at INFO in beta and prod (application.yml of the api). */
    private static final Logger LOGGER = LoggerFactory.getLogger(AwinImportAges.class);

    /** Feed list column: last time Awin imported the file of the merchant, in UTC. */
    static final String LAST_IMPORTED = "Last Imported";
    /** Feed list column: products of the feed at that import. */
    static final String PRODUCTS = "No of products";

    /** {@code 2026-12-24 09:16:00} or its ISO form, seconds optional; UTC without an offset. */
    private static final DateTimeFormatter IMPORT_DATE = new DateTimeFormatterBuilder()
            .append(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            .optionalStart().appendOffsetId().optionalEnd()
            .toFormatter();

    /** Ages counted in the log; the feeds older than the first one are listed. */
    private static final List<Duration> COUNTED_AGES = List.of(Duration.ofHours(48), Duration.ofDays(7), Duration.ofDays(30));

    private record OldFeed(String advertiserId, String name, String feedId, Instant importedAt, Duration age, long products,
            boolean frozen) {
    }

    private final Instant now;
    private final Duration maxAge;
    private final List<OldFeed> oldFeeds = new ArrayList<>();
    private int feeds;
    private int undated;

    /**
     * @param now    date of the load, which the ages are counted to
     * @param maxAge age from which a feed is frozen; {@code null}, zero or negative: none is
     */
    AwinImportAges(Instant now, Duration maxAge) {
        this.now = now;
        this.maxAge = maxAge == null || !maxAge.isPositive() ? null : maxAge;
    }

    /**
     * @param line feed list line
     * @return the import date of the feed (epoch ms), {@code null} when it is absent, unreadable or in the future
     */
    Long importedAt(Map<String, String> line) {
        String value = StringUtils.trimToNull(line.get(LAST_IMPORTED));
        if (value == null) {
            return null;
        }
        try {
            TemporalAccessor date = IMPORT_DATE.parseBest(value.replace(' ', 'T'), OffsetDateTime::from, LocalDateTime::from);
            Instant importedAt = date instanceof OffsetDateTime offset ? offset.toInstant()
                    : LocalDateTime.from(date).toInstant(ZoneOffset.UTC);
            return importedAt.toEpochMilli() <= 0 || importedAt.isAfter(now) ? null : importedAt.toEpochMilli();
        } catch (DateTimeException | ArithmeticException e) {
            return null;
        }
    }

    /**
     * Counts a feed to read.
     *
     * @param line       feed list line
     * @param importedAt its import date, as given by {@link #importedAt(Map)}
     * @return true when the feed is frozen: not to be read. Never for an unknown date, nor without a maximum age
     */
    boolean frozen(Map<String, String> line, Long importedAt) {
        feeds++;
        if (importedAt == null) {
            undated++;
            return false;
        }
        Instant date = Instant.ofEpochMilli(importedAt);
        Duration age = Duration.between(date, now);
        boolean frozen = maxAge != null && age.compareTo(maxAge) > 0;
        if (frozen || age.compareTo(COUNTED_AGES.getFirst()) > 0) {
            oldFeeds.add(new OldFeed(line.get("Advertiser ID"), line.get("Advertiser Name"),
                    line.get(AwinFeedService.FEED_ID), date, age, products(line), frozen));
        }
        return frozen;
    }

    /** One line for the whole list, then one per old feed, oldest first. Never the URL, which carries the API key. */
    void log() {
        String counts = COUNTED_AGES.stream().map(this::count).collect(Collectors.joining(", "));
        LOGGER.info("Awin feed imports: {} feeds, {} without a readable date; {}; {} left out (maximum age: {})", feeds, undated,
                counts, oldFeeds.stream().filter(OldFeed::frozen).count(), maxAge == null ? "none" : days(maxAge));
        oldFeeds.stream().sorted(Comparator.comparing(OldFeed::importedAt))
                .forEach(feed -> LOGGER.info("Awin feed {} of advertiser {} ({}): imported {}, {} ago, {} products{}",
                        feed.feedId(), feed.advertiserId(), feed.name(), feed.importedAt(), days(feed.age()), feed.products(),
                        feed.frozen() ? ", left out" : ""));
    }

    private String count(Duration age) {
        List<OldFeed> older = oldFeeds.stream().filter(feed -> feed.age().compareTo(age) > 0).toList();
        return "older than %s: %d (%d products)".formatted(days(age), older.size(),
                older.stream().mapToLong(OldFeed::products).sum());
    }

    private static String days(Duration duration) {
        return duration.toDays() < 3 ? duration.toHours() + " h" : duration.toDays() + " days";
    }

    /** @return the products of the feed, 0 when the list does not say */
    private static long products(Map<String, String> line) {
        String value = StringUtils.trimToEmpty(line.get(PRODUCTS));
        return StringUtils.isNumeric(value) && value.length() < 19 ? Long.parseLong(value) : 0;
    }
}
