package org.open4goods.api.services.completion;

import java.awt.Color;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.Collectors;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.client.ClientProtocolException;
import org.apache.http.client.fluent.Request;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.tika.Tika;
import org.apache.tika.config.TikaConfig;
import org.apache.tika.langdetect.optimaize.OptimaizeLangDetector;
import org.apache.tika.language.detect.LanguageDetector;
import org.apache.tika.language.detect.LanguageResult;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.ResourceCompletionConfig;
import org.open4goods.api.config.yml.ResourceCompletionUrlTemplate;
import org.open4goods.api.services.imagetext.AddedTextDetector;
import org.open4goods.api.services.resource.SourceImageCap;
import org.open4goods.commons.services.AbstractCompletionService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.embedding.service.image.DjlImageEmbeddingService;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.PdfInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceStatus;
import org.open4goods.model.resource.ResourceTag;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.vertical.ResourcesAggregationConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.imageprocessing.service.ImageMagickService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

import dev.brachtendorf.jimagehash.hash.Hash;
import jakarta.annotation.PostConstruct;
import dev.brachtendorf.jimagehash.hashAlgorithms.HashingAlgorithm;
import dev.brachtendorf.jimagehash.hashAlgorithms.PerceptiveHash;

/**
 * Completes product resources by adding configured URLs, downloading missing
 * files, extracting metadata, filtering invalid resources, clustering images and
 * choosing a product cover.
 */
public class ResourceCompletionService extends AbstractCompletionService
{

    /** Default cover path when no usable image remains. */
    private static final String NO_IMAGE_PATH = "/icons/no-image.png";

    /** Short sides, in pixels, of the two first groups of covers without added text (ADR 0029, section 7). */
    private static final int LARGE_COVER_SIDE = 600;
    private static final int SMALL_COVER_SIDE = 300;
    /** Group of the images with added text, not analysed or too small: only the usual election takes them. */
    private static final int LAST_COVER_TIER = 3;
    /** Smallest cover side accepted by the Google CSS input ({@code CssEligibilityService} of front-api). */
    private static final int SHOPPING_COVER_SIDE = 500;

    private static final Tika TIKA = new Tika();
    private static final TikaConfig TIKA_CONFIG = TikaConfig.getDefaultConfig();
    private static final Set<String> IMAGE_MIME_TYPES = Set.of(
            "image/png", "image/jpg", "image/jpeg", "image/webp", "image/gif");
    private static final Set<String> VIDEO_MIME_TYPES = Set.of(
            "video/quicktime", "video/mp4", "video/mpeg", "video/ogg", "video/webm",
            "video/x-msvideo", "video/x-ms-wmv", "video/3gpp", "video/3gpp2");

    private final ResourceCompletionConfig config;
    private final ImageMagickService imageService;
    private final ResourceService resourceService;
    private final DjlImageEmbeddingService embeddingService;
    private final AddedTextDetector addedTextDetector;
    private final HashingAlgorithm hasher;
    private final SourceImageCap imageCap;

    private volatile LanguageDetector pdfLanguageDetector;

    /** Counts of the image analysis, shared by the products completed in parallel (GOU-5526). */
    private final LongAdder imagesAnalysed = new LongAdder();
    private final LongAdder analysesCopied = new LongAdder();
    private final LongAdder duplicatesLeftOut = new LongAdder();
    private final LongAdder tooSmallLeftOut = new LongAdder();

    /** Usable analysis of an image, and the status its analysis gave it. */
    private record KnownAnalysis(ImageInfo imageInfo, ResourceStatus status)
    {
    }

    /**
     * Counts of the image analysis (GOU-5526), read before and after the completion of a vertical.
     *
     * @param analysed images analysed (perceptive hash, added text, embedding)
     * @param copied images that took the analysis of an identical file instead
     * @param duplicatesLeftOut images left out as MD5 duplicates before their analysis
     * @param tooSmallLeftOut images left out as too small before their analysis
     */
    public record ImageOutcomes(long analysed, long copied, long duplicatesLeftOut, long tooSmallLeftOut)
    {

        /**
         * @param before counts taken earlier
         * @return the counts added since {@code before}
         */
        public ImageOutcomes minus(ImageOutcomes before)
        {
            return new ImageOutcomes(analysed - before.analysed, copied - before.copied,
                    duplicatesLeftOut - before.duplicatesLeftOut, tooSmallLeftOut - before.tooSmallLeftOut);
        }

        /**
         * @return e.g. {@code analysed 120, analysis copied 40, duplicates left out 1235, too small left out 3}
         */
        public String summary()
        {
            return "analysed %d, analysis copied %d, duplicates left out %d, too small left out %d"
                    .formatted(analysed, copied, duplicatesLeftOut, tooSmallLeftOut);
        }
    }

    /**
     * Creates the resource completion service.
     *
     * @param imageService image information extraction service
     * @param verticalConfigService vertical configuration service
     * @param resourceService local resource cache service
     * @param dataRepository product repository
     * @param apiProperties API configuration properties
     * @param embeddingService optional image embedding service
     * @param addedTextDetector detector of the text added to the images (GOU-4567)
     */
    public ResourceCompletionService(ImageMagickService imageService,
                                     VerticalsConfigService verticalConfigService,
                                     ResourceService resourceService,
                                     ProductRepository dataRepository,
                                     ApiProperties apiProperties,
                                     DjlImageEmbeddingService embeddingService,
                                     AddedTextDetector addedTextDetector)
    {
        super(dataRepository, verticalConfigService, apiProperties.logsFolder(), apiProperties.aggLogLevel());
        this.config = Optional.ofNullable(apiProperties.getResourceCompletionConfig())
                .orElseGet(ResourceCompletionConfig::new);
        this.imageCap = new SourceImageCap(config.getMaxImagesPerSource());
        this.imageService = imageService;
        this.resourceService = resourceService;
        this.embeddingService = embeddingService;
        this.addedTextDetector = addedTextDetector;
        this.hasher = new PerceptiveHash(config.getPerceptiveHashSize());
        this.hasher.setOpaqueHandling(Color.WHITE, config.getPerceptiveHashAlphaThreshold());
    }

    /**
     * Warms up the PDF language detector on startup to avoid first-hit latency spikes.
     */
    @PostConstruct
    public void warmPdfLanguageDetector()
    {
        logger.info("Warming up PDF language detector...");
        try
        {
            pdfLanguageDetector();
            logger.info("PDF language detector warmed up successfully.");
        }
        catch (Exception e)
        {
            logger.error("Failed to warm PDF language detector at startup", e);
        }
    }

