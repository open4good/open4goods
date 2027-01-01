package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import org.apache.commons.codec.digest.DigestUtils;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.api.services.reference.ReferenceProjectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.aggregation.services.realtime.MediaAggregationService;
import org.open4goods.api.services.imagetext.AddedTextDetector;
import org.open4goods.api.services.resource.ImageIdentity;
import org.open4goods.api.services.resource.SourceImageCap;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.ResourceCompletionConfig;
import org.open4goods.api.config.yml.ResourceCompletionUrlTemplate;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.embedding.service.image.DjlImageEmbeddingService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceStatus;
import org.open4goods.model.resource.ResourceTag;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

import com.fasterxml.jackson.databind.ObjectMapper;

import ch.qos.logback.classic.Level;

class ResourceCompletionServiceTest {

    @TempDir
    private Path cacheFolder;

    private ResourceCompletionConfig config;
    private ApiProperties apiProperties;
    private ResourceService resourceService;
    private ImageMagickService imageService;
    private ResourceCompletionService service;
    private VerticalConfig vertical;
    private final AddedTextDetector addedTextDetector = mock(AddedTextDetector.class);

    @BeforeEach
    void setUp() {
        config = new ResourceCompletionConfig();
        resourceService = new ResourceService(cacheFolder.toString());
        imageService = mock(ImageMagickService.class);

        apiProperties = mock(ApiProperties.class);
        when(apiProperties.getResourceCompletionConfig()).thenReturn(config);
        when(apiProperties.logsFolder()).thenReturn("target/test-logs");
        when(apiProperties.aggLogLevel()).thenReturn(Level.INFO);

        service = newService(null);
        vertical = new VerticalConfig();
    }

    private ResourceCompletionService newService(DjlImageEmbeddingService embeddingService) {
        return new ResourceCompletionService(imageService, mock(VerticalsConfigService.class),
                resourceService, mock(ProductRepository.class), apiProperties, embeddingService, addedTextDetector);
    }

    @Test
    void defaultConfigExposesLegacyTuningValues() {
        ResourceCompletionConfig defaults = new ResourceCompletionConfig();

        assertThat(defaults.getUrlTemplates()).isEmpty();
        assertThat(defaults.isForceEraseFileName()).isFalse();
        assertThat(defaults.getConnectTimeoutMs()).isEqualTo(1_000);
        assertThat(defaults.getSocketTimeoutMs()).isEqualTo(1_000);
        assertThat(defaults.getEmbeddingSimilarityThreshold()).isEqualTo(0.80);
        assertThat(defaults.getMaxImagesPerSource()).isEqualTo(50);
        assertThat(defaults.getPerceptiveHashSize()).isEqualTo(32);
        assertThat(defaults.getPerceptiveHashAlphaThreshold()).isEqualTo(243);
        assertThat(defaults.getPdfLanguageMinConfidence()).isEqualTo(0.5);
        assertThat(defaults.getPdfLanguageMaxPages()).isEqualTo(5);
        assertThat(defaults.getPdfLanguageMaxChars()).isEqualTo(20_000);
        assertThat(defaults.getPdfTitleMaxLines()).isEqualTo(10);
        assertThat(defaults.getPdfTitleFontSizeTolerance()).isEqualTo(0.8f);
    }

    @Test
    void shouldProcessWhenConfiguredTemplateResourceIsMissing() {
        config.setUrlTemplates(List.of(new ResourceCompletionUrlTemplate(
                "https://example.test/{GTIN}.jpg", "template", "fr", List.of(ResourceTag.PRIMARY))));

        Product product = new Product(123L);

        assertThat(service.shouldProcess(vertical, product)).isTrue();
    }

    @Test
    void templateResourceIsMergedWithMetadataAndProcessedFromCache() throws Exception {
        String url = "https://example.test/123.jpg";
        config.setUrlTemplates(List.of(new ResourceCompletionUrlTemplate(
                "https://example.test/{GTIN}.jpg", "template", "fr", List.of(ResourceTag.PRIMARY))));
        writePngToCache(url, 100, 100);
        when(imageService.buildImageInfo(any(File.class))).thenReturn(imageInfo(100, 100, new float[] { 1.0f, 0.0f }));

        Product product = new Product(123L);
        service.processProduct(vertical, product);

        assertThat(product.getResources()).hasSize(1);
        Resource resource = product.getResources().iterator().next();
        assertThat(resource.getUrl()).isEqualTo(url);
        assertThat(resource.getDatasourceName()).isEqualTo("template");
        assertThat(resource.getHardTags()).contains(ResourceTag.PRIMARY);
        assertThat(resource.getLanguage()).isEqualTo("fr");
        assertThat(resource.isProcessed()).isTrue();
        assertThat(resource.getResourceType()).isEqualTo(ResourceType.IMAGE);
        assertThat(product.getCoverImagePath()).startsWith("/images/");

        // GOU-4380: a resource stored before the language existed takes it at the next pass
        resource.setLanguage(null);
        service.processProduct(vertical, product);
        assertThat(product.getResources()).singleElement().extracting(Resource::getLanguage).isEqualTo("fr");
    }

    @Test
    void nullMd5ResourcesAreNotMarkedAsDuplicates() throws Exception {
        Product product = new Product(123L);
        product.getResources().add(processedImage("https://example.test/a.jpg", null, 100, 100));
        product.getResources().add(processedImage("https://example.test/b.jpg", null, 100, 100));

        service.processProduct(vertical, product);

        assertThat(product.getResources()).hasSize(2);
        assertThat(product.getResources()).allMatch(resource -> !resource.isEvicted());
    }

    @Test
    void duplicateAndBlacklistedMd5ResourcesAreRemoved() throws Exception {
        vertical.getResourcesConfig().getMd5Exclusions().add("blocked");
        Product product = new Product(123L);
        product.getResources().add(processedImage("https://example.test/blocked.jpg", "blocked", 100, 100));
        product.getResources().add(processedImage("https://example.test/one.jpg", "same", 100, 100));
        product.getResources().add(processedImage("https://example.test/two.jpg", "same", 100, 100));

        service.processProduct(vertical, product);

        assertThat(product.getResources()).hasSize(1);
        assertThat(product.getResources().iterator().next().getUrl()).isEqualTo("https://example.test/one.jpg");
    }

    @Test
    void smallImagesAreRemoved() throws Exception {
        vertical.getResourcesConfig().setMinPixelsEvictionSize(2_000);
        Product product = new Product(123L);
        product.getResources().add(processedImage("https://example.test/small.jpg", "small", 20, 20));
        product.getResources().add(processedImage("https://example.test/large.jpg", "large", 100, 100));

        service.processProduct(vertical, product);

        assertThat(product.getResources())
                .singleElement()
                .extracting(Resource::getUrl)
                .isEqualTo("https://example.test/large.jpg");
    }

    @Test
    void filenameFallbackUsesLastExtensionOnly() throws Exception {
        Product product = new Product(123L);
        Resource resource = processedImage("https://example.test/folder/manual.v2.large.jpg?token=abc", "md5", 100, 100);
        resource.setFileName(null);
        product.getResources().add(resource);

        service.processProduct(vertical, product);

        assertThat(resource.getFileName()).isEqualTo("manual-v2-large");
    }

    @Test
    void unsupportedMimeTypeIsEvicted() throws Exception {
        String url = "https://example.test/readme.txt";
        Resource resource = new Resource(url);
        writeTextToCache(url, "plain text");

        Resource processed = service.fetchResource(resource, vertical);

        assertThat(processed.isEvicted()).isTrue();
        assertThat(processed.getStatus()).isEqualTo(ResourceStatus.UNSUPPORTED_MIME_TYPE);
        assertThat(processed.getResourceType()).isEqualTo(ResourceType.UNKNOWN);
    }

    @Test
    void emptyCachedFileIsEvictedBeforeMimeDetection() throws Exception {
        String url = "https://example.test/empty.jpg";
        Resource resource = new Resource(url);
        File cacheFile = cacheFileFor(url);
        assertThat(cacheFile.createNewFile()).isTrue();

        Resource processed = service.fetchResource(resource, vertical);

        assertThat(processed.isEvicted()).isTrue();
        assertThat(processed.getStatus()).isEqualTo(ResourceStatus.EMPTY_FILE);
    }

