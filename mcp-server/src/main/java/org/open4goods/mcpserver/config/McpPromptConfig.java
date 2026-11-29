package org.open4goods.mcpserver.config;

import java.util.List;

import org.open4goods.mcpserver.tool.NudgerPrompts;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncPromptSpecification;

/**
 * Registers the prompts of {@link NudgerPrompts} with the stateless server, which merges every list of prompt
 * specifications it finds: the {@code prompts} capability is announced with these prompts behind it.
 */
@Configuration
public class McpPromptConfig {

    /**
     * @param prompts the Nudger prompts
     * @return their specifications
     */
    @Bean
    public List<SyncPromptSpecification> nudgerPromptSpecs(NudgerPrompts prompts) {
        return prompts.specifications();
    }
}
