package org.open4goods.api.services.brandsites;

import java.util.List;

import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.services.brandsites.service.BrandSiteCatalog;
import org.open4goods.services.brandsites.service.BrandSiteStore;
import org.open4goods.services.referencedatasets.provider.ReferenceDatasetProvider;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.stereotype.Component;

/**
 * One reference source per brand file: adding a brand needs no bean (ADR 0028, section 2).
 */
@Component
public class BrandSiteReferenceProviders {

	private final List<ReferenceDatasetProvider> providers;

	public BrandSiteReferenceProviders(BrandSiteCatalog catalog, ApiProperties apiProperties,
			VerticalsConfigService verticalsConfigService, AggregationFacadeService aggregationFacadeService,
			BrandImageCache images) {
		BrandSiteStore store = new BrandSiteStore(BrandSiteSessionService.storeFolder(apiProperties));
		this.providers = catalog.brands().stream()
				.<ReferenceDatasetProvider>map(brand -> new BrandSiteReferenceProvider(brand, catalog.sites(brand), store,
						verticalsConfigService::getConfigById, aggregationFacadeService.getAttributeAggregation(),
						url -> images.isReady(brand, url)))
				.toList();
	}

	/** @return the source of each brand, {@code brand-<brand>} */
	public List<ReferenceDatasetProvider> all() {
		return providers;
	}
}
