package org.open4goods.services.eprelservice.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.CollectionUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;
import org.springframework.web.client.RestClientException;

/**
 * Default {@link EprelApiClient} relying on {@link RestClient}.
 */
public class RestEprelApiClient implements EprelApiClient
{
    private static final Logger LOGGER = LoggerFactory.getLogger(RestEprelApiClient.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    /** Longest silence of the server, not the length of a download: a catalogue can be large. */
    private static final Duration READ_TIMEOUT = Duration.ofMinutes(5);

    private static final ParameterizedTypeReference<List<EprelProductGroup>> PRODUCT_GROUP_RESPONSE_TYPE =
            new ParameterizedTypeReference<>()
            {
            };

    private final RestClient restClient;
    private final EprelServiceProperties properties;

    /**
     * Creates the client with its own HTTP client and timeouts.
     *
     * @param properties EPREL configuration
     */
    public RestEprelApiClient(EprelServiceProperties properties)
    {
        this(defaultRestClient(), properties);
    }

    /**
     * Creates the client.
     *
     * @param restClient   HTTP client
     * @param properties   EPREL configuration
     */
    public RestEprelApiClient(RestClient restClient, EprelServiceProperties properties)
    {
        this.restClient = restClient;
        this.properties = properties;
    }

    /**
     * The request factory is set explicitly, otherwise {@link RestClient} picks one from the classpath: the read
     * timeout of this one applies to each read, not to the whole download.
     */
    private static RestClient defaultRestClient()
    {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    @Override
    public List<EprelProductGroup> fetchProductGroups()
    {
        try
        {
            String url = properties.getApiUrl() + "/product-groups";
            List<EprelProductGroup> response = restClient.get()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(PRODUCT_GROUP_RESPONSE_TYPE);
            if (CollectionUtils.isEmpty(response))
            {
                return List.of();
            }
            return List.copyOf(response);
        }
        catch (RestClientException e)
        {
            LOGGER.error("Unable to fetch EPREL product groups", e);
            return List.of();
        }
    }

    @Override
    public Path downloadCatalogueZip(String urlCode) throws IOException
    {
        Path tempFile = Files.createTempFile("eprel-catalogue-" + urlCode + "-", ".zip");
        try
        {
            String url = properties.getApiUrl() + "/exportProducts/" + urlCode;
            restClient.get().uri(url).header("x-api-key", properties.getApiKey()).exchange((request, response) ->
            {
                try
                {
                    verifySuccessful(response, urlCode);
                    try (InputStream body = response.getBody())
                    {
                        if (body == null)
                        {
                            throw new IOException("EPREL response body is empty");
                        }
                        Files.copy(body, tempFile, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                catch (IOException ioException)
                {
                    throw new UncheckedIOException(ioException);
                }
                return null;
            });
            return tempFile;
        }
        catch (RestClientException | UncheckedIOException e)
        {
            LOGGER.error("Unable to download EPREL catalogue for {}", urlCode, e);
            Files.deleteIfExists(tempFile);
            throw new IOException("Failed to download EPREL catalogue", e);
        }
    }

    private void verifySuccessful(ConvertibleClientHttpResponse response, String urlCode) throws IOException
    {
        if (response.getStatusCode().is2xxSuccessful())
        {
            return;
        }
        LOGGER.error("EPREL catalogue download for {} failed with status {}", urlCode, response.getStatusCode());
        if (response.getStatusCode().is4xxClientError())
        {
            List<String> remainingHeaders = response.getHeaders().get(HttpHeaders.RETRY_AFTER);
            if (!CollectionUtils.isEmpty(remainingHeaders))
            {
                LOGGER.warn("Retry-After headers received: {}", Arrays.toString(remainingHeaders.toArray()));
            }
        }
        if (response.getStatusCode().isError())
        {
            throw response.createException();
        }
        throw new IOException("Unexpected EPREL response status: " + response.getStatusCode());
    }
}
