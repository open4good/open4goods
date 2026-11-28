package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;

/**
 * Settings checks of the internal listener, before Tomcat starts.
 */
class InternalListenerConfigTest {

    private final InternalListenerConfig config = new InternalListenerConfig();

    @Test
    void addsOneConnectorOnTheConfiguredAddressAndPort() {
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(8090);

        config.internalListenerCustomizer(properties("127.0.0.1", 8095)).customize(factory);

        assertThat(factory.getAdditionalConnectors()).singleElement().satisfies(connector -> {
            assertThat(connector.getPort()).isEqualTo(8095);
            assertThat(String.valueOf(connector.getProperty("address"))).contains("127.0.0.1");
        });
    }

    @Test
    void rejectsARandomPortThePublicPortAndAHostName() {
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(8090);

        assertThatThrownBy(() -> config.internalListenerCustomizer(properties("127.0.0.1", 0)).customize(factory))
                .hasMessageContaining("fixed port");
        assertThatThrownBy(() -> config.internalListenerCustomizer(properties("127.0.0.1", 8090)).customize(factory))
                .hasMessageContaining("differ from server.port");
        assertThatThrownBy(() -> config.internalListenerCustomizer(properties("runner.local", 8095)))
                .hasMessageContaining("IP address literal");
    }

    private static McpServerProperties properties(String address, int port) {
        McpServerProperties properties = new McpServerProperties();
        properties.getInternalListener().setEnabled(true);
        properties.getInternalListener().setAddress(address);
        properties.getInternalListener().setPort(port);
        return properties;
    }
}
