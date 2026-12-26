package org.open4goods.services.feedservice.config;

import java.time.LocalDate;
import java.util.Set;

import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.util.StringUtils;

/**
 * Declares that a merchant also delivers the offers of some of its feeds to a second market (ADR 0025, section 4,
 * GOU-5237). Feeds and verticals are allow-lists: a feed does not say what its merchant refuses to deliver abroad, so
 * what is not listed gives no offer.
 *
 * @param programId    programme of the merchant on the network (Awin {@code Advertiser ID})
 * @param market       second market, not {@link Market#FR}
 * @param feedIds      feeds of the programme (Awin {@code Feed ID}) whose offers the merchant delivers there
 * @param verticals    ids of the verticals whose products get an offer there
 * @param evidenceUrl  public page of the merchant that says so
 * @param evidenceDate day this page was read
 */
public record SecondMarketDeclaration(String programId, Market market, Set<String> feedIds, Set<String> verticals,
        String evidenceUrl, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate evidenceDate) {

    @ConstructorBinding
    public SecondMarketDeclaration {
        feedIds = feedIds == null ? Set.of() : Set.copyOf(feedIds);
        verticals = verticals == null ? Set.of() : Set.copyOf(verticals);
    }

    /**
     * @return whether nothing is missing: an incomplete declaration, without evidence for example, gives no offer
     */
    public boolean isComplete() {
        return StringUtils.hasText(programId) && market != null && market != Market.FR && !feedIds.isEmpty()
                && !verticals.isEmpty() && StringUtils.hasText(evidenceUrl) && evidenceDate != null;
    }

    /**
     * @param programId programme of a feed
     * @param feedId    id of the feed
     * @return whether the feed is listed
     */
    public boolean covers(String programId, String feedId) {
        return feedId != null && this.programId.equals(programId) && feedIds.contains(feedId);
    }

    /**
     * @return what the offers of the feed carry of this declaration
     */
    public SecondMarket secondMarket() {
        return new SecondMarket(market, verticals);
    }
}