    /**
     * Returns whether this product still needs resource completion.
     *
     * @param vertical vertical configuration
     * @param data product to inspect
     * @return true when resources need downloading, configured templates are
     *         missing, a source holds more images than its maximum, image grouping/cover
     *         data is stale, a better cover without added text is known, or override is enabled
     */
    @Override
    public boolean shouldProcess(VerticalConfig vertical, Product data)
    {
        if (overrideResources(vertical))
        {
            return true;
        }

        boolean hasUnprocessed = data.getResources().stream()
                .anyMatch(r -> !r.isProcessed() && !r.isEvicted());
        if (hasUnprocessed)
        {
            return true;
        }

        if (isCoverFileMissing(data) || imageCap.isExceeded(data))
        {
            return true;
        }

        boolean missingTemplate = templateUrls(data).stream()
                .anyMatch(url -> data.getResources().stream().noneMatch(r -> url.equals(r.getUrl())));
        if (missingTemplate)
        {
            return true;
        }

        boolean imageNeedsGrouping = data.getResources().stream()
                .filter(r -> !r.isEvicted())
                .filter(r -> r.getResourceType() == ResourceType.IMAGE)
                .anyMatch(r -> r.getGroup() == null);

        return imageNeedsGrouping || StringUtils.isBlank(data.getCoverImagePath()) || isBetterCoverKnown(data);
    }

    /**
     * Resource completion does not map to one external datasource key.
     *
     * @return null
     */
    @Override
    public String getDatasourceName()
    {
        return null;
    }

    /**
     * Completes all product resources and updates the product cover image, in three steps (GOU-5526):
     * <ol>
     *   <li><b>read</b> each resource to process: file, size, MD5, MIME type and, for an image, its dimensions, with no
     *       computation on the image;</li>
     *   <li><b>choose</b> with {@link #filterRetainedResources}: MD5 exclusions, MD5 duplicates, images too small;</li>
     *   <li><b>analyse</b> (perceptive hash, added text, embedding) only the images chosen, unless an identical file of
     *       the product already holds a usable analysis, which is then copied.</li>
     * </ol>
     * The choice is the one made before this split: the same file wins, even when it is the one the feed has just added
     * back, and takes the analysis of its identical twin.
     *
     * @param vertical vertical configuration
     * @param data product being processed
     */
    @Override
    public void processProduct(VerticalConfig vertical, Product data)
    {
        Resource coverInPlace = coverResource(data).orElse(null);
        addTemplateResources(data);
        data.getResources().forEach(r -> r.setGroup(null));

        boolean override = overrideResources(vertical);
        // Taken before reading: a resource read again gets a new ImageInfo
        Map<String, KnownAnalysis> knownAnalyses = override ? Map.of() : knownAnalyses(data);
        List<Resource> resourcesToProcess = data.getResources().stream()
                .filter(r -> override || !r.isEvicted())
                .filter(r -> override || !r.isProcessed() || isCacheFileMissing(r))
                .toList();
        Map<String, ImageInfo> sizesByMd5 = new HashMap<>();
        List<Resource> imagesToAnalyse = new ArrayList<>();
        for (Resource resource : resourcesToProcess)
        {
            if (readResource(resource, vertical, knownAnalyses, sizesByMd5))
            {
                imagesToAnalyse.add(resource);
            }
        }

        data.getResources().forEach(r -> normalizeFileNameIfNeeded(r, data));

        List<Resource> retainedResources = filterRetainedResources(data, vertical, coverInPlace);
        int analysed = analyseChosenImages(imagesToAnalyse, knownAnalyses, vertical);
        retainedResources = retainedResources.stream().filter(r -> !r.isEvicted()).toList();
        data.setResources(retainedResources.stream().collect(Collectors.toSet()));

        List<Resource> imageResources = retainedResources.stream()
                .filter(r -> r.getResourceType() == ResourceType.IMAGE)
                .filter(r -> r.getImageInfo() != null)
                .toList();
        List<List<Resource>> clusters = classifyWithEmbeddings(imageResources);
        // Only here are the size and the group of every image known (GOU-5019)
        int trimmed = imageCap.trim(data, coverInPlace, templateUrls(data));
        if (trimmed > 0)
        {
            clusters = classifyWithEmbeddings(imageResources.stream().filter(data.getResources()::contains).toList());
        }
        logger.info("{} - {} retained resources, {} processed, {} images analysed, {} left out by the image cap, {} clusters",
                data.gtin(), data.getResources().size(), resourcesToProcess.size(), analysed, trimmed, clusters.size());

        setCoverImage(data, chooseCover(data, coverInPlace, clusters));
    }

    /**
     * Counts of the image analysis since the start of the application, to be read before and after a pass (GOU-5526).
     *
     * @return the current counts
     */
    public ImageOutcomes imageOutcomes()
    {
        return new ImageOutcomes(imagesAnalysed.sum(), analysesCopied.sum(), duplicatesLeftOut.sum(),
                tooSmallLeftOut.sum());
    }

    /**
     * Usable analyses of the images of the product, by MD5, before any resource is read again. Of several identical
     * files, the one whose added text is known is preferred.
     *
     * @param data product to inspect
     * @return analyses by MD5
     */
    private Map<String, KnownAnalysis> knownAnalyses(Product data)
    {
        Map<String, KnownAnalysis> analyses = new HashMap<>();
        for (Resource resource : data.getResources())
        {
            if (resource.getResourceType() != ResourceType.IMAGE || StringUtils.isBlank(resource.getMd5())
                    || !isUsableAnalysis(resource.getImageInfo()))
            {
                continue;
            }
            KnownAnalysis analysis = new KnownAnalysis(resource.getImageInfo(), resource.getStatus());
            analyses.merge(resource.getMd5(), analysis,
                    (first, second) -> first.imageInfo().getAddedText() == null ? second : first);
        }
        return analyses;
    }

    /**
     * An analysis can be copied when it holds the dimensions and the embedding of the image.
     *
     * @param imageInfo analysis to inspect, may be null
     * @return true when usable
     */
    private static boolean isUsableAnalysis(ImageInfo imageInfo)
    {
        return imageInfo != null && imageInfo.getWidth() != null && imageInfo.getHeight() != null
                && imageInfo.getEmbedding() != null && imageInfo.getEmbedding().length > 0;
    }

    /**
     * Analyses the images read during this pass and still retained after the choice, or copies the analysis of an
     * identical file. Counts the images read during this pass and left out before their analysis.
     *
     * @param imagesToAnalyse images read during this pass, before the choice
     * @param knownAnalyses usable analyses by MD5, empty when resources are processed again by override
     * @param vertical vertical of the product
     * @return number of images analysed
     */
    private int analyseChosenImages(List<Resource> imagesToAnalyse, Map<String, KnownAnalysis> knownAnalyses,
            VerticalConfig vertical)
    {
        int analysed = 0;
        for (Resource image : imagesToAnalyse)
        {
            if (image.isEvicted())
            {
                if (image.getStatus() == ResourceStatus.MD5_DUPLICATE)
                {
                    duplicatesLeftOut.increment();
                }
                else if (image.getStatus() == ResourceStatus.TOO_SMALL)
                {
                    tooSmallLeftOut.increment();
                }
                continue;
            }
            KnownAnalysis known = knownAnalyses.get(image.getMd5());
            if (known != null)
            {
                copyAnalysis(known, image);
                analysesCopied.increment();
                continue;
            }
            analyseImage(image, vertical);
            analysed++;
        }
        return analysed;
    }

