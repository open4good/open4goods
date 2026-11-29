package org.open4goods.mcpserver.config;

import org.open4goods.mcpserver.client.FrontApiMetricsInterceptor;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Builds the {@link RestClient} used to read front-api.
 */
@Configuration
public class FrontApiClientConfig {

    /** Header that grants the frontend role on front-api. */
    public static final String SHARED_TOKEN_HEADER = "X-Shared-Token";

    /**
     * @param builder    Boot-configured builder (JSON converters)
     * @param properties server settings
     * @param metrics    times each front-api call and counts it in the running tool call
     * @return a client bound to {@code mcp.front-api-url}, sending the shared token when set
     */
    @Bean
    public RestClient frontApiRestClient(RestClient.Builder builder, McpServerProperties properties,
            FrontApiMetricsInterceptor metrics) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeout());
        requestFactory.setReadTimeout(properties.getReadTimeout());
        RestClient.Builder configured = builder.baseUrl(properties.getFrontApiUrl()).requestFactory(requestFactory)
                .requestInterceptor(metrics);
        if (StringUtils.hasText(properties.getSharedToken())) {
            configured.defaultHeader(SHARED_TOKEN_HEADER, properties.getSharedToken());
        }
        return configured.build();
    }
}
