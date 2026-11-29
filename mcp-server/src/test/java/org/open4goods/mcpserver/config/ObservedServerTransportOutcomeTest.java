package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.service.ToolOutcome;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.TextContent;

/**
 * The outcome of a tool call follows what the tool layer recorded: an error after the tool returned is the SDK
 * rejecting its result against the {@code outputSchema}, a server fault; an error before is the SDK refusing the
 * input.
 */
class ObservedServerTransportOutcomeTest {

    private static final JSONRPCResponse ANSWER = response(false);
    private static final JSONRPCResponse ERROR = response(true);

    @Test
    void anErrorAfterTheToolReturnedIsInternal() {
        assertThat(ObservedServerTransport.outcome(ERROR, null, true)).isEqualTo(ToolOutcome.INTERNAL_ERROR);
    }

    @Test
    void anErrorBeforeTheToolRanIsAnInputError() {
        assertThat(ObservedServerTransport.outcome(ERROR, null, false)).isEqualTo(ToolOutcome.INPUT_ERROR);
    }

    @Test
    void aRecordedFailureOrAnAnswerKeepTheirOutcome() {
        assertThat(ObservedServerTransport.outcome(ERROR, ToolOutcome.UNAVAILABLE, false))
                .isEqualTo(ToolOutcome.UNAVAILABLE);
        assertThat(ObservedServerTransport.outcome(ANSWER, null, true)).isEqualTo(ToolOutcome.OK);
        assertThat(ObservedServerTransport.outcome(null, null, false)).isEqualTo(ToolOutcome.INTERNAL_ERROR);
    }

    private static JSONRPCResponse response(boolean error) {
        return new JSONRPCResponse("2.0", 1, new CallToolResult(List.of(new TextContent("x")), error, null, null), null);
    }
}