    /**
     * Gives an image a separate copy of the analysis of an identical file: the consistency score is then written for
     * each image, and the group is computed again.
     *
     * @param source analysis of the identical file
     * @param image image to update
     */
    private void copyAnalysis(KnownAnalysis source, Resource image)
    {
        ImageInfo from = source.imageInfo();
        ImageInfo copy = new ImageInfo();
        copy.setWidth(from.getWidth());
        copy.setHeight(from.getHeight());
        copy.setpHashValue(from.getpHashValue());
        copy.setpHashLength(from.getpHashLength());
        copy.setEmbedding(from.getEmbedding().clone());
        // Unknown stays unknown: the image-text backfill fills it
        copy.setAddedText(from.getAddedText());
        image.setImageInfo(copy);
        image.setResourceType(ResourceType.IMAGE);
        if (source.status() == ResourceStatus.PERCEPTIV_HASH_FAIL)
        {
            image.setStatus(ResourceStatus.PERCEPTIV_HASH_FAIL);
        }
        logger.info("Analysis copied from an identical file: {}", safeLogUrl(image.getUrl()));
    }

    /**
     * Keeps the cover of a product with a source at its maximum of images: the images left out change the weight of
     * the groups, which must not change the cover (GOU-5019). A {@code PRIMARY} image still replaces a cover that is
     * not one: only the hard tag counts here, as in {@link #electCover}, otherwise the election would run and could
     * pick a third image. The election is unchanged for any other product.
     *
     * @param data product to inspect
     * @param coverInPlace image used as cover before this completion, may be null
     * @param representativeImages one image per image cluster
     * @return true when the cover is kept
     */
    private boolean isCoverKept(Product data, Resource coverInPlace, List<Resource> representativeImages)
    {
        if (coverInPlace == null || !data.getResources().contains(coverInPlace) || !imageCap.isReached(data))
        {
            return false;
        }
        // With cover-without-added-text, always from the same image: the cover would otherwise alternate between two
        if ((config.isCoverWithoutAddedText() || !coverInPlace.getHardTags().contains(ResourceTag.PRIMARY))
                && representativeImages.stream().anyMatch(r -> r.getHardTags().contains(ResourceTag.PRIMARY)))
        {
            return false;
        }
        return true;
    }

    /**
     * Returns whether the current cover points to a processed image whose cached
     * file no longer exists, so that the product is processed again (GOU-4071).
     * Only the cover is checked here, to keep one file lookup per product.
     *
     * @param data product to inspect
     * @return true when the cover resource has no cached file
     */
    private boolean isCoverFileMissing(Product data)
    {
        return coverResource(data).filter(this::isCacheFileMissing).isPresent();
    }

    /**
     * Finds the image used as cover.
     *
     * @param data product to inspect
     * @return the cover resource, empty without cover
     */
    private Optional<Resource> coverResource(Product data)
    {
        String cover = data.getCoverImagePath();
        if (StringUtils.isBlank(cover) || NO_IMAGE_PATH.equals(cover))
        {
            return Optional.empty();
        }
        return data.getResources().stream()
                .filter(r -> !r.isEvicted())
                .filter(r -> r.getResourceType() == ResourceType.IMAGE)
                .filter(r -> cover.equals(r.path()))
                .findFirst();
    }

    /**
     * Returns whether a processed resource lost its cached file, for instance
     * after a cache cleanup. Such a resource is fetched again: downloaded back,
     * or evicted when the download fails, so it can no longer be chosen as
     * cover (GOU-4071).
     *
     * @param resource resource to inspect
     * @return true when the resource is processed and its cached file is absent
     */
    private boolean isCacheFileMissing(Resource resource)
    {
        if (!resource.isProcessed())
        {
            return false;
        }
        if (StringUtils.isBlank(resource.getCacheKey()) || !resourceService.getCacheFile(resource).exists())
        {
            logger.warn("Cached file missing for processed resource, fetching it again: {}", safeLogUrl(resource.getUrl()));
            return true;
        }
        return false;
    }

    /**
     * Downloads and analyzes one resource, outside of the choice made by {@link #processProduct}.
     *
     * @param resource resource to fetch
     * @param vertical vertical configuration
     * @return enriched resource
     */
    public Resource fetchResource(Resource resource, VerticalConfig vertical)
    {
        if (readResource(resource, vertical, Map.of(), new HashMap<>()))
        {
            analyseImage(resource, vertical);
        }
        return resource;
    }

    /**
     * Reads one resource: downloads it when its file is not in the cache, then sets its size, MD5 and MIME type. An
     * image only gets its dimensions here, taken from an identical file when one is known; documents and videos are
     * processed in full. A resource in failure is evicted, before the choice.
     *
     * @param resource resource to read
     * @param vertical vertical configuration
     * @param knownAnalyses usable analyses by MD5, whose dimensions are reused
     * @param sizesByMd5 dimensions read during this pass, by MD5
     * @return true when the resource is an image waiting for its analysis
     */
    private boolean readResource(Resource resource, VerticalConfig vertical, Map<String, KnownAnalysis> knownAnalyses,
            Map<String, ImageInfo> sizesByMd5)
    {
        logger.info("Handling resource: {}", safeLogUrl(resource.getUrl()));

        resource.setProcessed(true);
        resource.setCacheKey(IdHelper.generateResourceId(resource.getUrl()));
        resource.setTimeStamp(System.currentTimeMillis());

        File target = resourceService.getCacheFile(resource);
        if (!target.exists())
        {
            downloadResource(resource, target);
            if (resource.isEvicted())
            {
                return false;
            }
        }
        else
        {
            logger.info("Resource found in file cache: {}", target);
        }

        resource.setFileSize(target.length());
        if (resource.getFileSize() == 0L)
        {
            logger.warn("Empty resource file: {}", safeLogUrl(resource.getUrl()));
            resource.setStatus(ResourceStatus.EMPTY_FILE);
            resource.setEvicted(true);
            return false;
        }

        if (!computeMd5(resource, target) || !detectMimeType(resource, target))
        {
            return false;
        }

        try
        {
            if (IMAGE_MIME_TYPES.contains(resource.getMimeType()))
            {
                if (target.length() <= config.getMaxImageSizeToProcessBytes())
                {
                    // A resource evicted before this pass and read again by override is not analysed
                    return readImage(resource, target, knownAnalyses, sizesByMd5) && !resource.isEvicted();
                }
                else
                {
                    logger.warn("Skipping image processing due to file size ({} bytes): {}", target.length(), safeLogUrl(resource.getUrl()));
                    resource.setStatus(ResourceStatus.SIZE_LIMIT_EXCEEDED);
                    resource.setEvicted(true);
                }
            }
            else if ("application/pdf".equals(resource.getMimeType()))
            {
                if (target.length() <= config.getMaxPdfSizeToProcessBytes())
                {
                    processPdf(resource, target);
                }
                else
                {
                    logger.warn("Skipping PDF processing due to file size ({} bytes): {}", target.length(), safeLogUrl(resource.getUrl()));
                    resource.setStatus(ResourceStatus.SIZE_LIMIT_EXCEEDED);
                    resource.setEvicted(true);
                }
            }
            else if (VIDEO_MIME_TYPES.contains(resource.getMimeType()))
            {
                processVideo(resource, target);
            }
            else
            {
                logger.warn("Unsupported resource type: {}: {}", resource.getMimeType(), safeLogUrl(resource.getUrl()));
                resource.setResourceType(ResourceType.UNKNOWN);
                resource.setStatus(ResourceStatus.UNSUPPORTED_MIME_TYPE);
                resource.setEvicted(true);
            }
            logger.debug("Fetching and analysis done: {}", safeLogUrl(resource.getUrl()));
        }
        catch (Exception e)
        {
            logger.warn("Resource integration failed ({}): {}", e.getClass().getSimpleName(), safeLogUrl(resource.getUrl()));
            resource.setEvicted(true);
        }

        return false;
    }

