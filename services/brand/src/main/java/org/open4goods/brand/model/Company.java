package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.databind.JsonNode;

/**
 * The owning company of a brand, enriched with sourced intelligence: HQ and
 * manufacturing locations (category-aware), per-provider ESG/ethics scores, and
 * generic sourced "x-metas" (certifications, controversies, facts, news) and
 * sourced public commitments and human-validated press articles.
 *
 * <p>This is the v3 model. The legacy flat {@code factoryLocations} /
 * {@code scorings} maps were removed in favour of the structured fields below.
 * New fields stay additive and unknown enum values never fail the load: an
 * x-meta of unknown type and a commitment of unknown type or without URL are
 * dropped with a warning, and so is a press article that breaks a rule of
 * {@link BrandNews#rejectionReason()}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class Company {

    private static final Logger LOGGER = LoggerFactory.getLogger(Company.class);

    private int schemaVersion = 3;
    private String id;
    private String name;
    private List<String> aliases = new ArrayList<>();
    private String parentCompanyId;
    private Map<String, String> identifiers = new HashMap<>();
    private CompanyLocation hq;
    private List<ManufacturingSite> manufacturing = new ArrayList<>();
    private Map<String, CompanyScore> scores = new HashMap<>();
    private List<XMeta> xmetas = new ArrayList<>();
    /** Sourced public commitments (SBTi, CDP, CSRD, B Corp); display only, never part of the ImpactScore. */
    private List<CompanyCommitment> commitments = new ArrayList<>();
    /** Press articles validated by a human; display only, never a controversy nor part of the ImpactScore. */
    private List<BrandNews> news = new ArrayList<>();
    private Provenance provenance;

    public Company() {
    }

    public Company(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /**
     * @param verticalId an open4goods vertical id (may be {@code null})
     * @return the manufacturing sites that apply to the given category
     */
    public List<ManufacturingSite> manufacturingFor(String verticalId) {
        return manufacturing.stream().filter(site -> site.appliesTo(verticalId)).toList();
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(int schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public List<String> getAliases() {
        return aliases;
    }

    public void setAliases(List<String> aliases) {
        this.aliases = aliases == null ? new ArrayList<>() : aliases;
    }

    public String getParentCompanyId() {
        return parentCompanyId;
    }

    public void setParentCompanyId(String parentCompanyId) {
        this.parentCompanyId = parentCompanyId;
    }

    public Map<String, String> getIdentifiers() {
        return identifiers;
    }

    public void setIdentifiers(Map<String, String> identifiers) {
        this.identifiers = identifiers == null ? new HashMap<>() : identifiers;
    }

    public CompanyLocation getHq() {
        return hq;
    }

    public void setHq(CompanyLocation hq) {
        this.hq = hq;
    }

    public List<ManufacturingSite> getManufacturing() {
        return manufacturing;
    }

    public void setManufacturing(List<ManufacturingSite> manufacturing) {
        this.manufacturing = manufacturing == null ? new ArrayList<>() : manufacturing;
    }

    public Map<String, CompanyScore> getScores() {
        return scores;
    }

    public void setScores(Map<String, CompanyScore> scores) {
        this.scores = scores == null ? new HashMap<>() : scores;
    }

    public List<XMeta> getXmetas() {
        return xmetas;
    }

    /**
     * @param xmetas x-metas read from the referential; entries of unknown type are dropped
     */
    public void setXmetas(List<XMeta> xmetas) {
        List<XMeta> kept = new ArrayList<>();
        if (xmetas != null) {
            for (XMeta xmeta : xmetas) {
                if (xmeta == null || xmeta.getType() == XMetaType.UNKNOWN) {
                    LOGGER.warn("Ignoring x-meta {} of company {}: unknown type", xmeta == null ? null : xmeta.getKey(), id);
                    continue;
                }
                kept.add(xmeta);
            }
        }
        this.xmetas = kept;
    }

    public List<CompanyCommitment> getCommitments() {
        return commitments;
    }

    /**
     * @param commitments commitments read from the referential; entries of unknown
     *        type or without URL are dropped (see {@link CompanyCommitment#isUsable()})
     */
    public void setCommitments(List<CompanyCommitment> commitments) {
        List<CompanyCommitment> kept = new ArrayList<>();
        if (commitments != null) {
            for (CompanyCommitment commitment : commitments) {
                if (commitment == null || !commitment.isUsable()) {
                    LOGGER.warn("Ignoring {} commitment of company {}: unknown type or missing url",
                            commitment == null ? null : commitment.getType(), id);
                    continue;
                }
                kept.add(commitment);
            }
        }
        this.commitments = kept;
    }

    /**
     * @return the press articles that passed every rule, in file order, never
     *         {@code null}
     */
    public List<BrandNews> getNews() {
        return news;
    }

    /**
     * Keeps the press articles that pass every rule of
     * {@link BrandNews#rejectionReason()}; the others, and any element that is
     * not an object, are dropped with a warning naming the brand and the
     * reason. A {@code news} value that is not an array is ignored the same
     * way: no article ever fails the company load.
     *
     * @param news the {@code news} value read from the company file
     */
    public void setNews(JsonNode news) {
        List<BrandNews> kept = new ArrayList<>();
        if (news != null && !news.isNull() && !news.isMissingNode()) {
            if (!news.isArray()) {
                LOGGER.warn("Ignoring news of company {}: not an array", id);
            } else {
                for (JsonNode node : news) {
                    if (!node.isObject()) {
                        LOGGER.warn("Ignoring news of company {}: entry is not an object", id);
                        continue;
                    }
                    BrandNews article = BrandNews.fromJson(node);
                    Optional<String> reason = article.rejectionReason();
                    if (reason.isPresent()) {
                        LOGGER.warn("Ignoring news {} of brand {} in company {}: {}",
                                StringUtils.abbreviate(StringUtils.normalizeSpace(article.getUrl()), 200),
                                StringUtils.normalizeSpace(article.getBrand()), id, reason.get());
                        continue;
                    }
                    kept.add(article);
                }
            }
        }
        this.news = kept;
    }

    public Provenance getProvenance() {
        return provenance;
    }

    public void setProvenance(Provenance provenance) {
        this.provenance = provenance;
    }

    @Override
    public String toString() {
        return name + " (" + id + ")";
    }
}
