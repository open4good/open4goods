package org.open4goods.ui.controllers.ui;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.resource.Resource;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Routes of {@link ResourceController}.
 */
class ResourceControllerTest {

    @TempDir
    Path cacheFolder;

    private ResourceService resourceService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        resourceService = new ResourceService(cacheFolder.toString());
        mockMvc = MockMvcBuilders.standaloneSetup(new ResourceController(mock(VerticalsConfigService.class),
                resourceService, mock(BrandService.class), mock(RemoteFileCachingService.class))).build();
    }

    @Test
    void aCachedProductImageIsServed() throws Exception {
        Resource image = new Resource();
        image.setCacheKey("123456789");
        Files.writeString(resourceService.getCacheFile(image).toPath(), "image");

        mockMvc.perform(get("/images/lave-linge-bosch_123456789.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().string("image"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/images/8806091548818-gtin.png", "/icon/shop.example", "/logo/shop.example" })
    void theRetiredRoutesAnswer404(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isNotFound());
    }
}
