package org.example.ordertriage.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import org.example.ordertriage.model.NextAction;
import org.example.ordertriage.model.TriageCategory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

@Component
class ModelDecisionSchema {

    private final JsonMapper mapper;
    private final ObjectReader reader;
    private final Map<String, Object> schema;
    private final JsonSchemaValidator validator = McpJsonDefaults.getSchemaValidator();

    ModelDecisionSchema(JsonMapper mapper) {
        this.mapper = mapper;
        this.reader = mapper.readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        try (var input = new ClassPathResource("model-decision.schema.json").getInputStream()) {
            schema = mapper.readValue(input, new TypeReference<>() {});
        }
        catch (IOException error) {
            throw new UncheckedIOException("Cannot read the model decision schema.", error);
        }
        var validation = validator.validateSchema(schema);
        if (!validation.valid()) {
            throw new IllegalStateException("Invalid model decision schema: " + validation.errorMessage());
        }
    }

    Map<String, Object> schema() {
        return schema;
    }

    Optional<Decision> parse(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }

        try {
            JsonNode node = reader.readValue(text);
            if (node == null || !node.isObject() || !validator.validate(schema, node).valid()) {
                return Optional.empty();
            }
            return Optional.of(mapper.treeToValue(node, Decision.class));
        }
        catch (JacksonException invalidModelOutput) {
            return Optional.empty();
        }
    }

    record Decision(TriageCategory category, NextAction nextAction) {
    }
}