    /**
     * Adds or refreshes resources generated from configured URL templates.
     *
     * @param data product to update
     */
    private void addTemplateResources(Product data)
    {
        for (ResourceCompletionUrlTemplate template : config.getUrlTemplates())
        {
            Resource resource = processUrlTemplate(template, data.gtin());
            if (resource == null)
            {
                continue;
            }
            Resource existing = data.getResources().stream()
                    .filter(r -> resource.getUrl().equals(r.getUrl()))
                    .findFirst()
                    .orElse(null);
            if (existing == null)
            {
                data.getResources().add(resource);
            }
            else
            {
                existing.setDatasourceName(resource.getDatasourceName());
                existing.setHardTags(resource.getHardTags());
                existing.setLanguage(resource.getLanguage());
            }
        }
    }

    /**
     * Builds a resource from a configured URL template.
     *
     * @param template URL template
     * @param gtin product GTIN
     * @return resource, or null when the template URL is invalid
     */
    private Resource processUrlTemplate(ResourceCompletionUrlTemplate template, String gtin)
    {
        String url = buildTemplateUrl(template, gtin);
        if (StringUtils.isBlank(url))
        {
            logger.warn("Skipping blank resource URL template for GTIN {}", gtin);
            return null;
        }

        Resource resource = new Resource();
        resource.setUrl(url);
        resource.setDatasourceName(template.getDatasourceName());
        resource.getHardTags().addAll(template.getHardTags());
        resource.setLanguage(template.getLanguage());
        return resource;
    }

    /**
     * Lists the URLs of the configured templates for a product.
     *
     * @param data product
     * @return resolved URLs
     */
    private List<String> templateUrls(Product data)
    {
        return config.getUrlTemplates().stream()
                .map(tpl -> buildTemplateUrl(tpl, data.gtin()))
                .filter(StringUtils::isNotBlank)
                .toList();
    }

    /**
     * Replaces the GTIN placeholder in a URL template.
     *
     * @param template template definition
     * @param gtin product GTIN
     * @return resolved URL, or null when no URL is configured
     */
    private String buildTemplateUrl(ResourceCompletionUrlTemplate template, String gtin)
    {
        if (template == null || StringUtils.isBlank(template.getUrl()))
        {
            return null;
        }
        return template.getUrl().replace("{GTIN}", gtin);
    }

    /**
     * Generates a resource file name when missing, or always when configured to
     * force regeneration.
     *
     * @param resource resource to update
     * @param product product owning the resource
     */
    private void normalizeFileNameIfNeeded(Resource resource, Product product)
    {
        if (!config.isForceEraseFileName() && StringUtils.isNotBlank(resource.getFileName()))
        {
            return;
        }

        String name = buildResourceFileName(resource, product);
        if (StringUtils.isBlank(name))
        {
            name = product.gtin();
        }
        if (resource.getResourceType() == ResourceType.PDF && !resource.getHardTags().isEmpty())
        {
            String prefix = StringUtils.join(resource.getHardTags(), "-").toLowerCase();
            name = prefix + "-" + name;
        }
        resource.setFileName(IdHelper.normalizeFileName(name));
    }

    /**
     * Builds a stable, normalized base file name for a resource.
     *
     * @param resource resource to name
     * @param product product owning the resource
     * @return base file name before final normalization
     */
    private String buildResourceFileName(Resource resource, Product product)
    {
        if (!product.getOfferNames().isEmpty())
        {
            return product.getOfferNames().stream().sorted().findFirst().orElse(null);
        }
        if (StringUtils.isNotBlank(product.brand()) && StringUtils.isNotBlank(product.model()))
        {
            return product.brand() + "-" + product.model();
        }
        return basenameWithoutExtension(resource.getUrl());
    }

    /**
     * Extracts the final path segment from a URL and removes only its final
     * extension.
     *
     * @param url source URL
     * @return filename stem, or null when none can be extracted
     */
    private String basenameWithoutExtension(String url)
    {
        if (StringUtils.isBlank(url))
        {
            return null;
        }
        String path = url;
        try
        {
            path = URI.create(url).getPath();
        }
        catch (IllegalArgumentException e)
        {
            logger.debug("Cannot parse resource URL for filename: {}", safeLogUrl(url));
        }
        String name = StringUtils.substringAfterLast(path, "/");
        if (StringUtils.isBlank(name))
        {
            return null;
        }
        int extensionStart = name.lastIndexOf('.');
        return extensionStart > 0 ? name.substring(0, extensionStart) : name;
    }

    /**
     * Applies MD5 blacklist, MD5 duplicate and minimum image-size filters.
     *
     * @param data product resources to filter
     * @param vertical vertical resource rules
     * @param coverInPlace image used as cover before this completion, may be null
     * @return non-evicted resources
     */
    private List<Resource> filterRetainedResources(Product data, VerticalConfig vertical, Resource coverInPlace)
    {
        Set<String> md5s = new HashSet<>();
        ResourcesAggregationConfig resourcesConfig = vertical.getResourcesConfig();

        List<Resource> candidates = new ArrayList<>(data.getResources());
        if (imageCap.isReached(data))
        {
            // Of two identical files, keep the cover, else the one its source declares as the main one (GOU-5019)
            candidates.sort(Comparator.comparing((Resource resource) -> resource != coverInPlace)
                    .thenComparing(resource -> !SourceImageCap.isDeclaredPrimary(resource)));
        }
        for (Resource resource : candidates)
        {
            if (resource.isEvicted())
            {
                continue;
            }
            String md5 = resource.getMd5();
            if (StringUtils.isNotBlank(md5) && resourcesConfig.getMd5Exclusions().contains(md5))
            {
                logger.info("Excluded because of blacklisted MD5: {}", safeLogUrl(resource.getUrl()));
                resource.setStatus(ResourceStatus.MD5_EXCLUSION);
                resource.setEvicted(true);
                continue;
            }
            if (StringUtils.isNotBlank(md5) && !md5s.add(md5))
            {
                logger.info("Excluded because of duplicate MD5: {}", safeLogUrl(resource.getUrl()));
                resource.setStatus(ResourceStatus.MD5_DUPLICATE);
                resource.setEvicted(true);
                continue;
            }
            if (resource.getResourceType() == ResourceType.IMAGE
                    && safePixels(resource) < resourcesConfig.getMinPixelsEvictionSize())
            {
                logger.info("Excluded because image is too small: {}", safeLogUrl(resource.getUrl()));
                resource.setStatus(ResourceStatus.TOO_SMALL);
                resource.setEvicted(true);
            }
        }

        return data.getResources().stream()
                .filter(r -> !r.isEvicted())
                .toList();
    }