    @Test
    void imagesWithoutEmbeddingsStayAsSingletonGroups() throws Exception {
        Product product = new Product(123L);
        product.getResources().add(processedImage("https://example.test/a.jpg", "a", 100, 100));
        product.getResources().add(processedImage("https://example.test/b.jpg", "b", 120, 120));

        service.processProduct(vertical, product);

        assertThat(product.getResources()).hasSize(2);
        assertThat(product.getResources()).extracting(Resource::getGroup).containsExactlyInAnyOrder(0, 1);
        assertThat(product.getCoverImagePath()).startsWith("/images/");
    }

    @Test
    void processedCoverWithoutCachedFileIsEvictedAndAnotherCoverIsChosen() throws Exception {
        // Unreachable URL: the download fails at once (connection refused)
        Resource lost = processedImageWithoutFile("http://127.0.0.1:1/lost.jpg", "lost", 400, 400);
        lost.getHardTags().add(ResourceTag.PRIMARY);
        Resource kept = processedImage("https://example.test/kept.jpg", "kept", 100, 100);
        Product product = new Product(123L);
        product.getResources().add(lost);
        product.getResources().add(kept);
        product.setCoverImagePath(lost.path());

        assertThat(service.shouldProcess(vertical, product)).isTrue();

        service.processProduct(vertical, product);

        assertThat(lost.isEvicted()).isTrue();
        assertThat(product.getResources()).containsExactly(kept);
        assertThat(product.getCoverImagePath()).isEqualTo(kept.path());
    }

    @Test
    void processedImagesWithoutCachedFileLeaveNoCover() throws Exception {
        Resource lost = processedImageWithoutFile("http://127.0.0.1:1/lost.jpg", "lost", 400, 400);
        Product product = new Product(123L);
        product.getResources().add(lost);

        service.processProduct(vertical, product);

        assertThat(lost.isEvicted()).isTrue();
        assertThat(product.getCoverImagePath()).isEqualTo("/icons/no-image.png");
    }

    @Test
    void coverWithCachedFileDoesNotTriggerProcessing() throws Exception {
        Resource cover = processedImage("https://example.test/cover.jpg", "cover", 100, 100);
        cover.setGroup(0);
        Product product = new Product(123L);
        product.getResources().add(cover);
        product.setCoverImagePath(cover.path());

        assertThat(service.shouldProcess(vertical, product)).isFalse();
    }

    /** GOU-4567: the verdict is kept on the image and changes nothing else, the cover included. */
    @Test
    void aFlaggedImageKeepsItsPlaceAsCover() throws Exception {
        vertical.setId("tv");
        Product product = newImageProduct("https://example.test/flagged.png");
        when(addedTextDetector.detect(any(File.class), eq("tv"))).thenReturn(true);

        service.processProduct(vertical, product);

        Resource image = product.getResources().iterator().next();
        assertThat(image.getImageInfo().getAddedText()).isTrue();
        assertThat(product.getCoverImagePath()).isEqualTo(image.path());
    }

    @Test
    void aFailedDetectionLeavesTheImageUsableWithoutVerdict() throws Exception {
        vertical.setId("tv");
        Product product = newImageProduct("https://example.test/unreadable.png");
        when(addedTextDetector.detect(any(File.class), eq("tv"))).thenThrow(new java.io.IOException("broken"));

        service.processProduct(vertical, product);

        Resource image = product.getResources().iterator().next();
        assertThat(image.getImageInfo().getAddedText()).isNull();
        assertThat(image.isEvicted()).isFalse();
        assertThat(product.getCoverImagePath()).isEqualTo(image.path());
    }

    /** GOU-5019: every read of the feed sends new URLs for the same pictures. */
    @Test
    void aSourceSendingNewUrlsAtEachPassStaysUnderTheCap() throws Exception {
        MediaAggregationService ingestion = capImagesAt(10);
        Product product = new Product(123L);

        for (int pass = 0; pass < 6; pass++) {
            ingestion.onDataFragment(fragment("shop", newUrls("pass-" + pass, 8)), product, vertical);
            service.process(vertical, product);

            assertThat(imagesOf(product, "shop")).hasSizeLessThanOrEqualTo(10);
        }

        assertThat(imagesOf(product, "shop")).hasSize(10);
    }

    @Test
    void anImageLeftOutIsNeitherAddedNorDownloadedNorAnalysedAgain() throws Exception {
        MediaAggregationService ingestion = capImagesAt(10);
        DjlImageEmbeddingService embeddingService = mock(DjlImageEmbeddingService.class);
        when(embeddingService.embed(any(Path.class))).thenReturn(new float[] { 1.0f, 0.0f });
        service = newService(embeddingService);
        List<String> urls = newUrls("stable", 25);
        Product product = new Product(123L);

        ingestion.onDataFragment(fragment("shop", urls), product, vertical);
        assertThat(service.process(vertical, product)).isTrue();

        Set<Resource> kept = Set.copyOf(product.getResources());
        assertThat(kept).hasSize(10);
        verify(imageService, times(25)).buildImageInfo(any(File.class));
        String cover = product.getCoverImagePath();
        // Without its cached file, a URL analysed again would have to be downloaded, fail and leave the product
        for (String url : urls) {
            if (kept.stream().noneMatch(r -> r.getUrl().equals(url))) {
                assertThat(cacheFileFor(url).delete()).isTrue();
            }
        }

        for (int pass = 0; pass < 3; pass++) {
            ingestion.onDataFragment(fragment("shop", urls), product, vertical);

            assertThat(product.getResources()).containsExactlyInAnyOrderElementsOf(kept);
            assertThat(service.process(vertical, product)).isFalse();
        }
        // Even when another source triggers a completion
        ingestion.onDataFragment(fragment("other", newUrls("other", 1)), product, vertical);
        assertThat(service.process(vertical, product)).isTrue();

        assertThat(imagesOf(product, "shop")).containsExactlyInAnyOrderElementsOf(kept);
        assertThat(product.getCoverImagePath()).isEqualTo(cover);
        verify(imageService, times(26)).buildImageInfo(any(File.class));
        verify(embeddingService, times(26)).embed(any(Path.class));
    }

    @Test
    void theCapLeavesTheOtherSourcesTheDocumentsAndTheCoverInPlace() throws Exception {
        capImagesAt(5);
        Product product = new Product(123L);
        // Two groups: the cover is the smallest image of the second one, that no other rule would keep
        for (int i = 0; i < 20; i++) {
            product.getResources().add(groupedImage("shop", "main-" + i, 200 + i, new float[] { 1.0f, 0.0f }));
            product.getResources().add(groupedImage("shop", "second-" + i, 200 + i, new float[] { 0.0f, 1.0f }));
        }
        Resource cover = groupedImage("shop", "cover", 150, new float[] { 0.0f, 1.0f });
        product.getResources().add(cover);
        product.setCoverImagePath(cover.path());
        List<Resource> others = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            others.add(groupedImage("icecat.biz", "icecat-" + i, 160, new float[] { 1.0f, 0.0f }));
        }
        for (int i = 0; i < 7; i++) {
            Resource unnamed = groupedImage("unnamed", "unnamed-" + i, 160, new float[] { 1.0f, 0.0f });
            unnamed.setDatasourceName(null);
            others.add(unnamed);
            Resource pdf = groupedImage("shop", "manual-" + i, 160, null);
            pdf.setResourceType(ResourceType.PDF);
            pdf.setImageInfo(null);
            others.add(pdf);
        }
        product.getResources().addAll(others);

