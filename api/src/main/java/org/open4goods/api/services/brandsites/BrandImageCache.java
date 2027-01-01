package org.open4goods.api.services.brandsites;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Predicate;

import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.resource.Resource;
import org.open4goods.services.brandsites.service.BrandImageTarget;
import org.open4goods.services.referencedatasets.config.yml.ProjectionPart;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.config.yml.ReferenceSourceProperties;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.SnapshotEntry;
import org.open4goods.services.referencedatasets.service.ReferenceSnapshotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The images of the brand sites in the resource cache of the api (ADR 0028, section 8, GOU-5536): the reading session
 * writes each file where the image completion reads it, which then never asks a brand site.
 */
@Component
public class BrandImageCache implements BrandImageTarget {

	private static final Logger LOGGER = LoggerFactory.getLogger(BrandImageCache.class);

	private final ReferenceDatasetsProperties properties;
	private final ReferenceSnapshotService snapshots;
	private final ResourceService resourceService;

	public BrandImageCache(ReferenceDatasetsProperties properties, ResourceService resourceService,
			ApiProperties apiProperties) {
		this.properties = properties;
		this.resourceService = resourceService;
		this.snapshots = new ReferenceSnapshotService(Path.of(apiProperties.getRootFolder(), "reference-datasets"));
	}

	/**
	 * The images are wanted when the brand is projected with them, for the pages the last projection attached to a
	 * product and those it has not seen yet or that gave no value. Before the first projection of the brand, none is:
	 * most pages of a site have no product here.
	 */
	@Override
	public Predicate<String> wanted(String brand) {
		String sourceId = BrandSiteReferenceProvider.sourceId(brand);
		ReferenceSourceProperties source = properties.source(sourceId);
		if (!source.isEnabled() || !source.allows(ProjectionPart.RESOURCES)) {
			return reference -> false;
		}
		try {
			Map<String, SnapshotEntry> entries = snapshots.load(sourceId).map(snapshot -> snapshot.entries()).orElse(Map.of());
			if (entries.isEmpty()) {
				return reference -> false;
			}
			return reference -> {
				SnapshotEntry entry = entries.get(BrandSiteReferenceProvider.recordId(brand, reference));
				return entry == null || entry.state() == EntryState.PROJECTED;
			};
		} catch (IOException e) {
			LOGGER.warn("Images of {} not downloaded in this session: {}", brand, e.getMessage());
			return reference -> false;
		}
	}

	@Override
	public Path file(String url) {
		Resource resource = new Resource();
		resource.setUrl(url);
		resource.setCacheKey(IdHelper.generateResourceId(url));
		return resourceService.getCacheFile(resource).toPath();
	}

	/**
	 * @param brand a brand
	 * @param url   an image of one of its pages
	 * @return whether the image can go to a product: the brand is projected with its images and the file is there
	 */
	boolean isReady(String brand, String url) {
		return properties.source(BrandSiteReferenceProvider.sourceId(brand)).allows(ProjectionPart.RESOURCES)
				&& Files.isRegularFile(file(url));
	}
}