    /**
     * Chooses the cover: the one of the usual election, or the cover in place of a product with a full source, unless
     * {@code cover-without-added-text} is on and finds an image of the same view without added text (GOU-5540).
     *
     * @param data product to inspect
     * @param coverInPlace image used as cover before this completion, may be null
     * @param clusters image clusters sorted by priority, the largest image of each one first
     * @return the cover, null without image
     */
    private Resource chooseCover(Product data, Resource coverInPlace, List<List<Resource>> clusters)
    {
        List<Resource> representativeImages = clusters.stream()
                .filter(cluster -> !cluster.isEmpty())
                .map(List::getFirst)
                .toList();
        Resource elected = isCoverKept(data, coverInPlace, representativeImages)
                ? coverInPlace : electCover(representativeImages);
        if (elected == null || !config.isCoverWithoutAddedText())
        {
            return elected;
        }
        return coverWithoutAddedText(elected, coverInPlace, clusters).orElse(elected);
    }

    /**
     * Elects a cover among representative images, whatever the text they carry.
     *
     * @param representativeImages one image per image cluster
     * @return the elected image, null without image
     */
    private Resource electCover(List<Resource> representativeImages)
    {
        Resource cover = representativeImages.stream()
                .filter(r -> r.getHardTags().contains(ResourceTag.PRIMARY))
                .max(Comparator.comparingInt(this::safePixels))
                .orElse(null);

        if (cover == null)
        {
            cover = representativeImages.stream()
                    .filter(r -> r.getImageInfo() != null && r.getImageInfo().getConsistencyScore() != null)
                    .max(Comparator.comparingDouble(r -> r.getImageInfo().getConsistencyScore()))
                    .orElse(null);
        }
        if (cover == null && !representativeImages.isEmpty())
        {
            cover = representativeImages.getFirst();
        }
        return cover;
    }

    /**
     * Looks for a cover known to carry no added text (ADR 0029, section 7), at least 600 px on the short side, else
     * 300 px. Every retained image is a candidate, not only the largest of each cluster, under two conditions:
     * <ul>
     *   <li>it shows the same view as the elected image: same cluster, or as close to its centre as the grouping
     *       threshold requires. Otherwise an accessory or the back of the product could take the place of its front;</li>
     *   <li>it does not make the product lose the size Google CSS requires.</li>
     * </ul>
     * Inside a group, a {@code PRIMARY} image comes first, then the elected image, which keeps the usual cover when it
     * has no added text, then the cover in place, so that a replacement does not change from a batch to the next.
     *
     * @param elected image chosen without looking at the added text
     * @param coverInPlace image used as cover before this completion, may be null
     * @param clusters image clusters
     * @return the cover, empty when no image qualifies
     */
    private Optional<Resource> coverWithoutAddedText(Resource elected, Resource coverInPlace,
            List<List<Resource>> clusters)
    {
        List<Resource> sameCluster = clusters.stream().filter(cluster -> cluster.contains(elected)).findFirst()
                .orElseGet(() -> List.of(elected));
        double[] centre = centroid(sameCluster);
        boolean shoppingSize = shortSide(elected) >= SHOPPING_COVER_SIDE;
        return clusters.stream().flatMap(List::stream)
                .filter(r -> coverTier(r) < LAST_COVER_TIER)
                .filter(r -> !shoppingSize || shortSide(r) >= SHOPPING_COVER_SIDE)
                .filter(r -> sameCluster.contains(r)
                        || cosine(getEmbeddingSafe(r), centre) >= config.getEmbeddingSimilarityThreshold())
                .min(Comparator.comparingInt(this::coverTier)
                        .thenComparing(r -> !r.getHardTags().contains(ResourceTag.PRIMARY))
                        .thenComparing(r -> !r.equals(elected))
                        .thenComparing(r -> !isSameFile(r, coverInPlace))
                        .thenComparing(r -> !sameCluster.contains(r))
                        .thenComparing(r -> -cosine(getEmbeddingSafe(r), centre))
                        .thenComparing(r -> -safePixels(r))
                        .thenComparing(Resource::getUrl));
    }

    /**
     * Group of an image in the choice of the cover: 1 and 2 without added text, by size, 3 for any other image. An
     * image not analysed yet is never taken for an image without added text.
     */
    private int coverTier(Resource image)
    {
        if (image.getImageInfo() == null || !Boolean.FALSE.equals(image.getImageInfo().getAddedText()))
        {
            return LAST_COVER_TIER;
        }
        int side = shortSide(image);
        return side >= LARGE_COVER_SIDE ? 1 : side >= SMALL_COVER_SIDE ? 2 : LAST_COVER_TIER;
    }

    private static int shortSide(Resource image)
    {
        ImageInfo info = image.getImageInfo();
        return info == null || info.getWidth() == null || info.getHeight() == null ? 0
                : Math.min(info.getWidth(), info.getHeight());
    }

    /** The same URL, or a copy the feed added back under another URL. */
    private static boolean isSameFile(Resource image, Resource other)
    {
        return other != null && (image.equals(other)
                || StringUtils.isNotBlank(image.getMd5()) && image.getMd5().equals(other.getMd5()));
    }

    /**
     * Returns whether a stable product would get a cover of a better group (GOU-5540): the {@code image-text} backfill
     * writes the verdicts only, and nothing else would choose the cover again. Uses the groups already stored, and
     * ignores a mere change inside a group, so that a product is not processed at each batch.
     *
     * @param data product to inspect, whose images are all grouped
     * @return true when the cover must be chosen again
     */
    private boolean isBetterCoverKnown(Product data)
    {
        Resource cover = config.isCoverWithoutAddedText() ? coverResource(data).orElse(null) : null;
        if (cover == null || coverTier(cover) == 1)
        {
            return false;
        }
        Map<Integer, List<Resource>> clusters = data.getResources().stream()
                .filter(r -> !r.isEvicted() && r.getResourceType() == ResourceType.IMAGE && r.getImageInfo() != null)
                .sorted(Comparator.comparingInt(this::safePixels).reversed())
                .collect(Collectors.groupingBy(Resource::getGroup, TreeMap::new, Collectors.toList()));
        Resource chosen = chooseCover(data, cover, List.copyOf(clusters.values()));
        return chosen != null && coverTier(chosen) < coverTier(cover);
    }

    /**
     * Writes the path of the cover.
     *
     * @param data product to update
     * @param cover chosen image, null without image
     */
    private void setCoverImage(Product data, Resource cover)
    {
        if (cover == null)
        {
            logger.warn("No cover image found for product : {}", data.gtin());
            data.setCoverImagePath(NO_IMAGE_PATH);
            return;
        }
        if (config.isCoverWithoutAddedText() && StringUtils.isNotBlank(data.getCoverImagePath())
                && !cover.path().equals(data.getCoverImagePath()))
        {
            logger.info("{} - cover changed: {} -> {} (group {}, {})", data.gtin(), data.getCoverImagePath(),
                    cover.path(), coverTier(cover), cover.getImageInfo());
        }
        data.setCoverImagePath(cover.path());
    }

