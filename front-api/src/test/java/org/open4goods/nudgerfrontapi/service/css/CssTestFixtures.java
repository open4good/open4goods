package org.open4goods.nudgerfrontapi.service.css;

import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.HashSet;
import java.util.Set;

import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService.MerchantDomain;
import org.open4goods.nudgerfrontapi.service.AffiliationService;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.nudgerfrontapi.service.ProductCommercialNameService;
import org.open4goods.nudgerfrontapi.service.ProductDuplicateGroupService;
import org.open4goods.nudgerfrontapi.service.ProductSeoMetaService;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.services.serialisation.service.SerialisationService;

/** Builders shared by the CSS tests. */
final class CssTestFixtures {

    static final String GTIN = "4006381333931";

    private CssTestFixtures() {
    }

    static CssEligibilityService eligibility() {
        return eligibility(new CssProperties());
    }

    static CssEligibilityService eligibility(CssProperties properties) {
        return eligibility(properties, mock(SameProductViewService.class));
    }

    static CssEligibilityService eligibility(CssProperties properties, SameProductViewService sameProductViewService) {
        return eligibility(properties, sameProductViewService, CssDuplicateOffers.NONE);
    }

    /** With the offers of the exact duplicates of a smartphone head (GOU-5783). */
    static CssEligibilityService eligibility(CssProperties properties, SameProductViewService sameProductViewService,
            CssDuplicateOffers duplicateOffers) {
        ApiProperties api = new ApiProperties();
        api.setResourceRootPath("https://static.nudger.fr");
        return new CssEligibilityService(new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductDuplicateGroupService(new MasterCanonicalProperties()),
                sameProductViewService, duplicateOffers, properties, api);
    }

    /** Real title and governed attributes, as the product page builds them. */
    static ProductSeoMetaService seoMeta() {
        return new ProductSeoMetaService(new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(new CommercialNameProperties()));
    }

    static CssProductInputMapper mapper(CssProperties properties, Clock clock) {
        return new CssProductInputMapper(eligibility(), seoMeta(), affiliation(), properties, clock);
    }

    /** An image resource, served at {@code /images/<fileName>_<cacheKey>.webp}. */
    static Resource image(String fileName, String cacheKey, String extension, Integer width, Integer height) {
        Resource r = new Resource();
        r.setUrl("https://merchant.example/" + fileName + "." + extension);
        r.setResourceType(ResourceType.IMAGE);
        r.setFileName(fileName);
        r.setCacheKey(cacheKey);
        r.setExtension(extension);
        r.setProcessed(true);
        if (width != null || height != null) {
            ImageInfo info = new ImageInfo();
            info.setWidth(width);
            info.setHeight(height);
            r.setImageInfo(info);
        }
        return r;
    }

    /** Real token builder: the headline offer link must be the {@code /contrib/} link of the page. */
    static AffiliationService affiliation() {
        return new AffiliationService(new SerialisationService(), mock(ContributionVoteRepository.class),
                mock(AffiliationClickRepository.class), null, null);
    }

    /** Resolver reading the datasource name as the domain, network when it contains "awin". */
    static java.util.function.Function<String, MerchantDomain> resolver() {
        return name -> {
            if (name == null) {
                return new MerchantDomain(null, false);
            }
            String domain = name.replace("fr.", "").replace("www.", "");
            if (name.startsWith("?")) {
                return new MerchantDomain(null, false);
            }
            return new MerchantDomain(domain, domain.contains("awin"));
        };
    }

    static VerticalConfig vertical() {
        VerticalConfig vc = new VerticalConfig();
        vc.setId("tv");
        ProductI18nElements fr = new ProductI18nElements();
        fr.setVerticalHomeUrl("televisions");
        fr.setVerticalHomeTitle("Téléviseurs");
        vc.getI18n().put("fr", fr);
        return vc;
    }

    static AggregatedPrice offer(String datasource, double price) {
        AggregatedPrice o = new AggregatedPrice();
        o.setDatasourceName(datasource);
        o.setPrice(price);
        o.setCurrency(Currency.EUR);
        o.setProductState(ProductCondition.NEW);
        o.setTimeStamp(System.currentTimeMillis());
        o.setUrl("https://" + datasource + "/p");
        return o;
    }

    /** An offer whose feed gives this stock state, null for one read before it was kept (GOU-4896). */
    static AggregatedPrice offer(String datasource, double price, InStock stock) {
        AggregatedPrice o = offer(datasource, price);
        o.setStockStatus(stock);
        return o;
    }

    /** An offer whose feed gives this delivery time in days, null when it gives none. */
    static AggregatedPrice delivered(String datasource, double price, Integer days) {
        AggregatedPrice o = offer(datasource, price);
        o.setShippingTime(days);
        return o;
    }

    /** An eligible product: two merchants, image, title, valid GTIN, slug. */
    static Product product(AggregatedPrice... offers) {
        Product p = new Product();
        p.setId(Long.parseLong(GTIN));
        p.setVertical("tv");
        p.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, GTIN);
        p.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "Acme");
        p.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "X-100");
        ProductTexts names = new ProductTexts();
        names.getDisplayName().put("fr", "Acme X-100 55 pouces");
        names.getUrl().put("fr", "acme-x-100-4006381333931");
        names.getMetaDescription().put("fr", "Un téléviseur.");
        p.setNames(names);
        p.setCoverImagePath("/images/acme_abc.webp");
        p.getResources().add(image("acme", "abc", "jpg", 800, 600));
        AggregatedPrices prices = new AggregatedPrices();
        Set<AggregatedPrice> set = new HashSet<>(java.util.List.of(offers));
        prices.setOffers(set);
        p.setPrice(prices);
        return p;
    }
}