        assertThat(service.shouldProcess(vertical, product)).isTrue();
        String coverPath = cover.path();
        for (int pass = 0; pass < 2; pass++) {
            service.processProduct(vertical, product);

            assertThat(product.getResources()).containsAll(others);
            // The cover, the largest image of each group, then the next ones of the main group
            assertThat(imagesOf(product, "shop")).extracting(Resource::getMd5)
                    .containsExactlyInAnyOrder("cover", "main-19", "second-19", "main-18", "main-17");
            assertThat(product.getCoverImagePath()).isEqualTo(coverPath);
            assertThat(service.shouldProcess(vertical, product)).isFalse();
        }
    }

    @Test
    void aFullSourceStillBringsTheDocumentsItDeclares() throws Exception {
        MediaAggregationService ingestion = capImagesAt(3);
        Product product = new Product(123L);
        for (int i = 0; i < 3; i++) {
            product.getResources().add(groupedImage("shop", "image-" + i, 200, null));
        }
        // An image declared as a document takes no slot either, once analysed
        Resource label = groupedImage("shop", "label", 200, null);
        label.getHardTags().add(ResourceTag.ENERGY_LABEL);
        product.getResources().add(label);
        DataFragment fragment = fragment("shop", List.of("https://shop.test/image?id=1", "https://shop.test/a.pdf"));
        fragment.addResource("https://shop.test/doc?id=12", new HashSet<>(Set.of(ResourceTag.MANUAL.toString())));
        fragment.addResource("https://shop.test/doc?id=13", new HashSet<>(Set.of(ResourceTag.LEAFLET.toString())));

        ingestion.onDataFragment(fragment, product, vertical);

        assertThat(product.getResources()).extracting(Resource::getUrl).hasSize(7)
                .contains("https://shop.test/doc?id=12", "https://shop.test/doc?id=13", "https://shop.test/a.pdf",
                        label.getUrl())
                .doesNotContain("https://shop.test/image?id=1");
    }

    /** Icecat writes {@code PRIMARY} in the tags, which the cover election does not read. */
    @Test
    void theMainImageDeclaredByIcecatIsKeptAboveTheCapWithoutChangingTheCover() throws Exception {
        capImagesAt(3);
        Product product = new Product(123L);
        for (int i = 0; i < 8; i++) {
            product.getResources().add(groupedImage("icecat.biz", "gallery-" + i, 300 + i, new float[] { 1.0f, 0.0f }));
        }
        Resource primary = groupedImage("icecat.biz", "primary", 200, new float[] { 1.0f, 0.0f });
        primary.setTags(new HashSet<>(Set.of(ResourceTag.PRIMARY.toString(), "gallery")));
        product.getResources().add(primary);
        Resource cover = groupedImage("icecat.biz", "cover", 210, new float[] { 1.0f, 0.0f });
        product.getResources().add(cover);
        String coverPath = cover.path();
        product.setCoverImagePath(coverPath);

        for (int pass = 0; pass < 2; pass++) {
            service.processProduct(vertical, product);

            assertThat(product.getResources()).extracting(Resource::getMd5)
                    .containsExactlyInAnyOrder("cover", "primary", "gallery-7");
            assertThat(product.getCoverImagePath()).isEqualTo(coverPath);
        }
    }

    @Test
    void aFullSourceTakesOnePrimaryImageThenNoneWhateverItsUrls() throws Exception {
        MediaAggregationService ingestion = capImagesAt(5);
        Product product = new Product(123L);
        ingestion.onDataFragment(fragment("shop", newUrls("plain", 5)), product, vertical);
        service.process(vertical, product);
        verify(imageService, times(5)).buildImageInfo(any(File.class));

        // The URL of the main image changes at each pass
        for (int pass = 0; pass < 4; pass++) {
            ingestion.onDataFragment(primaryFragment("shop", newUrls("main-" + pass, 1)), product, vertical);
            assertThat(service.process(vertical, product)).isEqualTo(pass == 0);

            assertThat(imagesOf(product, "shop")).hasSize(5).extracting(Resource::getUrl)
                    .contains("https://example.test/main-0/0.png");
        }
        verify(imageService, times(6)).buildImageInfo(any(File.class));
    }

    @Test
    void aSourceMarkingAllItsImagesPrimaryIsNotAnalysedAgainAtEachPass() throws Exception {
        MediaAggregationService ingestion = capImagesAt(5);
        Product product = new Product(123L);
        List<String> stable = newUrls("stable", 12);

        for (int pass = 0; pass < 4; pass++) {
            ingestion.onDataFragment(primaryFragment("shop", stable), product, vertical);
            assertThat(service.process(vertical, product)).isEqualTo(pass == 0);
            ingestion.onDataFragment(primaryFragment("shop", newUrls("new-" + pass, 3)), product, vertical);
            assertThat(service.process(vertical, product)).isFalse();

            assertThat(imagesOf(product, "shop")).hasSize(5);
        }
        verify(imageService, times(12)).buildImageInfo(any(File.class));
    }

    @Test
    void theCoverOfACappedProductIsKeptAmongIdenticalFiles() throws Exception {
        capImagesAt(5);
        Product product = new Product(123L);
        for (int i = 0; i < 30; i++) {
            Resource copy = groupedImage("shop", "copy-" + i, 200, new float[] { 1.0f, 0.0f });
            copy.setMd5("same");
            product.getResources().add(copy);
            product.getResources().add(groupedImage("shop", "image-" + i, 300, new float[] { 1.0f, 0.0f }));
        }
        // Not the first copy met: the one an unchanged duplicate filter would drop
        Resource cover = product.getResources().stream().filter(r -> "same".equals(r.getMd5()))
                .reduce((first, second) -> second).orElseThrow();
        String coverPath = cover.path();
        product.setCoverImagePath(coverPath);

        service.processProduct(vertical, product);

        assertThat(product.getResources()).hasSize(5).contains(cover);
        assertThat(product.getCoverImagePath()).isEqualTo(coverPath);
    }

    @Test
    void theMainImageOfACappedProductIsKeptAmongIdenticalFiles() throws Exception {
        capImagesAt(5);
        Product product = new Product(123L);
        for (int i = 0; i < 30; i++) {
            Resource copy = groupedImage("shop", "copy-" + i, 200, new float[] { 1.0f, 0.0f });
            copy.setMd5("same");
            product.getResources().add(copy);
        }
        Resource primary = product.getResources().stream().reduce((first, second) -> second).orElseThrow();
        primary.getTags().add(ResourceTag.PRIMARY.toString());

        service.processProduct(vertical, product);

        assertThat(product.getResources()).containsExactly(primary);
    }

    @Test
    void underTheCapNothingIsRemovedAndTheCoverIsElectedAsBefore() throws Exception {
        capImagesAt(5);
        Product product = new Product(123L);
        for (int i = 0; i < 3; i++) {
            product.getResources().add(groupedImage("shop", "main-" + i, 200 + i, new float[] { 1.0f, 0.0f }));
        }
        Resource cover = groupedImage("shop", "outlier", 200, new float[] { 0.0f, 1.0f });
        product.getResources().add(cover);
        product.setCoverImagePath(cover.path());
        List<Resource> before = List.copyOf(product.getResources());

        service.processProduct(vertical, product);

        assertThat(product.getResources()).containsExactlyInAnyOrderElementsOf(before);
        // The largest image of the main group, not the cover in place
        assertThat(product.getCoverImagePath()).contains(IdHelper.generateResourceId("https://example.test/main-2.jpg"));
    }

    @Test
    void aPrimaryImageStillReplacesTheCoverOfACappedProduct() throws Exception {
        capImagesAt(2);
        Product product = new Product(123L);
        Resource cover = groupedImage("shop", "cover", 200, new float[] { 1.0f, 0.0f });
        product.getResources().add(cover);
        product.getResources().add(groupedImage("shop", "b", 200, new float[] { 1.0f, 0.0f }));
        product.setCoverImagePath(cover.path());
        Resource primary = groupedImage("amazon.fr", "primary", 300, new float[] { 1.0f, 0.0f });
        primary.getHardTags().add(ResourceTag.PRIMARY);
        product.getResources().add(primary);

        service.processProduct(vertical, product);

        assertThat(product.getCoverImagePath()).isEqualTo(primary.path());
    }

    @Test
    void sameSizedImagesOfAGroupAreKeptFromTheMostRecent() throws Exception {
        capImagesAt(3);
        Product product = new Product(123L);
        for (int i = 0; i < 9; i++) {
            Resource image = groupedImage("shop", "image-" + i, 200, new float[] { 1.0f, 0.0f });
            image.setTimeStamp(1_000L + i);
            product.getResources().add(image);
        }

        service.processProduct(vertical, product);

        assertThat(product.getResources()).extracting(Resource::getMd5)
                .containsExactlyInAnyOrder("image-8", "image-7", "image-6");
    }

    /** A product without vertical is never completed: its images stay without type nor size. */
    @Test
    void imagesNeverDownloadedGiveWayToTheOnesStillSent() throws Exception {
        MediaAggregationService ingestion = capImagesAt(10);
        Product product = new Product(123L);
        ingestion.onDataFragment(fragment("other", List.of("https://other.test/a.jpg")), product, vertical);

        for (int pass = 0; pass < 5; pass++) {
            List<String> sent = new ArrayList<>(List.of("https://shop.test/manual.pdf"));
            for (int i = 0; i < 8; i++) {
                sent.add("https://shop.test/" + pass + "/" + i + ".jpg");
            }
            ingestion.onDataFragment(fragment("shop", sent), product, vertical);

            assertThat(product.getResources()).extracting(Resource::getUrl).containsAll(sent)
                    .contains("https://other.test/a.jpg").hasSizeLessThanOrEqualTo(10 + 2);
        }
    }

    /** GOU-5712: Awin serves the same file whatever the {@code feedId}, which changes between two reads of a feed. */
    @Test
    void anAwinImageSentAgainUnderAnotherFeedIdIsNotAdded() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        Product product = new Product(123L);
        newImage(awinUrl("a.jpg", "1", "k1"), "shop", 1);
        ingestion.onDataFragment(fragment("shop", List.of(awinUrl("a.jpg", "1", "k1"))), product, vertical);
        service.process(vertical, product);
        Resource image = product.getResources().iterator().next();
        String cacheKey = image.getCacheKey();
        String md5 = image.getMd5();
        ImageInfo analysis = image.getImageInfo();
        String cover = product.getCoverImagePath();
        DataFragment again = primaryFragment("shop", List.of(awinUrl("a.jpg", "2", "k1")));
        again.getResources().iterator().next().getTags().add("gallery");

        ingestion.onDataFragment(again, product, vertical);

        assertThat(product.getResources()).singleElement().isSameAs(image);
        assertThat(image.getUrl()).isEqualTo(awinUrl("a.jpg", "1", "k1"));
        assertThat(cacheKey).isNotBlank();
        assertThat(md5).isNotBlank();
        assertThat(image.getCacheKey()).isEqualTo(cacheKey);
        assertThat(image.getMd5()).isEqualTo(md5);
        assertThat(image.getImageInfo()).isSameAs(analysis);
        // The other tag tells an update from the PRIMARY mark that a copy removed leaves
        assertThat(image.getTags()).containsExactlyInAnyOrder(ResourceTag.PRIMARY.toString(), "gallery");
        assertThat(service.process(vertical, product)).isFalse();
        assertThat(product.getCoverImagePath()).isEqualTo(cover).isEqualTo(image.path());
    }

    @Test
    void anotherSignatureAnotherFileOrAnotherSourceIsAnotherAwinImage() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        for (DataFragment other : List.of(fragment("shop", List.of(awinUrl("a.jpg", "2", "k2"))),
                fragment("shop", List.of(awinUrl("b.jpg", "2", "k1"))),
                fragment("other", List.of(awinUrl("a.jpg", "2", "k1"))))) {
            Product product = new Product(123L);
            ingestion.onDataFragment(fragment("shop", List.of(awinUrl("a.jpg", "1", "k1"))), product, vertical);

            ingestion.onDataFragment(other, product, vertical);
            ingestion.onProduct(product, vertical);

            assertThat(product.getResources()).hasSize(2);
        }
        // The same whole address from another source stays one resource, as before
        Product product = new Product(123L);
        ingestion.onDataFragment(fragment("shop", List.of(awinUrl("a.jpg", "1", "k1"))), product, vertical);
        ingestion.onDataFragment(fragment("other", List.of(awinUrl("a.jpg", "1", "k1"))), product, vertical);
        assertThat(product.getResources()).singleElement()
                .satisfies(r -> assertThat(r.getDatasourceName()).isEqualTo("shop"));
    }

    @Test
    void theFeedIdOfAnotherHostStillMakesAnotherImage() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        for (String prefix : List.of("https://shop.test/?url=a.jpg&k=1&feedId=",
                "https://shop.test/?from=https://images2.productserve.com/?k=1&feedId=",
                "https://images2.productserve.com.shop.test/?url=a.jpg&k=1&feedId=",
                "https://images2.productserve.com/?url=a.jpg&k=1&xfeedId=",
                // Nothing else to tell the image
                "https://images2.productserve.com/?feedId=")) {
            Product product = new Product(123L);
            ingestion.onDataFragment(fragment("shop", List.of(prefix + "1")), product, vertical);
            ingestion.onDataFragment(fragment("shop", List.of(prefix + "2")), product, vertical);

            assertThat(product.getResources()).extracting(Resource::getUrl)
                    .containsExactlyInAnyOrder(prefix + "1", prefix + "2");
        }
    }

    @Test
    void theFeedIdIsIgnoredWhateverItsPlace() {
        String key = "https://images2.productserve.com/?url=ssl%3Aa.jpg&k=ab";

        assertThat(List.of("https://images2.productserve.com/?feedId=1&url=ssl%3Aa.jpg&k=ab",
                "https://images2.productserve.com/?url=ssl%3Aa.jpg&feedId=1&k=ab",
                "https://images2.productserve.com/?url=ssl%3Aa.jpg&k=ab&feedId=", key))
                .extracting(ImageIdentity::key).containsOnly(key);
        assertThat(ImageIdentity.key(null)).isNull();
    }

    /** The batch completes a product before aggregating it: the copy must not win over the cover on its MD5. */
    @Test
    void theCoverStaysWhenItsAwinCopiesAreAlreadyInPlace() throws Exception {
        capImagesAt(50);
        Product product = new Product(123L);
        Resource cover = analysedImage(awinUrl("a.jpg", "0", "k1"), "shop", 1, new float[] { 1.0f, 0.0f });
        product.getResources().add(cover);
        product.setCoverImagePath(cover.path());
        // Never downloaded, and met first by the choice between identical files
        addFirstCopy(product, cover);

        assertThat(service.process(vertical, product)).isTrue();

        assertThat(product.getResources()).singleElement().isSameAs(cover);
        assertThat(product.getCoverImagePath()).isEqualTo(cover.path());
    }

    /** Copies whose recorded files differ are kept by the MD5 filter, and weigh on the election of the cover. */
    @Test
    void theCoverStaysWhenItsRemovedCopiesMadeItsGroupTheMainOne() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        Product product = productWhoseCoverGroupIsMadeOfAwinCopies();
        String cover = product.getCoverImagePath();

        service.processProduct(vertical, product);
        ingestion.onProduct(product, vertical);

        assertThat(product.getResources()).hasSize(3).extracting(Resource::path).contains(cover);
        assertThat(product.getCoverImagePath()).isEqualTo(cover);
    }

    /**
     * Known limit of GOU-5712: the cover is kept by the completion that removes the copies only. Under the cap, the next
     * one elects it among the groups left, whether the completion or the aggregation removed the copies.
     */
    @Test
    void underTheCapTheCoverIsElectedAgainByTheCompletionAfterTheRemovalOfItsCopies() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        for (boolean removedByCompletion : List.of(true, false)) {
            Product product = productWhoseCoverGroupIsMadeOfAwinCopies();
            String cover = product.getCoverImagePath();
            // Copies all analysed and grouped: the batch skips the completion, and its aggregation removes them
            assertThat(service.shouldProcess(vertical, product)).isFalse();
            if (removedByCompletion) {
                service.processProduct(vertical, product);
            } else {
                ingestion.onProduct(product, vertical);
            }
            assertThat(product.getResources()).hasSize(3);
            assertThat(product.getCoverImagePath()).isEqualTo(cover);
            // Nothing changes until another reason starts a completion
            assertThat(service.process(vertical, product)).isFalse();

            service.processProduct(vertical, product);

            assertThat(product.getResources()).hasSize(3).extracting(Resource::path).contains(cover);
            assertThat(product.getCoverImagePath()).isNotEqualTo(cover)
                    .isIn(product.getResources().stream().filter(r -> r.getUrl().startsWith("https://shop.test/b"))
                            .map(Resource::path).toList());
        }
    }

    /** The cover and three copies, whose recorded files differ, against two images of another view. */
    private Product productWhoseCoverGroupIsMadeOfAwinCopies() throws Exception {
        Product product = new Product(123L);
        Resource cover = analysedImage(awinUrl("a.jpg", "0", "k1"), "shop", 1, new float[] { 1.0f, 0.0f });
        product.getResources().add(cover);
        product.setCoverImagePath(cover.path());
        for (int i = 1; i < 4; i++) {
            product.getResources().add(
                    analysedImage(awinUrl("a.jpg", "" + i, "k1"), "shop", 1 + i, new float[] { 1.0f, 0.0f }));
        }
        for (int i = 0; i < 2; i++) {
            product.getResources().add(
                    analysedImage("https://shop.test/b" + i + ".png", "shop", 10 + i, new float[] { 0.0f, 1.0f }));
        }
        return product;
    }

    @Test
    void ofTheAwinCopiesInPlaceTheMostUsefulOneStays() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        Resource pending = newImage(awinUrl("a.jpg", "1", "k1"), "shop", 1);
        Resource pendingPrimary = newImage(awinUrl("a.jpg", "2", "k1"), "shop", 1);
        pendingPrimary.getHardTags().add(ResourceTag.PRIMARY);
        Resource recent = analysedImage(awinUrl("a.jpg", "3", "k1"), "shop", 1, null);
        recent.setTimeStamp(2_000L);
        Resource old = analysedImage(awinUrl("a.jpg", "4", "k1"), "shop", 1, null);
        old.setTimeStamp(1_000L);
        Resource primary = analysedImage(awinUrl("a.jpg", "5", "k1"), "shop", 1, null);
        primary.setTimeStamp(3_000L);
        primary.getTags().add(ResourceTag.PRIMARY.toString());
        Resource cover = analysedImage(awinUrl("a.jpg", "6", "k1"), "shop", 1, null);
        cover.setTimeStamp(4_000L);
        // Their analysis succeeded; the one of the images above failed, the cover included
        Resource recentWithEmbedding = analysedImage(awinUrl("a.jpg", "8", "k1"), "shop", 1, new float[] { 1.0f, 0.0f });
        recentWithEmbedding.setTimeStamp(6_000L);
        Resource oldWithEmbedding = analysedImage(awinUrl("a.jpg", "9", "k1"), "shop", 1, new float[] { 1.0f, 0.0f });
        oldWithEmbedding.setTimeStamp(5_000L);
        Resource emptyEmbedding = analysedImage(awinUrl("a.jpg", "10", "k1"), "shop", 1, new float[0]);
        emptyEmbedding.setTimeStamp(1_500L);
        Resource leftOut = analysedImage(awinUrl("a.jpg", "7", "k1"), "shop", 1, null);
        leftOut.setEvicted(true);
        Product product = new Product(123L);
        product.setCoverImagePath(cover.path());

        // Each one stays among those that come after it
        List<Resource> order = List.of(cover, oldWithEmbedding, recentWithEmbedding, primary, old, emptyEmbedding, recent,
                pendingPrimary, pending);
        for (int i = 0; i < order.size(); i++) {
            product.setResources(new HashSet<>(order.subList(i, order.size())));
            product.getResources().add(leftOut);

            ingestion.onProduct(product, vertical);

            assertThat(product.getResources()).containsExactlyInAnyOrder(order.get(i), leftOut);
        }
        assertThat(cacheFileFor(recent.getUrl())).exists();
    }

    @Test
    void aFullSourceLosesNothingWhenItsAwinImagesComeBackUnderAnotherFeedId() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        Product product = new Product(123L);
        List<String> again = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            product.getResources().add(
                    analysedImage(awinUrl(i + ".jpg", "1", "k" + i), "shop", i, new float[] { 1.0f, 0.0f }));
            again.add(awinUrl(i + ".jpg", "2", "k" + i));
        }
        product.setCoverImagePath(product.getResources().iterator().next().path());
        String cover = product.getCoverImagePath();
        Set<Resource> before = Set.copyOf(product.getResources());

        for (List<String> sent : List.of(again.subList(7, 8), again)) {
            ingestion.onDataFragment(fragment("shop", sent), product, vertical);

            assertThat(product.getResources()).containsExactlyInAnyOrderElementsOf(before);
            assertThat(service.process(vertical, product)).isFalse();
            assertThat(product.getCoverImagePath()).isEqualTo(cover);
        }
    }

    /** Without vertical nor offer, no completion reads the product: only the ingestion cleans it. */
    @Test
    void anAwinImageNeverDownloadedIsNotStaleWhenSentUnderAnotherFeedId() throws Exception {
        MediaAggregationService ingestion = capImagesAt(3);
        Product product = new Product(123L);
        for (int i = 0; i < 3; i++) {
            product.getResources().add(newImage(awinUrl(i + ".jpg", "1", "k" + i), "shop", i));
            product.getResources().add(newImage(awinUrl(i + ".jpg", "2", "k" + i), "shop", i));
        }

        // The fourth image takes the place of one the source no longer sends
        ingestion.onDataFragment(fragment("shop", List.of(awinUrl("0.jpg", "3", "k0"), awinUrl("1.jpg", "3", "k1"),
                awinUrl("9.jpg", "3", "k9"))), product, vertical);

        assertThat(product.getResources()).extracting(r -> ImageIdentity.key(r.getUrl()))
                .containsExactlyInAnyOrder(ImageIdentity.key(awinUrl("0.jpg", "", "k0")),
                        ImageIdentity.key(awinUrl("1.jpg", "", "k1")), ImageIdentity.key(awinUrl("9.jpg", "", "k9")));
        assertThat(product.getResources()).extracting(Resource::getUrl)
                .contains(awinUrl("0.jpg", "1", "k0"), awinUrl("1.jpg", "1", "k1"));
    }

    @Test
    void anAwinCopyRemovedByTheBatchDoesNotComeBackWithTheFeed() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        Product product = new Product(123L);
        Resource kept = analysedImage(awinUrl("a.jpg", "1", "k1"), "shop", 1, new float[] { 1.0f, 0.0f });
        product.getResources().add(kept);
        product.setCoverImagePath(kept.path());
        Resource copy = newImage(awinUrl("a.jpg", "2", "k1"), "shop", 1);
        product.getResources().add(copy);
        // Batch: completion, then aggregation
        service.process(vertical, product);
        ingestion.onProduct(product, vertical);
        assertThat(product.getResources()).containsExactly(kept);

        for (String feedId : List.of("2", "3")) {
            ingestion.onDataFragment(fragment("shop", List.of(awinUrl("a.jpg", feedId, "k1"))), product, vertical);

            assertThat(product.getResources()).singleElement().isSameAs(kept);
            assertThat(service.process(vertical, product)).isFalse();
        }
    }

    /** Removing the analysed copy would lose the image: the full source then drops the copy never downloaded. */
    @Test
    void anAnalysedAwinCopyGoesBeforeAPrimaryOneNeverDownloaded() throws Exception {
        MediaAggregationService ingestion = capImagesAt(50);
        // At the maximum, then one above, where the source stays full without the analysed copy
        for (int others : List.of(49, 50)) {
            Product product = new Product(123L);
            for (int i = 0; i < others; i++) {
                product.getResources().add(analysedImage(awinUrl(i + ".jpg", "1", "k" + i), "shop", i, null));
            }
            product.getResources().iterator().next().getHardTags().add(ResourceTag.PRIMARY);
            Resource analysed = analysedImage(awinUrl("a.jpg", "1", "k"), "shop", 60, null);
            Resource primary = newImage(awinUrl("a.jpg", "2", "k"), "shop", 60);
            primary.getHardTags().add(ResourceTag.PRIMARY);
            product.getResources().addAll(List.of(analysed, primary));

            ingestion.onProduct(product, vertical);

            assertThat(product.getResources()).hasSize(others + 1).contains(analysed).doesNotContain(primary);
            assertThat(analysed.getHardTags()).containsExactly(ResourceTag.PRIMARY);
        }
    }

    @Test
    void theAwinCopyThatStaysKeepsThePrimaryRankOfTheOneRemoved() throws Exception {
        capImagesAt(3);
        for (boolean hardTag : List.of(true, false)) {
            Product product = new Product(123L);
            for (int i = 0; i < 5; i++) {
                product.getResources().add(groupedImage("shop", "large-" + i, 300 + i, new float[] { 1.0f, 0.0f }));
            }
            Resource cover = groupedImage("shop", "cover", 310, new float[] { 1.0f, 0.0f });
            product.getResources().add(cover);
            product.setCoverImagePath(cover.path());
            // Same group as the larger images: without its rank, the cap leaves it out
            Resource kept = analysedImage(awinUrl("a.jpg", "1", "k"), "shop", 1, new float[] { 0.95f, 0.3f });
            Resource primary = newImage(awinUrl("a.jpg", "2", "k"), "shop", 1);
            if (hardTag) {
                primary.getHardTags().add(ResourceTag.PRIMARY);
                kept.getImageInfo().setEmbedding(new float[] { 0.0f, 1.0f });
            } else {
                primary.getTags().add(ResourceTag.PRIMARY.toString());
            }
            product.getResources().addAll(List.of(kept, primary));

            service.processProduct(vertical, product);

            assertThat(product.getResources()).hasSize(3).contains(cover, kept).doesNotContain(primary);
            // The election reads the hard tags only
            assertThat(product.getCoverImagePath()).isEqualTo(hardTag ? kept.path() : cover.path());
        }
    }

    private static String awinUrl(String file, String feedId, String signature) {
        return "https://images2.productserve.com/?w=200&url=ssl%3Ashop.test%2F" + file + "&feedId=" + feedId + "&k="
                + signature;
    }

    /** Adds a copy of an Awin image, never downloaded, under a {@code feedId} that the product iterates first. */
    private void addFirstCopy(Product product, Resource image) throws Exception {
        for (int feedId = 1;; feedId++) {
            Resource copy = newImage(awinUrl("a.jpg", "" + feedId, "k1"), "shop", 1);
            product.getResources().add(copy);
            if (firstOf(product, image, copy) == copy) {
                return;
            }
            product.getResources().remove(copy);
        }
    }

    /** GOU-5019: the product of the card, 1,170 images in 8 groups, each with an embedding of 512 numbers. */
    @Test
    void aProductOf1170ImagesFallsUnderOneMegabyte() throws Exception {
        Product product = new Product(194252037577L);
        Random random = new Random(5019);
        for (int i = 0; i < 1_170; i++) {
            float[] embedding = new float[512];
            for (int d = 0; d < embedding.length; d++) {
                embedding[d] = (d % 8 == i % 8 ? 0.12f : 0.0f) + (float) random.nextGaussian() * 0.01f;
            }
            product.getResources().add(groupedImage("shop", "image-" + i, 400, embedding));
        }
        ObjectMapper mapper = new ObjectMapper();
        int before = mapper.writeValueAsBytes(product.getResources()).length;

        assertThat(service.process(vertical, product)).isTrue();

        int after = mapper.writeValueAsBytes(product.getResources()).length;
        assertThat(product.getResources()).hasSize(50);
        assertThat(product.getResources()).extracting(Resource::getGroup).contains(0, 1, 2, 3, 4, 5, 6, 7);
        assertThat(before).isGreaterThan(5_000_000);
        assertThat(after).as("%d bytes before", before).isLessThan(500_000);
    }

    /** GOU-5526: of two new identical files, only the one chosen is analysed. */
    @Test
    void aDuplicateOfThePassIsNeitherHashedNorReadForTextNorEmbedded() throws Exception {
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        when(imageService.buildImageInfo(any(File.class))).thenAnswer(call -> imageInfo(200, 200, null));
        Product product = new Product(123L);
        product.getResources().add(newImage("https://shop.test/a.png", "shop", 1));
        product.getResources().add(newImage("https://shop.test/b.png", "shop", 1));
        ResourceCompletionService.ImageOutcomes before = service.imageOutcomes();

        service.processProduct(vertical, product);

        assertThat(product.getResources()).singleElement().satisfies(kept -> {
            assertThat(kept.getImageInfo().getEmbedding()).containsExactly(1.0f, 0.0f);
            assertThat(kept.getImageInfo().getpHashValue()).isNotNull();
        });
        verify(embeddingService, times(1)).embed(any(Path.class));
        verify(addedTextDetector, times(1)).detect(any(File.class), any());
        // The dimensions of the twin are taken from the first file read
        verify(imageService, times(1)).buildImageInfo(any(File.class));
        assertThat(service.imageOutcomes().minus(before))
                .isEqualTo(new ResourceCompletionService.ImageOutcomes(1, 0, 1, 0));
    }

    /**
     * GOU-5526: the feed adds back the URL the completion left out. The same file wins as before this card, even the
     * URL just added when it comes first, and takes the analysis of its twin: nothing is analysed again.
     */
    @Test
    void aCopyAddedBackThatComesFirstTakesTheAnalysisOfItsTwin() throws Exception {
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        Product product = new Product(123L);
        Resource analysed = analysedImage("https://shop.test/analysed.png", "shop", 1, new float[] { 0.6f, 0.8f });
        analysed.getImageInfo().setAddedText(true);
        analysed.getImageInfo().setpHashValue(42L);
        analysed.getImageInfo().setpHashLength(64);
        analysed.getImageInfo().setConsistencyScore(0.5);
        product.getResources().add(analysed);
        product.setCoverImagePath(analysed.path());
        Resource added = addFirst(product, analysed, "https://shop.test/added-", "shop", 1);
        ResourceCompletionService.ImageOutcomes before = service.imageOutcomes();

        assertThat(service.process(vertical, product)).isTrue();

        assertThat(product.getResources()).containsExactly(added);
        assertThat(analysed.getStatus()).isEqualTo(ResourceStatus.MD5_DUPLICATE);
        ImageInfo copy = added.getImageInfo();
        assertThat(copy).isNotSameAs(analysed.getImageInfo());
        assertThat(copy.getEmbedding()).containsExactly(0.6f, 0.8f).isNotSameAs(analysed.getImageInfo().getEmbedding());
        assertThat(copy.getAddedText()).isTrue();
        assertThat(copy.getpHashValue()).isEqualTo(42L);
        assertThat(copy.getpHashLength()).isEqualTo(64);
        assertThat(copy.getWidth()).isEqualTo(200);
        assertThat(added.getResourceType()).isEqualTo(ResourceType.IMAGE);
        assertThat(added.getGroup()).isZero();
        assertThat(product.getCoverImagePath()).isEqualTo(added.path());

        // The next feed adds back the URL left out: it comes after the image kept, and is left out before its analysis
        Resource addedBack = new Resource(analysed.getUrl());
        addedBack.setDatasourceName("shop");
        product.getResources().add(addedBack);
        assertThat(service.process(vertical, product)).isTrue();

        assertThat(product.getResources()).containsExactly(added);
        assertThat(product.getCoverImagePath()).isEqualTo(added.path());
        verify(embeddingService, never()).embed(any(Path.class));
        verify(addedTextDetector, never()).detect(any(File.class), any());
        verify(imageService, never()).buildImageInfo(any(File.class));
        assertThat(service.imageOutcomes().minus(before))
                .isEqualTo(new ResourceCompletionService.ImageOutcomes(0, 1, 1, 0));
    }

    /** GOU-5526: at its maximum, the source keeps its cover among identical files, as GOU-5019 does. */
    @Test
    void theCoverInPlaceOfAFullSourceStaysWhenACopyComesFirst() throws Exception {
        capImagesAt(2);
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        Product product = new Product(123L);
        Resource cover = analysedImage("https://shop.test/cover.png", "shop", 10, new float[] { 1.0f, 0.0f });
        Resource other = analysedImage("https://shop.test/other.png", "shop", 11, new float[] { 0.0f, 1.0f });
        product.getResources().add(cover);
        product.getResources().add(other);
        product.setCoverImagePath(cover.path());
        service.processProduct(vertical, product);
        Set<Resource> kept = Set.copyOf(product.getResources());
        Integer coverGroup = cover.getGroup();
        Integer otherGroup = other.getGroup();
        assertThat(product.getCoverImagePath()).isEqualTo(cover.path());

        addFirst(product, cover, "https://other.test/copy-", "other", 10);
        service.processProduct(vertical, product);

        assertThat(product.getResources()).containsExactlyInAnyOrderElementsOf(kept);
        assertThat(product.getCoverImagePath()).isEqualTo(cover.path());
        assertThat(cover.getGroup()).isEqualTo(coverGroup);
        assertThat(other.getGroup()).isEqualTo(otherGroup);
        verify(embeddingService, never()).embed(any(Path.class));
        verify(addedTextDetector, never()).detect(any(File.class), any());
    }

    /** GOU-5526: at its maximum, the image declared main wins among identical files, and takes the analysis. */
    @Test
    void theMainImageOfAFullSourceTakesTheAnalysisOfTheIdenticalFile() throws Exception {
        capImagesAt(2);
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        Product product = new Product(123L);
        Resource cover = analysedImage("https://shop.test/large.png", "shop", 20, new float[] { 1.0f, 0.0f });
        cover.getImageInfo().setWidth(300);
        cover.getImageInfo().setHeight(300);
        Resource twin = analysedImage("https://shop.test/twin.png", "shop", 21, new float[] { 1.0f, 0.0f });
        product.getResources().add(cover);
        product.getResources().add(twin);
        service.processProduct(vertical, product);
        assertThat(product.getCoverImagePath()).isEqualTo(cover.path());

        // Comes after its twin: without the rule of GOU-5019, the twin would win
        Resource primary = null;
        for (int i = 0; primary == null; i++) {
            Resource candidate = newImage("https://other.test/main-" + i + ".png", "other", 21);
            product.getResources().add(candidate);
            if (firstOf(product, twin, candidate) == twin) {
                primary = candidate;
            } else {
                product.getResources().remove(candidate);
            }
        }
        primary.getTags().add(ResourceTag.PRIMARY.toString());

        service.processProduct(vertical, product);

        assertThat(product.getResources()).containsExactlyInAnyOrder(cover, primary);
        assertThat(twin.getStatus()).isEqualTo(ResourceStatus.MD5_DUPLICATE);
        assertThat(primary.getImageInfo().getEmbedding()).containsExactly(1.0f, 0.0f);
        assertThat(primary.getGroup()).isEqualTo(cover.getGroup()).isZero();
        assertThat(product.getCoverImagePath()).isEqualTo(cover.path());
        verify(embeddingService, never()).embed(any(Path.class));
        verify(addedTextDetector, never()).detect(any(File.class), any());
    }

    @Test
    void anImageTooSmallIsNeitherHashedNorReadForTextNorEmbedded() throws Exception {
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        vertical.getResourcesConfig().setMinPixelsEvictionSize(2_000);
        when(imageService.buildImageInfo(any(File.class))).thenAnswer(call -> imageInfo(20, 20, null));
        Product product = new Product(123L);
        Resource small = newImage("https://shop.test/small.png", "shop", 1);
        product.getResources().add(small);
        ResourceCompletionService.ImageOutcomes before = service.imageOutcomes();

        service.processProduct(vertical, product);

        assertThat(product.getResources()).isEmpty();
        assertThat(small.getStatus()).isEqualTo(ResourceStatus.TOO_SMALL);
        assertThat(small.getImageInfo().getpHashValue()).isNull();
        verify(embeddingService, never()).embed(any(Path.class));
        verify(addedTextDetector, never()).detect(any(File.class), any());
        assertThat(service.imageOutcomes().minus(before))
                .isEqualTo(new ResourceCompletionService.ImageOutcomes(0, 0, 0, 1));
    }

    /** A file lost from the cache whose download fails is left out first: it does not take the place of its twin. */
    @Test
    void aResourceInFailureDoesNotLeaveOutItsValidTwin() throws Exception {
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        Product product = new Product(123L);
        Resource valid = newImage("https://shop.test/valid.png", "shop", 5);
        Resource lost = analysedImage("http://127.0.0.1:1/lost.png", "shop", 5, new float[] { 0.6f, 0.8f });
        assertThat(cacheFileFor(lost.getUrl()).delete()).isTrue();
        product.getResources().add(lost);
        product.getResources().add(valid);
        product.setCoverImagePath(lost.path());

        service.processProduct(vertical, product);

        assertThat(lost.isEvicted()).isTrue();
        assertThat(lost.getStatus()).isNotEqualTo(ResourceStatus.MD5_DUPLICATE);
        assertThat(product.getResources()).containsExactly(valid);
        assertThat(valid.getImageInfo().getEmbedding()).containsExactly(0.6f, 0.8f);
        assertThat(product.getCoverImagePath()).isEqualTo(valid.path());
        verify(embeddingService, never()).embed(any(Path.class));
    }

    /** With override, the analysis is made again, once per file, without taking the previous one. */
    @Test
    void anOverrideAnalysesEachFileOnceAgain() throws Exception {
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        when(imageService.buildImageInfo(any(File.class))).thenAnswer(call -> imageInfo(200, 200, null));
        vertical.getResourcesConfig().setOverrideResources(true);
        Product product = new Product(123L);
        product.getResources().add(analysedImage("https://shop.test/analysed.png", "shop", 1, new float[] { 0.6f, 0.8f }));
        product.getResources().add(newImage("https://shop.test/added.png", "shop", 1));

        service.processProduct(vertical, product);

        assertThat(product.getResources()).singleElement()
                .satisfies(kept -> assertThat(kept.getImageInfo().getEmbedding()).containsExactly(1.0f, 0.0f));
        verify(embeddingService, times(1)).embed(any(Path.class));
        verify(addedTextDetector, times(1)).detect(any(File.class), any());
    }

    /** An analysis without embedding cannot be copied: the image chosen is analysed. */
    @Test
    void anAnalysisWithoutEmbeddingIsMadeAgain() throws Exception {
        DjlImageEmbeddingService embeddingService = embeddingReturning(new float[] { 1.0f, 0.0f });
        when(imageService.buildImageInfo(any(File.class))).thenAnswer(call -> imageInfo(200, 200, null));
        Product product = new Product(123L);
        Resource analysed = analysedImage("https://shop.test/analysed.png", "shop", 1, null);
        product.getResources().add(analysed);
        Resource added = addFirst(product, analysed, "https://shop.test/added-", "shop", 1);

        service.processProduct(vertical, product);

        assertThat(product.getResources()).containsExactly(added);
        assertThat(added.getImageInfo().getEmbedding()).containsExactly(1.0f, 0.0f);
        verify(embeddingService, times(1)).embed(any(Path.class));
    }

    /** GOU-5536: the images of the brand enter the gallery and its groups, never the election of a correct cover. */
    @Test
    void theImagesOfTheBrandChangeNoCorrectCover() throws Exception {
        for (int run = 0; run < 20; run++) {
            Product product = new Product(123L);
            for (int i = 0; i < 9; i++) {
                // Three groups of three views: the main one depends on the order of the set
                float[] view = i % 3 == 0 ? new float[] { 1.0f, 0.0f, 0.1f * i } : i % 3 == 1
                        ? new float[] { 0.0f, 1.0f, 0.1f * i } : new float[] { 0.1f * i, 0.0f, -1.0f };
                product.getResources().add(groupedImage("shop", run + "-" + i, 200, view));
            }
            service.processProduct(vertical, product);
            String cover = product.getCoverImagePath();
            for (int i = 0; i < 6; i++) {
                product.getResources().add(brandImage(run + "-brand-" + i, i, false, new float[] { 0.0f, 0.9f, 0.4f }));
            }

            service.processProduct(vertical, product);

            assertThat(product.getCoverImagePath()).as("run " + run).isEqualTo(cover);
            assertThat(imagesOf(product, "manufacturer")).hasSize(6).allMatch(image -> image.getGroup() != null);
            assertThat(service.shouldProcess(vertical, product)).as("nothing left for a second pass").isFalse();
        }
    }

    /** GOU-5536: the same when no image of the brand is retained, lost from the cache or identical to one of ours. */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void theImagesOfTheBrandLeftOutChangeNoCorrectCover(boolean identical) throws Exception {
        for (int run = 0; run < 40; run++) {
            Product product = new Product(123L);
            for (int i = 0; i < 9; i++) {
                float[] view = i % 3 == 0 ? new float[] { 1.0f, 0.0f, 0.1f * i } : i % 3 == 1
                        ? new float[] { 0.0f, 1.0f, 0.1f * i } : new float[] { 0.1f * i, 0.0f, -1.0f };
                product.getResources().add(groupedImage("shop", identical + "-" + run + "-" + i, 200, view));
            }
            service.processProduct(vertical, product);
            String cover = product.getCoverImagePath();
            for (int i = 0; i < 6; i++) {
                String name = identical + "-" + run + "-brand-" + i;
                Resource left = identical ? brandImage(name, i, false, new float[] { 0.0f, 0.9f, 0.4f })
                        : new Resource("https://brand.example/" + name + ".webp");
                left.setDatasourceName("manufacturer");
                if (identical) {
                    left.setMd5(identical + "-" + run + "-" + i);
                }
                product.getResources().add(left);
            }

            service.processProduct(vertical, product);

            assertThat(imagesOf(product, "manufacturer")).isEmpty();
            assertThat(product.getCoverImagePath()).as("run " + run).isEqualTo(cover);
        }
    }

    /** ADR 0028, section 8: only for a cover missing or with added text, and only by an image known to have none. */
    @Test
    void anImageOfTheBrandReplacesACoverThatIsMissingOrCarriesText() throws Exception {
        Resource ours = groupedImage("shop", "ours", 200, new float[] { 1.0f, 0.0f });
        ours.getImageInfo().setAddedText(true);
        Resource withText = brandImage("brand-0", 0, true, new float[] { 0.0f, 1.0f });
        Resource unknown = brandImage("brand-1", 1, null, new float[] { 0.0f, 1.0f });
        Resource clean = brandImage("brand-2", 2, false, new float[] { 0.0f, 1.0f });
        Resource cleanToo = brandImage("brand-3", 3, false, new float[] { 0.0f, 1.0f });
        Product product = new Product(123L);
        product.getResources().addAll(List.of(ours, withText, unknown));

        service.processProduct(vertical, product);
        assertThat(product.getCoverImagePath()).as("no image of the brand is known to have no text").isEqualTo(ours.path());

        product.getResources().addAll(List.of(cleanToo, clean));
        for (int pass = 0; pass < 2; pass++) {
            service.processProduct(vertical, product);
            assertThat(product.getCoverImagePath()).as("the first clean image of the page").isEqualTo(clean.path());
        }

        ours.getImageInfo().setAddedText(null);
        service.processProduct(vertical, product);
        assertThat(product.getCoverImagePath()).as("text not known on ours").isEqualTo(ours.path());

        product.getResources().remove(ours);
        service.processProduct(vertical, product);
        assertThat(product.getCoverImagePath()).as("no image but those of the brand").isEqualTo(clean.path());
    }

    /**
     * GOU-5536: the batch never asks a brand site, even for a file lost from the cache, and of two identical files the
     * one of the merchant stays, whatever the order, so that disabling the brand takes nothing from it.
     */
    @Test
    void theBatchAsksNothingToABrandSiteAndKeepsTheFileOfTheMerchant() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer brandSite = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        brandSite.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        brandSite.start();
        try {
            String origin = "http://127.0.0.1:" + brandSite.getAddress().getPort();
            DjlImageEmbeddingService embeddings = embeddingReturning(new float[] { 1.0f, 0.0f });
            when(imageService.buildImageInfo(any(File.class))).thenAnswer(call -> imageInfo(200, 200, null));
            Product product = new Product(123L);
            Resource merchant = newImage("https://example.test/merchant.png", "shop", 7);
            product.getResources().add(merchant);
            Resource copy = addFirst(product, merchant, origin + "/copy-", "manufacturer", 7);
            Resource neverDownloaded = new Resource(origin + "/never.webp");
            neverDownloaded.setDatasourceName("manufacturer");
            Resource lost = processedImageWithoutFile(origin + "/lost.webp", "lost", 200, 200);
            lost.setDatasourceName("manufacturer");
            product.getResources().addAll(List.of(neverDownloaded, lost));

            service.processProduct(vertical, product);

            assertThat(requests).hasValue(0);
            assertThat(product.getResources()).containsExactly(merchant);
            assertThat(copy.getStatus()).isEqualTo(ResourceStatus.MD5_DUPLICATE);
            assertThat(product.getCoverImagePath()).isEqualTo(merchant.path());
            verify(embeddings, times(1)).embed(any(Path.class));
            assertThat(service.shouldProcess(vertical, product)).isFalse();
        } finally {
            brandSite.stop(0);
        }
    }

    /** An image of the brand, analysed, at its rank on the page. */
    private Resource brandImage(String name, int rank, Boolean addedText, float[] embedding) throws Exception {
        Resource image = groupedImage("manufacturer", name, 400, embedding);
        image.setTags(Set.of(ReferenceProjectionService.BRAND_IMAGE_RANK_TAG + rank));
        image.getImageInfo().setAddedText(addedText);
        return image;
    }

    private DjlImageEmbeddingService embeddingReturning(float[] embedding) throws Exception {
        DjlImageEmbeddingService embeddingService = mock(DjlImageEmbeddingService.class);
        when(embeddingService.embed(any(Path.class))).thenAnswer(call -> embedding.clone());
        service = newService(embeddingService);
        return embeddingService;
    }

    /** Adds a new copy of {@code existing} whose URL the product iterates first, as a HashSet orders them. */
    private Resource addFirst(Product product, Resource existing, String urlPrefix, String source, int seed)
            throws Exception {
        for (int i = 0;; i++) {
            Resource candidate = newImage(urlPrefix + i + ".png", source, seed);
            product.getResources().add(candidate);
            if (firstOf(product, existing, candidate) == candidate) {
                return candidate;
            }
            product.getResources().remove(candidate);
        }
    }

    private Resource firstOf(Product product, Resource a, Resource b) {
        return product.getResources().stream().filter(r -> r.equals(a) || r.equals(b)).findFirst().orElseThrow();
    }

    /** A resource sent by a feed, never downloaded, whose cached file is the image of {@code seed}. */
    private Resource newImage(String url, String source, int seed) throws Exception {
        writeSeededPng(url, seed);
        Resource resource = new Resource(url);
        resource.setDatasourceName(source);
        return resource;
    }

    /** A resource analysed by an earlier pass, whose cached file is the image of {@code seed}. */
    private Resource analysedImage(String url, String source, int seed, float[] embedding) throws Exception {
        String md5 = writeSeededPng(url, seed);
        Resource resource = processedImageWithoutFile(url, md5, 200, 200);
        resource.setDatasourceName(source);
        resource.setGroup(0);
        resource.getImageInfo().setEmbedding(embedding);
        return resource;
    }

    /** Writes the same bytes for the same seed, and returns their MD5. */
    private String writeSeededPng(String url, int seed) throws Exception {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        image.setRGB(seed % 200, seed / 200, 0xFFFFFF);
        File file = cacheFileFor(url);
        ImageIO.write(image, "png", file);
        return DigestUtils.md5Hex(java.nio.file.Files.readAllBytes(file.toPath()));
    }

    private MediaAggregationService capImagesAt(int max) {
        config.setMaxImagesPerSource(max);
        when(imageService.buildImageInfo(any(File.class)))
                .thenAnswer(call -> imageInfo(200, 200, new float[] { 1.0f, 0.0f }));
        service = newService(null);
        return new MediaAggregationService(LoggerFactory.getLogger(getClass()), SourceImageCap.from(apiProperties));
    }

    private DataFragment fragment(String source, List<String> urls) throws Exception {
        DataFragment fragment = new DataFragment();
        fragment.setDatasourceName(source);
        for (String url : urls) {
            fragment.addResource(url, new HashSet<>());
        }
        return fragment;
    }

    private DataFragment primaryFragment(String source, List<String> urls) throws Exception {
        DataFragment fragment = fragment(source, urls);
        fragment.getResources().forEach(r -> r.getTags().add(ResourceTag.PRIMARY.toString()));
        return fragment;
    }

    /** URLs whose files, all different, are already in the cache: nothing is downloaded. */
    private List<String> newUrls(String prefix, int count) throws Exception {
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String url = "https://example.test/" + prefix + "/" + i + ".png";
            BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
            image.setRGB(i, i, url.hashCode() | 1);
            ImageIO.write(image, "png", cacheFileFor(url));
            urls.add(url);
        }
        return urls;
    }

    private Set<Resource> imagesOf(Product product, String source) {
        return product.getResources().stream()
                .filter(r -> source.equals(r.getDatasourceName()) && r.getResourceType() == ResourceType.IMAGE)
                .collect(Collectors.toSet());
    }

    private Resource groupedImage(String source, String name, int size, float[] embedding) throws Exception {
        String url = "https://example.test/" + name + ".jpg";
        writeTextToCache(url, name);
        Resource resource = processedImageWithoutFile(url, name, size, size);
        resource.setDatasourceName(source);
        resource.setGroup(0);
        resource.getImageInfo().setEmbedding(embedding);
        return resource;
    }

    private Product newImageProduct(String url) throws Exception {
        Product product = new Product(3666178010109L);
        product.getResources().add(new Resource(url));
        writePngToCache(url, 100, 100);
        when(imageService.buildImageInfo(any(File.class))).thenReturn(imageInfo(100, 100, null));
        return product;
    }

    private Resource processedImage(String url, String md5, int width, int height) throws Exception {
        writePngToCache(url, width, height);
        return processedImageWithoutFile(url, md5, width, height);
    }

    private Resource processedImageWithoutFile(String url, String md5, int width, int height) throws Exception {
        Resource resource = new Resource(url);
        resource.setProcessed(true);
        resource.setCacheKey(IdHelper.generateResourceId(url));
        resource.setFileName("image");
        resource.setExtension("jpg");
        resource.setMd5(md5);
        resource.setResourceType(ResourceType.IMAGE);
        resource.setImageInfo(imageInfo(width, height, null));
        return resource;
    }

    private ImageInfo imageInfo(int width, int height, float[] embedding) {
        ImageInfo imageInfo = new ImageInfo();
        imageInfo.setWidth(width);
        imageInfo.setHeight(height);
        imageInfo.setEmbedding(embedding);
        return imageInfo;
    }

    private void writePngToCache(String url, int width, int height) throws Exception {
        File cacheFile = cacheFileFor(url);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.getGraphics().setColor(Color.WHITE);
        image.getGraphics().fillRect(0, 0, width, height);
        ImageIO.write(image, "png", cacheFile);
    }

    private void writeTextToCache(String url, String text) throws Exception {
        java.nio.file.Files.writeString(cacheFileFor(url).toPath(), text);
    }

    private File cacheFileFor(String url) throws Exception {
        Resource resource = new Resource(url);
        resource.setCacheKey(IdHelper.generateResourceId(url));
        File cacheFile = resourceService.getCacheFile(resource);
        assertThat(cacheFile.getParentFile().exists()).isTrue();
        return cacheFile;
    }
}