    /**
     * Downloads a resource into the local cache.
     *
     * @param resource remote resource
     * @param target target cache file
     */
    private void downloadResource(Resource resource, File target)
    {
        logger.info("Downloading resource to local file: {}", target);
        try
        {
            Request.Get(resource.getUrl())
                    .userAgent(config.getDownloadUserAgent())
                    .connectTimeout(config.getConnectTimeoutMs())
                    .socketTimeout(config.getSocketTimeoutMs())
                    .execute()
                    .saveContent(target);
        }
        catch (ClientProtocolException e)
        {
            logger.error("Cannot download ({}) : {}", e.getClass().getSimpleName(), safeLogUrl(resource.getUrl()));
            resource.setStatus(ResourceStatus.PROTOCOL_EXCEPTION);
            resource.setEvicted(true);
            deletePartialDownload(target);
        }
        catch (Exception e)
        {
            logger.error("Cannot download ({}) : {}", e.getClass().getSimpleName(), safeLogUrl(resource.getUrl()));
            resource.setStatus(ResourceStatus.IO_EXCEPTION);
            resource.setEvicted(true);
            deletePartialDownload(target);
        }
    }

    /**
     * Removes a partial cache file after a failed download.
     *
     * @param target target cache file
     */
    private void deletePartialDownload(File target)
    {
        if (target.exists() && !target.delete())
        {
            logger.warn("Could not delete partial resource download: {}", target);
        }
    }

    /**
     * Computes and stores a resource MD5 checksum.
     *
     * @param resource resource to update
     * @param target cached file
     * @return true when checksum computation succeeded
     */
    private boolean computeMd5(Resource resource, File target)
    {
        try (FileInputStream inputStream = new FileInputStream(target))
        {
            resource.setMd5(DigestUtils.md5Hex(inputStream));
            return true;
        }
        catch (Exception e)
        {
            logger.error("Cannot compute MD5 hash", e);
            resource.setStatus(ResourceStatus.MD5_CHECKSUM_FAIL);
            resource.setEvicted(true);
            return false;
        }
    }

    /**
     * Detects MIME type and extension using Tika.
     *
     * @param resource resource to update
     * @param target cached file
     * @return true when MIME detection succeeded
     */
    private boolean detectMimeType(Resource resource, File target)
    {
        try
        {
            resource.setMimeType(TIKA.detect(target));
            org.apache.tika.mime.MimeType mimeType = TIKA_CONFIG.getMimeRepository().forName(resource.getMimeType());
            String extension = mimeType.getExtension();
            resource.setExtension(StringUtils.removeStart(extension, "."));
            return true;
        }
        catch (Exception e)
        {
            logger.error("Cannot get mimetype ({}) : {}", e.getClass().getSimpleName(), safeLogUrl(resource.getUrl()));
            resource.setStatus(ResourceStatus.NO_MIME_TYPE);
            resource.setEvicted(true);
            return false;
        }
    }

    /**
     * Sets basic metadata for video resources.
     *
     * @param resource resource to update
     * @param target local video file
     */
    private void processVideo(Resource resource, File target)
    {
        resource.setResourceType(ResourceType.VIDEO);
    }

    /**
     * Extracts PDF metadata, first-page title candidate and document language.
     *
     * @param resource resource to update
     * @param target local PDF file
     */
    private void processPdf(Resource resource, File target)
    {
        resource.setResourceType(ResourceType.PDF);
        try (PDDocument document = Loader.loadPDF(target))
        {
            PdfInfo pdfInfo = new PdfInfo();
            extractPdfMetadata(document, pdfInfo);
            extractPdfTitle(document, pdfInfo);
            detectPdfLanguage(document, pdfInfo, resource);
            resource.setPdfInfo(pdfInfo);
        }
        catch (IOException e)
        {
            logger.error("Failed to parse PDF: {}", e.getMessage());
            resource.setStatus(ResourceStatus.PDF_PARSING_ERROR);
            resource.setEvicted(true);
        }
    }

    /**
     * Copies standard PDF metadata into the resource model.
     *
     * @param document parsed PDF document
     * @param pdfInfo target PDF metadata object
     */
    private void extractPdfMetadata(PDDocument document, PdfInfo pdfInfo)
    {
        PDDocumentInformation info = document.getDocumentInformation();
        pdfInfo.setMetadataTitle(info.getTitle());
        pdfInfo.setAuthor(info.getAuthor());
        pdfInfo.setSubject(info.getSubject());
        pdfInfo.setKeywords(info.getKeywords());
        pdfInfo.setCreationDate(info.getCreationDate() != null ? info.getCreationDate().getTimeInMillis() : null);
        pdfInfo.setModificationDate(info.getModificationDate() != null ? info.getModificationDate().getTimeInMillis() : null);
        pdfInfo.setProducer(info.getProducer());
        pdfInfo.setNumberOfPages(document.getNumberOfPages());
    }

    /**
     * Extracts a title candidate from the largest first-page text.
     *
     * @param document parsed PDF document
     * @param pdfInfo target PDF metadata object
     * @throws IOException when PDF text extraction fails
     */
    private void extractPdfTitle(PDDocument document, PdfInfo pdfInfo) throws IOException
    {
        MultiLineTitleStripper stripper = new MultiLineTitleStripper(
                config.getPdfTitleMaxLines(), config.getPdfTitleFontSizeTolerance());
        stripper.setSortByPosition(true);
        stripper.setStartPage(1);
        stripper.setEndPage(1);
        stripper.getText(document);
        pdfInfo.setExtractedTitle(stripper.getTitle());
    }

    /**
     * Detects PDF language from a bounded text sample.
     *
     * @param document parsed PDF document
     * @param pdfInfo target PDF metadata object
     * @param resource source resource for logging context
     */
    private void detectPdfLanguage(PDDocument document, PdfInfo pdfInfo, Resource resource)
    {
        try
        {
            String text = extractPdfText(document);
            if (StringUtils.isBlank(text))
            {
                return;
            }

            List<LanguageResult> results = pdfLanguageDetector().detectAll(text);
            if (results.isEmpty())
            {
                logger.warn("No language detected for PDF");
                return;
            }

            long distinctLanguages = results.stream()
                    .filter(result -> result.getRawScore() >= config.getPdfLanguageMinConfidence())
                    .map(LanguageResult::getLanguage)
                    .distinct()
                    .count();

            if (distinctLanguages > 1)
            {
                pdfInfo.setLanguage("Multilingue");
                pdfInfo.setLanguageConfidence(1.0);
            }
            else
            {
                LanguageResult primary = results.getFirst();
                pdfInfo.setLanguage(primary.getLanguage());
                pdfInfo.setLanguageConfidence(primary.getRawScore());
                logger.info("Language detected for PDF {}: {} (confidence: {})",
                        resource.getFileName(), primary.getLanguage(), primary.getRawScore());
            }
        }
        catch (Exception e)
        {
            logger.warn("Failed to detect document language: {}", e.getMessage());
        }
    }

