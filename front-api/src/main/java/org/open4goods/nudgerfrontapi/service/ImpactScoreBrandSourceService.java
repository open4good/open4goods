package org.open4goods.nudgerfrontapi.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.open4goods.brand.model.ServiceBarometerEdition;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.BrandReliabilityScore;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreBrandSourceDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Brand part of a vertical's ImpactScore as the category method and the brand page show it (GOU-4438): each active
 * brand criterion with its weight and the source edition the api batch reads. Read from the active matrix and the
 * brand referential only ({@link ServiceBarometerEdition#inForce}, the batch rule): never derived from the
 * ImpactScore. Nothing is returned while no brand criterion is active for the vertical, so that the JSON is unchanged.
 */
@Service
public class ImpactScoreBrandSourceService {

    private final BrandService brandService;
    private final Clock clock;

    @Autowired
    public ImpactScoreBrandSourceService(BrandService brandService) {
        // The api batch dates the edition in force with LocalDate.now(), in the default zone
        this(brandService, Clock.systemDefaultZone());
    }

    /**
     * @param brandService the brand referential
     * @param clock        clock that dates the edition in force
     */
    public ImpactScoreBrandSourceService(BrandService brandService, Clock clock) {
        this.brandService = brandService;
        this.clock = clock;
    }

    /**
     * @param vertical the vertical, may be {@code null}
     * @return one entry per active brand criterion, in the order of the matrix; {@code null} when none is active
     */
    public List<ImpactScoreBrandSourceDto> sources(VerticalConfig vertical) {
        Map<String, Double> weights = vertical == null ? null
                : ImpactScoreBrandCriteriaMapping.activeWeights(vertical.getImpactScoreConfig());
        if (weights == null) {
            return null;
        }
        Optional<ServiceBarometerEdition> edition = ServiceBarometerEdition
                .inForce(brandService.getReferential().getServiceBarometerEditions(), LocalDate.now(clock))
                .filter(candidate -> candidate.getFamilies().stream()
                        .anyMatch(family -> family.getVerticalIds().contains(vertical.getId())));
        return weights.entrySet().stream()
                .map(entry -> new ImpactScoreBrandSourceDto(entry.getKey(), BrandReliabilityScore.SOURCE,
                        edition.map(ServiceBarometerEdition::getEdition).orElse(null),
                        edition.map(ServiceBarometerEdition::publishedDate).map(LocalDate::toString).orElse(null),
                        edition.map(ServiceBarometerEdition::getUrl).orElse(null),
                        entry.getValue()))
                .toList();
    }
}
