package org.example.ordertriage.service;

import java.util.List;
import java.util.Map;

import org.example.ordertriage.exception.DependencyUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.tool.ToolCallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OllamaTriageModelTests {

    private final OllamaChatModel chatModel = mock(OllamaChatModel.class);
    private final OllamaTriageModel model = new OllamaTriageModel(chatModel);

    @BeforeEach
    void configureModelOptions() {
        when(chatModel.getOptions()).thenReturn(OllamaChatOptions.builder().model("qwen3:4b").temperature(0d).build());
    }

    @Test
    void exposesToolDefinitionsAndReturnsProposalWithoutRunningIt() {
        var tool = mock(ToolCallback.class);
        var proposal = new AssistantMessage.ToolCall("1", "function", "get_order", "{\"orderId\":\"1042\"}");
        var response = AssistantMessage.builder().toolCalls(List.of(proposal)).build();
        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(response))));

        assertThat(model.chooseTool(List.of(new UserMessage("Замовлення #1042")), List.of(tool)).getToolCalls())
                .containsExactly(proposal);
        var options = captureOptions();
        assertThat(options.getToolCallbacks()).containsExactly(tool);
        assertThat(options.getModel()).isEqualTo("qwen3:4b");
        assertThat(options.getTemperature()).isZero();
        verifyNoInteractions(tool);
    }

    @Test
    void requestsStructuredDecisionWithoutTools() {
        Map<String, Object> schema = Map.of("type", "object");
        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(
                List.of(new Generation(AssistantMessage.builder().content("{}").build()))));

        assertThat(model.decide(List.of(), schema).getText()).isEqualTo("{}");
        var options = captureOptions();
        assertThat(options.getFormat()).isEqualTo(schema);
        assertThat(options.getToolCallbacks()).isEmpty();
        assertThat(options.getModel()).isEqualTo("qwen3:4b");
    }

    @Test
    void mapsProviderFailureToDependencyUnavailable() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("Ollama unavailable"));

        assertThatThrownBy(() -> model.chooseTool(List.of(), List.of()))
                .isInstanceOf(DependencyUnavailableException.class);
    }

    private OllamaChatOptions captureOptions() {
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        return (OllamaChatOptions) captor.getValue().getOptions();
    }
}