    /**
     * Lazily loads and reuses PDF language detector models.
     *
     * @return language detector
     * @throws IOException when Tika cannot load language models
     */
    private LanguageDetector pdfLanguageDetector() throws IOException
    {
        LanguageDetector detector = pdfLanguageDetector;
        if (detector == null)
        {
            synchronized (this)
            {
                detector = pdfLanguageDetector;
                if (detector == null)
                {
                    detector = new OptimaizeLangDetector().loadModels();
                    pdfLanguageDetector = detector;
                }
            }
        }
        return detector;
    }

    /**
     * Extracts bounded text from a PDF for language detection.
     *
     * @param document parsed PDF document
     * @return text sample
     * @throws IOException when PDF text extraction fails
     */
    private String extractPdfText(PDDocument document) throws IOException
    {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(1);
        stripper.setEndPage(Math.min(document.getNumberOfPages(), config.getPdfLanguageMaxPages()));
        String text = stripper.getText(document);
        return text.length() > config.getPdfLanguageMaxChars()
                ? text.substring(0, config.getPdfLanguageMaxChars())
                : text;
    }

    /**
     * First-page stripper that keeps text rendered in the largest font.
     */
    private static class MultiLineTitleStripper extends PDFTextStripper
    {

        private final StringBuilder largestText = new StringBuilder();
        private final int maxLinesToRead;
        private final float fontSizeTolerance;
        private float largestFontSize = 0;
        private int currentLine = 0;

        MultiLineTitleStripper(int maxLinesToRead, float fontSizeTolerance) throws IOException
        {
            super();
            this.maxLinesToRead = maxLinesToRead;
            this.fontSizeTolerance = fontSizeTolerance;
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) throws IOException
        {
            if (currentLine >= maxLinesToRead || StringUtils.isBlank(text) || textPositions.isEmpty())
            {
                return;
            }
            currentLine++;

            float fontSize = 0;
            for (TextPosition position : textPositions)
            {
                fontSize += position.getFontSizeInPt();
            }
            fontSize /= textPositions.size();

            if (Math.abs(fontSize - largestFontSize) <= fontSizeTolerance)
            {
                largestText.append(text).append(' ');
            }
            else if (fontSize > largestFontSize)
            {
                largestFontSize = fontSize;
                largestText.setLength(0);
                largestText.append(text).append(' ');
            }
        }

        String getTitle()
        {
            return largestText.toString().trim();
        }
    }

    /**
     * Reads the type and the dimensions of an image, the only data the choice needs. The dimensions of an identical
     * file, already known or read during this pass, are reused.
     *
     * @param resource resource to update
     * @param src local image file
     * @param knownAnalyses usable analyses by MD5
     * @param sizesByMd5 dimensions read during this pass, by MD5
     * @return true when the image can be analysed, false when it is evicted
     */
    private boolean readImage(Resource resource, File src, Map<String, KnownAnalysis> knownAnalyses,
            Map<String, ImageInfo> sizesByMd5)
    {
        resource.setResourceType(ResourceType.IMAGE);
        KnownAnalysis known = knownAnalyses.get(resource.getMd5());
        ImageInfo sameFile = known != null ? known.imageInfo() : sizesByMd5.get(resource.getMd5());
        ImageInfo imageInfo;
        if (sameFile != null)
        {
            imageInfo = new ImageInfo();
            imageInfo.setWidth(sameFile.getWidth());
            imageInfo.setHeight(sameFile.getHeight());
        }
        else
        {
            imageInfo = imageService.buildImageInfo(src);
        }
        if (imageInfo == null || imageInfo.getHeight() == null || imageInfo.getWidth() == null)
        {
            logger.error("Cannot analyse image: {}", safeLogUrl(resource.getUrl()));
            resource.setStatus(ResourceStatus.CANNOT_ANALYSE);
            resource.setEvicted(true);
            return false;
        }
        sizesByMd5.putIfAbsent(resource.getMd5(), imageInfo);
        resource.setImageInfo(imageInfo);
        return true;
    }

    /**
     * Analyses an image whose dimensions are read: perceptive hash, presence of added text and optional embedding. A
     * failure leaves the image usable without the missing data, as before the split of GOU-5526.
     *
     * @param resource image to update, with its dimensions
     * @param vertical vertical of the product, may be null
     */
    private void analyseImage(Resource resource, VerticalConfig vertical)
    {
        imagesAnalysed.increment();
        File src = resourceService.getCacheFile(resource);
        ImageInfo imageInfo = resource.getImageInfo();
        File normalizedImage = null;
        try
        {
            Hash hash;
            synchronized (hasher)
            {
                hash = hasher.hash(src);
            }
            imageInfo.setpHashValue(hash.getHashValue().longValue());
            imageInfo.setpHashLength(hash.getBitResolution());
        }
        catch (Exception e)
        {
            try
            {
                normalizedImage = imageService.createJavaCompatiblePng(src);
                Hash normalizedHash;
                synchronized (hasher)
                {
                    normalizedHash = hasher.hash(normalizedImage);
                }
                imageInfo.setpHashValue(normalizedHash.getHashValue().longValue());
                imageInfo.setpHashLength(normalizedHash.getBitResolution());
                logger.debug("Computed perceptive hash from normalized image: {}", safeLogUrl(resource.getUrl()));
            }
            catch (Exception fallbackException)
            {
                logger.error("Cannot compute perceptive hash after normalization ({}) : {}",
                        fallbackException.getMessage(), safeLogUrl(resource.getUrl()));
                resource.setStatus(ResourceStatus.PERCEPTIV_HASH_FAIL);
            }
        }

        try
        {
            detectAddedText(resource, imageInfo, normalizedImage == null ? src : normalizedImage, vertical);
            if (embeddingService != null)
            {
                try
                {
                    imageInfo.setEmbedding(embeddingService.embed(
                            (normalizedImage == null ? src : normalizedImage).toPath()));
                }
                catch (Exception e)
                {
                    if (normalizedImage == null)
                    {
                        normalizedImage = imageService.createJavaCompatiblePng(src);
                        imageInfo.setEmbedding(embeddingService.embed(normalizedImage.toPath()));
                    }
                    else
                    {
                        throw e;
                    }
                }
            }
        }
        catch (Exception e)
        {
            logger.error("Cannot compute embedding after normalization ({}) : {}", e.getMessage(), safeLogUrl(resource.getUrl()));
            if (e.getMessage() != null && e.getMessage().contains("attention_mask"))
            {
                logger.warn("Configured vision model may not support image-only inference; check embedding.vision-model-url.");
            }
            else if (e.getMessage() != null && e.getMessage().contains("NDManager"))
            {
                logger.warn("NDManager lifecycle issue detected during image embedding.");
            }
        }
        finally
        {
            if (normalizedImage != null && normalizedImage.exists() && !normalizedImage.delete())
            {
                logger.debug("Could not delete normalized temporary image: {}", normalizedImage.getAbsolutePath());
            }
        }
    }

