package org.open4goods.nudgerfrontapi.service;

import java.util.List;
import java.util.stream.Stream;

import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final VariantsProperties variants;

    /**
     * @param verticalsConfigService vertical configurations
     * @param properties             verticals whose joined view is on in this environment
     * @param variants               verticals whose lines are on in this environment
     */
    @Autowired
    public SameProductViewService(VerticalsConfigService verticalsConfigService, SameProductProperties properties,
            VariantsProperties variants) {
        this.verticalsConfigService = verticalsConfigService;
        this.properties = properties;
        this.variants = variants;
    }

    /** Without any vertical whose lines are turned on by the environment. */
    public SameProductViewService(VerticalsConfigService verticalsConfigService, SameProductProperties properties) {
        this(verticalsConfigService, properties, new VariantsProperties());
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
        return asked && (StringUtils.hasText(verticalId) ? isEnabled(verticalId) : !joinedVerticals().isEmpty());
    }

    /**
     * Whether the cards and the counts of a vertical have one entry per line (ADR 0031 section 4, GOU-5763), the rule
     * of {@link ProductVariantsService#isEnabled}.
     *
     * @param verticalId vertical of a list, may be {@code null}
     * @return whether its lines are on
     */
    public boolean hasLines(String verticalId) {
        return StringUtils.hasText(verticalId)
                && VariantLines.isEnabled(verticalsConfigService.getConfigById(verticalId), variants.getEnabledVerticals());
    }

    /**
     * Whether a page of a vertical shows the offers of its exact duplicates outside the lists with one entry per line:
     * the joined view, or the lines, whose pages join the same way (ADR 0031). The Google CSS feed has its own rule:
     * {@link #isEnabled}, or {@code variants.enabled} or {@code variants.google} of the YAML, without the verticals that
     * the environment lists (GOU-5783).
     *
     * @param verticalId vertical of a page, may be {@code null}
     * @return whether its page, its card in a text search and its suggestion add the offers of its twins
     */
    public boolean joinsDuplicates(String verticalId) {
        return isEnabled(verticalId) || hasLines(verticalId);
    }

    /**
     * {@link #applies} for the cards and the counts, the only answers that group the pages of a line: the full search
     * keeps one product per page, for the score distributions and the brand shares.
     *
     * @param asked      whether the caller asks for the joined view
     * @param verticalId vertical of the list, {@code null} for a search on several ones
     * @return whether the answer may hold joined offers or lines
     */
    public boolean appliesToCards(boolean asked, String verticalId) {
        return applies(asked, verticalId) || asked && hasLines(verticalId);
    }

    /**
     * @return the ids of the verticals for which {@link #joinsDuplicates} is true
     */
    public List<String> joinedVerticals() {
        return Stream.concat(enabledVerticals().stream(), lineVerticals().stream()).distinct().toList();
    }

    /**
     * @return the ids of the verticals whose lines are on
     */
    public List<String> lineVerticals() {
        return verticalsConfigService.getConfigsWithoutDefault().stream()
                .filter(vertical -> VariantLines.isEnabled(vertical, variants.getEnabledVerticals()))
                .map(VerticalConfig::getId).toList();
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
