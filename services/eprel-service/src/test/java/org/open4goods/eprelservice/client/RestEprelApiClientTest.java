package org.open4goods.eprelservice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.open4goods.services.eprelservice.client.EprelProductGroup;
import org.open4goods.services.eprelservice.client.RestEprelApiClient;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

/**
 * Tests for {@link RestEprelApiClient}.
 */
class RestEprelApiClientTest
{
    private MockRestServiceServer server;
    private EprelServiceProperties properties;
    private RestEprelApiClient client;

    @BeforeEach
    void setUp()
    {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        properties = new EprelServiceProperties();
        properties.setApiKey("test-key");
        properties.setApiUrl("https://example.com/api");
        client = new RestEprelApiClient(builder.build(), properties);
    }

    @AfterEach
    void tearDown()
    {
        server.verify();
    }

    @Test
    @DisplayName("fetchProductGroups should retrieve and deserialize groups")
    void fetchProductGroupsShouldReturnEntries()
    {
        String response = "[{\"code\":\"A\",\"url_code\":\"group\",\"name\":\"Group\",\"regulation\":\"REG\"}]";
        server.expect(MockRestRequestMatchers.requestTo("https://example.com/api/product-groups"))
                .andExpect(MockRestRequestMatchers.method(HttpMethod.GET))
                .andRespond(MockRestResponseCreators.withSuccess(response, MediaType.APPLICATION_JSON));
        List<EprelProductGroup> groups = client.fetchProductGroups();
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).urlCode()).isEqualTo("group");
    }

    @Test
    @DisplayName("downloadCatalogueZip should download the ZIP file and store it locally")
    void downloadCatalogueZipShouldWriteFile() throws IOException
    {
        byte[] archive = createZipArchive();
        server.expect(MockRestRequestMatchers.requestTo("https://example.com/api/exportProducts/group"))
                .andExpect(MockRestRequestMatchers.method(HttpMethod.GET))
                .andExpect(MockRestRequestMatchers.header("x-api-key", "test-key"))
                .andRespond(MockRestResponseCreators.withSuccess(archive, MediaType.APPLICATION_OCTET_STREAM));
        Path path = client.downloadCatalogueZip("group");
        try
        {
            assertThat(Files.exists(path)).isTrue();
            assertThat(Files.size(path)).isEqualTo(archive.length);
        }
        finally
        {
            Files.deleteIfExists(path);
        }
    }

    @Test
    @DisplayName("downloadCatalogueZip should raise an exception when status is not successful")
    void downloadCatalogueZipShouldFailOnError()
    {
        server.expect(MockRestRequestMatchers.requestTo("https://example.com/api/exportProducts/group"))
                .andExpect(MockRestRequestMatchers.method(HttpMethod.GET))
                .andRespond(MockRestResponseCreators.withStatus(org.springframework.http.HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> client.downloadCatalogueZip("group")).isInstanceOf(IOException.class)
                .hasCauseInstanceOf(HttpClientErrorException.Unauthorized.class);
    }

    @Test
    @DisplayName("fetchProductGroups should return no group on an HTTP error or a timeout")
    void fetchProductGroupsShouldReturnNothingOnFailure()
    {
        server.expect(MockRestRequestMatchers.requestTo("https://example.com/api/product-groups"))
                .andRespond(MockRestResponseCreators.withServerError());
        server.expect(MockRestRequestMatchers.requestTo("https://example.com/api/product-groups"))
                .andRespond(MockRestResponseCreators.withException(new SocketTimeoutException("Read timed out")));
        assertThat(client.fetchProductGroups()).isEmpty();
        assertThat(client.fetchProductGroups()).isEmpty();
    }

    @Test
    @DisplayName("downloadCatalogueZip should raise an exception when the server goes silent during the transfer")
    void downloadCatalogueZipShouldFailOnTimeout() throws IOException
    {
        CountDownLatch released = new CountDownLatch(1);
        HttpServer silent = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        silent.createContext("/", exchange ->
        {
            try (exchange)
            {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write(new byte[10]);
                exchange.getResponseBody().flush();
                released.await(30, TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });
        silent.start();
        try
        {
            SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
            requestFactory.setReadTimeout(200);
            properties.setApiUrl("http://127.0.0.1:" + silent.getAddress().getPort());
            RestEprelApiClient impatient = new RestEprelApiClient(
                    RestClient.builder().requestFactory(requestFactory).build(), properties);
            assertThatThrownBy(() -> impatient.downloadCatalogueZip("group")).isInstanceOf(IOException.class)
                    .hasRootCauseInstanceOf(SocketTimeoutException.class);
        }
        finally
        {
            released.countDown();
            silent.stop(0);
        }
    }

    private byte[] createZipArchive() throws IOException
    {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zipOutputStream = new ZipOutputStream(baos))
        {
            zipOutputStream.putNextEntry(new ZipEntry("file.txt"));
            zipOutputStream.write("content".getBytes(StandardCharsets.UTF_8));
            zipOutputStream.closeEntry();
            zipOutputStream.finish();
            return baos.toByteArray();
        }
    }
}
