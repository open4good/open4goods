package org.open4goods.nudgerfrontapi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.math.NumberUtils;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.product.ProductNearModelDifferenceDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductNearModelDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Near model of a page that the batch left separate from the others of its brand and base model (ADR 0027, GOU-5753):
 * which page to link, and the difference to show.
 *
 * <p>The verdict is read as the batch stored it in {@code modelGroup}, never computed again. Incomplete or unknown
 * evidence gives no difference, and no valid page to link gives nothing: the product page is served in every case.</p>
 */
@Service
public class ProductNearModelService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductNearModelService.class);

    /** {@link Evidence#name()} of a title that sells the appliance with another one. */
    private static final String BUNDLE = "BUNDLE";

    /** {@link Evidence#name()} of two pages whose titles give two colours; the values are families of the vertical. */
    private static final String COLOR = "COLOR";

    /**
     * Attributes whose name repeats their unit in brackets ("Diagonale (en pouces)"). Elsewhere the brackets carry a
     * meaning, with or without a unit: "Consommation électrique (SDR)", "Niveau sonore (essorage)".
     */
    private static final Set<String> UNIT_IN_NAME = Set.of("DIAGONALE_POUCES");

    private static final int MAX_DECIMALS = 2;

    /** What the choice, the name and the path of the other page read; not the twins, stored in {@code modelGroup}. */
    private static final String[] CANDIDATE_FIELDS = { "id", "vertical", "names", "offerNames",
            "attributes.referentielAttributes", "modelGroup.vertical", "modelGroup.relation", "modelGroup.head" };

    private final ProductRepository repository;
    private final SameProductViewService sameProductViewService;

    public ProductNearModelService(ProductRepository repository, SameProductViewService sameProductViewService) {
        this.repository = repository;
        this.sameProductViewService = sameProductViewService;
    }

    /**
     * Near model of a product page. Reads the other pages in one request, and nothing when the vertical is off or when
     * the verdict asks for no link.
     *
     * @param product product of the page
     * @param vConfig the product's vertical, {@code null} when unknown
     * @param edition edition of the site
     * @return the near model, or {@code null} when none applies
     */
    public ProductNearModelDto map(Product product, VerticalConfig vConfig, Edition edition) {
        ProductModelGroup group = product.getModelGroup();
        if (group == null || group.getRelation() != Relation.UNCERTAIN || !isOfVertical(group, product)
                || !sameProductViewService.isNearModelEnabled(product.getVertical())) {
            return null;
        }
        if (group.getConfidence() == Confidence.UNPROVEN) {
            return toDto(Confidence.UNPROVEN, unprovenTarget(product, vConfig, edition), null, vConfig, edition);
        }
        if (group.getConfidence() == Confidence.CONTRADICTED) {
            Evidence contradiction = firstContradiction(product);
            if (contradiction == null) {
                return null;
            }
            Product target = readCandidates(List.of(id(contradiction.otherGtin())), product, vConfig, edition).stream()
                    .findFirst().orElse(null);
            return toDto(Confidence.CONTRADICTED, target, difference(contradiction, vConfig, edition), vConfig, edition);
        }
        return null;
    }

    private static ProductNearModelDto toDto(Confidence confidence, Product target,
            ProductNearModelDifferenceDto difference, VerticalConfig vConfig, Edition edition) {
        return target == null ? null : new ProductNearModelDto(confidence.name(), target.getId(),
                ProductMappingService.resolvePreferredName(target, edition),
                ProductCanonicalUrl.fullSlug(target, vConfig, edition), difference);
    }

    /**
     * Page to link from an unproven one, among the other candidates: the head of the joined pages, else the master
     * page, else the first one by GTIN.
     */
    private Product unprovenTarget(Product product, VerticalConfig vConfig, Edition edition) {
        // Not ProductDuplicateGroups.activeGroup, which drops a group without master page
        ProductDuplicateGroup duplicates = product.getDuplicateGroup();
        if (duplicates == null || !Objects.equals(duplicates.getVertical(), product.getVertical())) {
            return null;
        }
        List<Long> others = duplicates.getGtins().stream().map(ProductNearModelService::id)
                .filter(id -> id > 0 && !id.equals(product.getId())).distinct().toList();
        return readCandidates(others, product, vConfig, edition).stream()
                .min(Comparator.comparing((Product candidate) -> !isJoinedHead(candidate))
                        .thenComparing(candidate -> !candidate.getId().equals(duplicates.getMasterId()))
                        .thenComparing(Product::getId))
                .orElse(null);
    }

    private static boolean isJoinedHead(Product candidate) {
        ProductModelGroup group = candidate.getModelGroup();
        return group != null && group.getRelation() == Relation.SAME_PRODUCT && group.isHead()
                && isOfVertical(group, candidate);
    }

    /** A page moved to another vertical since the batch keeps a stale link. */
    private static boolean isOfVertical(ProductModelGroup group, Product product) {
        return StringUtils.hasText(product.getVertical()) && product.getVertical().equals(group.getVertical());
    }

    /** The pages among {@code ids} that still exist, in the vertical of the product, with a page in the edition. */
    private Collection<Product> readCandidates(List<Long> ids, Product product, VerticalConfig vConfig,
            Edition edition) {
        if (ids.isEmpty()) {
            return List.of();
        }
        try {
            return repository.multiGetFields(ids, CANDIDATE_FIELDS).values().stream()
                    .filter(candidate -> product.getVertical().equals(candidate.getVertical())
                            && ProductCanonicalUrl.fullSlug(candidate, vConfig, edition) != null)
                    .toList();
        } catch (RuntimeException e) {
            // Also a candidate that cannot be read back (a relation written by a newer api): the page itself is sound
            LOGGER.warn("Near model of product {} not read, page served without it: {}", product.getId(),
                    e.toString());
            return List.of();
        }
    }

    /**
     * First evidence that comes from another page. The evidence of the page alone is stored before it: the title that
     * cites the model, then the doubts, whose measures carry the GTIN of the page itself.
     */
    private static Evidence firstContradiction(Product product) {
        List<Evidence> evidence = product.getModelGroup().getEvidence();
        return evidence == null ? null : evidence.stream()
                .filter(item -> item != null && id(item.otherGtin()) > 0 && id(item.otherGtin()) != product.getId())
                .findFirst().orElse(null);
    }

    /** What the evidence says, ready to display; {@code null} when it is unknown or incomplete. */
    private static ProductNearModelDifferenceDto difference(Evidence evidence, VerticalConfig vConfig,
            Edition edition) {
        String key = evidence.name();
        if (evidence.kind() == null || !StringUtils.hasText(key)) {
            return null;
        }
        return switch (evidence.kind()) {
            case MEASURE -> COLOR.equals(key) ? color(evidence, edition)
                    : compared(evidence, EditionTexts.text(edition, "near-model." + key + ".name"),
                            EditionTexts.text(edition, "near-model." + key + ".unit"), null, edition);
            case LABEL -> label(evidence, vConfig, edition);
            case TITLE -> BUNDLE.equals(key) ? bundle(evidence, edition) : null;
            // The value is the proof of the correction, never shown
            case CORRECTION -> Decision.SEPARATE.name().equals(key)
                    ? new ProductNearModelDifferenceDto(EvidenceKind.CORRECTION.name(), key, null, null, null, null)
                    : null;
            default -> null;
        };
    }

    /** The colour of each page in the language of the edition; {@code null} for a family without a text. */
    private static ProductNearModelDifferenceDto color(Evidence evidence, Edition edition) {
        String value = EditionTexts.text(edition, "near-model.COLOR." + evidence.value());
        String otherValue = EditionTexts.text(edition, "near-model.COLOR." + evidence.otherValue());
        return value == null || otherValue == null ? null
                : new ProductNearModelDifferenceDto(EvidenceKind.MEASURE.name(), COLOR,
                        EditionTexts.text(edition, "near-model.COLOR.name"), value, otherValue, null);
    }

    private static ProductNearModelDifferenceDto label(Evidence evidence, VerticalConfig vConfig, Edition edition) {
        AttributeConfig config = vConfig == null || vConfig.getAttributesConfig() == null ? null
                : vConfig.getAttributesConfig().getAttributeConfigByKey(evidence.name());
        if (config == null) {
            return null;
        }
        String unit = edition.localise(config.getUnit());
        return compared(evidence, edition.localise(config.getName()),
                StringUtils.hasText(unit) ? unit : edition.localise(config.getSuffix()), config, edition);
    }

    private static ProductNearModelDifferenceDto compared(Evidence evidence, String name, String unit,
            AttributeConfig config, Edition edition) {
        String value = displayed(evidence.value(), config, edition);
        String otherValue = displayed(evidence.otherValue(), config, edition);
        // Two values that read the same would show no difference
        if (!StringUtils.hasText(name) || value == null || otherValue == null || value.equals(otherValue)) {
            return null;
        }
        boolean measured = StringUtils.hasText(unit) && number(evidence.value()) != null
                && number(evidence.otherValue()) != null;
        return new ProductNearModelDifferenceDto(evidence.kind().name(), evidence.name(),
                measured && UNIT_IN_NAME.contains(evidence.name()) ? ProductSeoMetaService.withoutBrackets(name) : name,
                value, otherValue, measured ? unit : null);
    }

    /**
     * The batch stores a title of each page, not which one sells the lot. The titles are written in the language of the
     * catalogue: the other editions only get the fact.
     */
    private static ProductNearModelDifferenceDto bundle(Evidence evidence, Edition edition) {
        boolean titles = edition.isInCatalogueLanguage() && StringUtils.hasText(evidence.value())
                && StringUtils.hasText(evidence.otherValue());
        return new ProductNearModelDifferenceDto(EvidenceKind.TITLE.name(), BUNDLE, null,
                titles ? evidence.value() : null, titles ? evidence.otherValue() : null, null);
    }

    /** A value without its unit: the label of a code, a number in the format of the edition, else the value itself. */
    private static String displayed(String value, AttributeConfig config, Edition edition) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String label = config == null ? null : config.valueLabel(value, edition.language());
        if (label != null) {
            return label;
        }
        BigDecimal number = number(value);
        return number == null ? value.trim() : number.toPlainString().replace('.',
                DecimalFormatSymbols.getInstance(edition.locale()).getDecimalSeparator());
    }

    private static BigDecimal number(String value) {
        String text = value == null ? "" : value.trim().replace(',', '.');
        if (!NumberUtils.isParsable(text)) {
            return null;
        }
        return new BigDecimal(text).setScale(MAX_DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    /** Document id of a GTIN, which may be padded with zeros; {@code -1} when it is not one. */
    private static long id(String gtin) {
        return gtin == null ? -1 : NumberUtils.toLong(gtin.trim(), -1);
    }
}
