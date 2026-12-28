package org.open4goods.commons.helper;

import java.io.IOException;

import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Exports a sample of products, as demo data for a development environment.
 */
public class DevModeService {

	static Logger LOGGER = LoggerFactory.getLogger(DevModeService.class);
	private SerialisationService serialisationService;
	private ProductRepository repository;
	private final VerticalsConfigService verticalConfigService;

	public DevModeService(ProductRepository repository,
			SerialisationService serialisationService, VerticalsConfigService verticalsConfigService) {

		this.serialisationService = serialisationService;
		this.repository = repository;
		this.verticalConfigService = verticalsConfigService;

	}

	/**
	 * This endpoint streams sample data to an HTTP Response. It is used from the other side, in order to produce the JSON Demo data set
	 * @param response
	 * @throws IOException
	 */
	public void streamSampleProducts(HttpServletResponse response) throws IOException {
		response.setHeader(HttpHeaders.CONTENT_ENCODING, MediaType.APPLICATION_JSON_VALUE);

		////////////////////
		// For each vertical
		////////////////////
		verticalConfigService.getConfigsWithoutDefault().forEach(vertical -> {
			////////////////////
			// Export a subset
			///////////////////
			repository.exportVerticalWithValidDate(vertical, false).limit(100).forEach(p -> {
				try {
					// Set last offer date to provide a longer product visibility in UI
					response.getWriter().write(serialisationService.toJson(p)+"\n");
				} catch (Exception e) {
					LOGGER.error("Error while streaming products", e);
				}
			});
		});
	}

}
