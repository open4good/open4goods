package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreBrandSourceDto;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * Brand part of a vertical (GOU-4438): weight of the active matrix and edition in force of the referential, as the api
 * batch reads it; nothing while the criterion is inactive.
 */
class ImpactScoreBrandSourceServiceTest {

    /** 2026 covers washing-machine; 2027, published later, covers dishwasher only. */
    static final String REFERENTIAL = """
            {
              "version": 3,
              "serviceBarometerEditions": [
                { "edition": "2026", "publishedAt": "2026-03-12", "url": "https://example.org/barometre-2026",
                  "families": [ { "family": "lave-linge-hublot", "verticalIds": ["washing-machine"] } ] },
                { "edition": "2027", "publishedAt": "2027-03-15", "url": "https://example.org/barometre-2027",
                  "families": [ { "family": "lave-vaisselle", "verticalIds": ["dishwasher"] } ] }
              ],
              "brands": []
            }
            """;

    static BrandService brandService() throws Exception {
        return new BrandService(mock(RemoteFileCachingService.class), new SerialisationService(), () -> REFERENTIAL,
                id -> {
                    throw new IllegalArgumentException("Not found: " + id);
                });
    }

    static ImpactScoreBrandSourceService service(String today) throws Exception {
        return new ImpactScoreBrandSourceService(brandService(),
                Clock.fixed(Instant.parse(today + "T12:00:00Z"), ZoneOffset.UTC));
    }

    /**
     * @param brandCriteriaEnabled the flag {@code impactscore.brand-reliability-verticals} lists the vertical
     * @return a V2 vertical weighting {@code BRAND_RELIABILITY} at 0.05
     */
    static VerticalConfig vertical(String id, boolean brandCriteriaEnabled) {
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        v2.setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.05)));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        impactScoreConfig.setV2(v2);
        impactScoreConfig.setMethodologyVersionOverride(2);
        impactScoreConfig.setBrandCriteriaEnabled(brandCriteriaEnabled);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId(id);
        vertical.setImpactScoreConfig(impactScoreConfig);
        return vertical;
    }

    @Test
    void inactiveCriterion_givesNothing() throws Exception {
        ImpactScoreBrandSourceService service = service("2026-12-18");

        assertThat(service.sources(vertical("washing-machine", false))).isNull();
        assertThat(service.sources(null)).isNull();
        VerticalConfig v1 = vertical("washing-machine", true);
        v1.getImpactScoreConfig().setMethodologyVersionOverride(1);
        assertThat(service.sources(v1)).as("V1 never takes the brand").isNull();
    }

    @Test
    void activeCriterion_givesWeightAndEditionInForce() throws Exception {
        assertThat(service("2026-12-18").sources(vertical("washing-machine", true))).containsExactly(
                new ImpactScoreBrandSourceDto("BRAND_RELIABILITY", "FNAC_DARTY_SERVICE_BAROMETER", "2026",
                        "2026-03-12", "https://example.org/barometre-2026", 0.05));
    }

    @Test
    void editionInForceWithoutFamilyForTheVertical_givesNoEdition() throws Exception {
        // 2027 replaces 2026 entirely: it no longer covers washing-machine, whose products get no value
        assertThat(service("2027-06-01").sources(vertical("washing-machine", true))).containsExactly(
                new ImpactScoreBrandSourceDto("BRAND_RELIABILITY", "FNAC_DARTY_SERVICE_BAROMETER", null, null, null,
                        0.05));
        assertThat(service("2027-06-01").sources(vertical("dishwasher", true)).getFirst().edition())
                .isEqualTo("2027");
    }

    @Test
    void editionOlderThan24Months_givesNoEdition() throws Exception {
        assertThat(service("2029-03-15").sources(vertical("dishwasher", true)).getFirst().edition())
                .as("last day of validity of 2027").isEqualTo("2027");
        assertThat(service("2029-03-16").sources(vertical("dishwasher", true)).getFirst().edition()).isNull();
        assertThat(service("2026-03-11").sources(vertical("washing-machine", true)).getFirst().edition())
                .as("before any publication").isNull();
    }
}
