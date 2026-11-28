package org.open4goods.agentrunner;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of the agent runner (ADR 0023).
 *
 * <p>The runner only executes agent CLI runs and returns their output. It holds provider
 * credentials and no Nudger secret.</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AgentRunnerApplication {

    /**
     * Starts the application.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(AgentRunnerApplication.class, args);
    }
}
