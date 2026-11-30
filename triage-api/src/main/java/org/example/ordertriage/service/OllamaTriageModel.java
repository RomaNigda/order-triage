package org.example.ordertriage.service;

import java.util.List;
import java.util.Map;

import org.example.ordertriage.exception.DependencyUnavailableException;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

@Component
class OllamaTriageModel {

    private static final int MAX_TOKENS = 512;

    private final OllamaChatModel chatModel;

    OllamaTriageModel(OllamaChatModel chatModel) {
        this.chatModel = chatModel;
    }

    AssistantMessage chooseTool(List<Message> messages, List<ToolCallback> tools) {
        var options = chatModel.getOptions().mutate()
                .toolCallbacks(tools)
                .format(null)
                .disableThinking()
                .numPredict(MAX_TOKENS)
                .build();
        return reply(messages, options);
    }

    AssistantMessage decide(List<Message> messages, Map<String, Object> schema) {
        var options = chatModel.getOptions().mutate()
                .toolCallbacks(List.of())
                .format(schema)
                .disableThinking()
                .numPredict(MAX_TOKENS)
                .build();
        return reply(messages, options);
    }

    private AssistantMessage reply(List<Message> messages, OllamaChatOptions options) {
        ChatResponse response;
        try {
            // Direct ChatModel calls return tool proposals for the application to execute.
            response = chatModel.call(new Prompt(messages, options));
        }
        catch (RuntimeException error) {
            throw new DependencyUnavailableException(error);
        }

        var result = response == null ? null : response.getResult();
        return result == null ? null : result.getOutput();
    }
}
