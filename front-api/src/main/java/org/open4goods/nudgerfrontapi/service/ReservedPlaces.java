package org.open4goods.nudgerfrontapi.service;

import java.util.Comparator;
import java.util.Optional;

import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;

import co.elastic.clients.elasticsearch._types.SortOptions;

/**
 * Order of the first places of a vertical (GOU-5744): the places the batch reserved to the products whose criteria are
 * filled in enough come first, then the order of the scores. One rule for every list "best ImpactScore first" of a
 * single vertical, in Elasticsearch or in memory. Lists over several verticals keep the order of the scores: a place in
 * one vertical does not compare with a place in another.
 */
final class ReservedPlaces {

    /** Best place first; a product without reserved place comes after them all, tied with the other ones. */
    static final Comparator<Product> FIRST = Comparator.comparingLong(ReservedPlaces::place);

    private ReservedPlaces() {
    }

    /**
     * Whether the places of a vertical are reserved in this environment.
     */
    static boolean isActive(VerticalConfig vertical) {
        return vertical != null && vertical.getImpactScoreConfig() != null
                && vertical.getImpactScoreConfig().reservedPlaces() != null;
    }

    /**
     * Sort key putting the reserved places first, before the score order.
     *
     * @return empty when the vertical reserves no place, or when its last batch ran before the rule was turned on
     */
    static Optional<SortOptions> sort(ProductRepository repository, VerticalConfig vertical) {
        if (!isActive(vertical)) {
            return Optional.empty();
        }
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        return Optional.ofNullable(repository.firstReservedRanking(vertical.getId(), config.effectiveMethodologyVersion(),
                config.getMethodologyRevision(), config.getCohortMarkets())).map(ProductRepository::reservedPlacesSort);
    }

    /**
     * How the rule moves a product from the order of the scores.
     *
     * @param placedAfter number of products placed after it ({@code scores.ECOSCORE.ranking})
     * @return {@code RESERVED} when it comes before a better score, {@code HELD_BACK} when a lower score comes before
     *         it, {@code null} otherwise, a product placed behind holders of the same score only included
     */
    static String placement(EcoScoreRanking ranking, long placedAfter) {
        if (ranking.passesBetterScores()) {
            return "RESERVED";
        }
        return ranking.passedByLowerScores(placedAfter) ? "HELD_BACK" : null;
    }

    private static long place(Product product) {
        EcoScoreRanking ranking = product.getRanking();
        return ranking != null && ranking.holdsReservedPlace() ? ranking.getGlobalPosition() : Long.MAX_VALUE;
    }
}
