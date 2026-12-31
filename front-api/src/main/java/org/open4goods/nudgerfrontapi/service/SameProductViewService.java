package org.open4goods.nudgerfrontapi.service;

import java.util.List;

import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Verticals whose joined view is on (ADR 0027, GOU-5504): a page of the same product carries the offers of the others,
 * and the lists show them on the head of the group. Same rule as the api ({@link SameProductGroups#isEnabled}). Off everywhere
 * by default.
 */
@Service
public class SameProductViewService {

    private final VerticalsConfigService verticalsConfigService;
    private final SameProductProperties properties;

    public SameProductViewService(VerticalsConfigService verticalsConfigService, SameProductProperties properties) {
        this.verticalsConfigService = verticalsConfigService;
        this.properties = properties;
    }

    /**
     * @param verticalId vertical of a page or of a list, may be {@code null}
     * @return whether its joined view is on
     */
    public boolean isEnabled(String verticalId) {
        return StringUtils.hasText(verticalId) && SameProductGroups.isEnabled(
                verticalsConfigService.getConfigById(verticalId), properties.getEnabledVerticals());
    }

    /**
     * Whether the pages of a vertical link their near model (GOU-5753), whatever its joined view.
     *
     * @param verticalId vertical of a page, may be {@code null}
     * @return whether its near models are on
     */
    public boolean isNearModelEnabled(String verticalId) {
        return StringUtils.hasText(verticalId) && SameProductGroups.isNearModelEnabled(
                verticalsConfigService.getConfigById(verticalId), properties.getNearModelVerticals());
    }

    /**
     * Drops a request for the joined view that changes nothing, so that the caches of {@link SearchService} do not store
     * the same answer twice.
     *
     * @param asked      whether the caller asks for the joined view
     * @param verticalId vertical of the list, {@code null} for a search on several ones
     * @return whether the answer may hold joined offers
     */
    public boolean applies(boolean asked, String verticalId) {
        return asked && (StringUtils.hasText(verticalId) ? isEnabled(verticalId) : !enabledVerticals().isEmpty());
    }

    /**
     * @return the ids of the verticals whose joined view is on
     */
    public List<String> enabledVerticals() {
        return verticalsConfigService.getConfigsWithoutDefault().stream()
                .filter(vertical -> SameProductGroups.isEnabled(vertical, properties.getEnabledVerticals()))
                .map(VerticalConfig::getId).toList();
    }
}