    /**
     * Tells whether the image carries text added around the product (GOU-4567). A failure leaves the image without
     * verdict and never changes its status: read by the Google CSS input and, when enabled, the choice of the cover.
     */
    private void detectAddedText(Resource resource, ImageInfo imageInfo, File image, VerticalConfig vertical)
    {
        try
        {
            imageInfo.setAddedText(addedTextDetector.detect(image, vertical == null ? null : vertical.getId()));
        }
        catch (Exception e)
        {
            logger.warn("Cannot look for added text ({}) : {}", e.getMessage(), safeLogUrl(resource.getUrl()));
        }
    }

    /**
     * Removes potentially signed query parameters from resource URLs before logging.
     *
     * @param url resource URL
     * @return query-redacted URL, or {@code null} when absent
     */
    private static String safeLogUrl(String url)
    {
        if (url == null)
        {
            return null;
        }
        int queryStart = url.indexOf('?');
        return queryStart < 0 ? url : url.substring(0, queryStart) + "?<redacted>";
    }

    /**
     * Groups image resources using embedding cosine similarity.
     *
     * @param images non-evicted image resources
     * @return sorted clusters
     */
    private List<List<Resource>> classifyWithEmbeddings(List<Resource> images)
    {
        logger.info("Starting image embedding-based clusterisation ({} images)", images.size());
        List<List<Resource>> clusters = new ArrayList<>();

        for (Resource resource : images)
        {
            float[] embedding = getEmbeddingSafe(resource);
            if (embedding == null)
            {
                // First image or images without embedding start their own clusters
                clusters.add(new ArrayList<>(List.of(resource)));
                continue;
            }

            int bestCluster = -1;
            double bestSimilarity = -1.0;
            for (int i = 0; i < clusters.size(); i++)
            {
                // Compare with the representative image (the first one) of each existing cluster
                float[] reference = getEmbeddingSafe(clusters.get(i).getFirst());
                if (reference == null || reference.length != embedding.length)
                {
                    continue;
                }
                double similarity = cosine(embedding, reference);
                if (similarity > bestSimilarity)
                {
                    bestSimilarity = similarity;
                    bestCluster = i;
                }
            }

            // Assign to the cluster with the highest cosine similarity, provided it exceeds the similarity threshold
            if (bestCluster == -1 || bestSimilarity < config.getEmbeddingSimilarityThreshold())
            {
                clusters.add(new ArrayList<>(List.of(resource)));
            }
            else
            {
                clusters.get(bestCluster).add(resource);
            }
        }

        // Sort images in each cluster by size (descending) so the largest image is representative
        clusters.forEach(cluster -> cluster.sort(Comparator.comparingInt(this::safePixels).reversed()));
        // Sort the clusters by size (descending) so the most popular image cluster comes first
        clusters.sort(Comparator.<List<Resource>>comparingInt(List::size).reversed());
        assignGroupsAndConsistency(clusters);
        return clusters;
    }

    /**
     * Assigns image group ids and consistency scores against the main cluster.
     *
     * @param clusters image clusters sorted by priority
     */
    private void assignGroupsAndConsistency(List<List<Resource>> clusters)
    {
        if (clusters.isEmpty())
        {
            return;
        }
        double[] mainCentroid = centroid(clusters.getFirst());
        for (int clusterId = 0; clusterId < clusters.size(); clusterId++)
        {
            for (Resource resource : clusters.get(clusterId))
            {
                resource.setGroup(clusterId);
                float[] embedding = getEmbeddingSafe(resource);
                if (embedding != null && embedding.length == mainCentroid.length && resource.getImageInfo() != null)
                {
                    resource.getImageInfo().setConsistencyScore(cosine(embedding, mainCentroid));
                }
            }
        }
    }

    /**
     * Returns a usable image embedding, if one is available.
     *
     * @param resource resource to inspect
     * @return embedding vector, or null
     */
    private float[] getEmbeddingSafe(Resource resource)
    {
        if (resource == null || resource.getImageInfo() == null)
        {
            return null;
        }
        float[] embedding = resource.getImageInfo().getEmbedding();
        return embedding == null || embedding.length == 0 ? null : embedding;
    }

    /**
     * Computes the mean embedding vector for a cluster.
     *
     * @param cluster resources in a cluster
     * @return centroid vector, or an empty vector when unavailable
     */
    private double[] centroid(List<Resource> cluster)
    {
        int dimension = cluster.stream()
                .map(this::getEmbeddingSafe)
                .filter(embedding -> embedding != null)
                .mapToInt(embedding -> embedding.length)
                .findFirst()
                .orElse(0);
        if (dimension == 0)
        {
            return new double[0];
        }

        double[] sum = new double[dimension];
        int count = 0;
        for (Resource resource : cluster)
        {
            float[] embedding = getEmbeddingSafe(resource);
            if (embedding == null || embedding.length != dimension)
            {
                continue;
            }
            for (int i = 0; i < dimension; i++)
            {
                sum[i] += embedding[i];
            }
            count++;
        }
        if (count == 0)
        {
            return new double[0];
        }
        for (int i = 0; i < dimension; i++)
        {
            sum[i] /= count;
        }
        return sum;
    }

    /**
     * Computes cosine similarity between a float vector and a double vector.
     *
     * @param a first vector
     * @param b second vector
     * @return cosine similarity, or zero for incompatible vectors
     */
    private double cosine(float[] a, double[] b)
    {
        if (a == null || b == null || a.length == 0 || a.length != b.length)
        {
            return 0.0;
        }
        double dot = 0.0;
        double na = 0.0;
        double nb = 0.0;
        for (int i = 0; i < a.length; i++)
        {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0.0 || nb == 0.0 ? 0.0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    /**
     * Computes cosine similarity between two float vectors.
     *
     * @param a first vector
     * @param b second vector
     * @return cosine similarity, or zero for incompatible vectors
     */
    private double cosine(float[] a, float[] b)
    {
        if (a == null || b == null || a.length == 0 || a.length != b.length)
        {
            return 0.0;
        }
        double dot = 0.0;
        double na = 0.0;
        double nb = 0.0;
        for (int i = 0; i < a.length; i++)
        {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0.0 || nb == 0.0 ? 0.0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    /**
     * Safely computes image pixel count.
     *
     * @param resource image resource
     * @return pixel count, or zero when metadata is missing
     */
    private int safePixels(Resource resource)
    {
        ImageInfo imageInfo = resource == null ? null : resource.getImageInfo();
        if (imageInfo == null || imageInfo.getHeight() == null || imageInfo.getWidth() == null)
        {
            return 0;
        }
        return imageInfo.getHeight() * imageInfo.getWidth();
    }

    /**
     * Returns whether vertical resources should be forcibly reprocessed.
     *
     * @param vertical vertical configuration
     * @return true when override is enabled
     */
    private boolean overrideResources(VerticalConfig vertical)
    {
        return Boolean.TRUE.equals(vertical.getResourcesConfig().getOverrideResources());
    }
}
