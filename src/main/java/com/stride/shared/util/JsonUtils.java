package com.stride.shared.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.util.Optional;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/**
 * JSON helpers backed by a shared mapper with Java-time support. Mapping failures are logged
 * and return an empty optional; serialization failures return {@code {}}.
 */
@Slf4j
@UtilityClass
public class JsonUtils {

    private final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /**
     * Deserializes JSON; null, blank, literal {@code null}, trimmed {@code {}} and invalid
     * input return empty. Mapping failures are logged.
     */
    public <T> Optional<T> fromJson(String json, Class<T> dtoClass) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }

        try {
            if (json.trim().equals("{}")) {
                return Optional.empty();
            }
            return Optional.ofNullable(OBJECT_MAPPER.readValue(json, dtoClass));
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.error("[JSON][fromJson] failed: targetType={}, payloadLength={}",
                    dtoClass.getSimpleName(),
                    json.length(),
                    e);
            return Optional.empty();
        }
    }

    /**
     * Converts an object to the target type; a null result or mapping failure returns empty.
     */
    public <T> Optional<T> convertValue(Object source, Class<T> dtoClass) {
        try {
            return Optional.ofNullable(OBJECT_MAPPER.convertValue(source, dtoClass));
        } catch (IllegalArgumentException e) {
            log.error("[JSON][convertValue] failed: sourceType={}, targetType={}",
                    source != null ? source.getClass().getSimpleName() : "null",
                    dtoClass.getSimpleName(),
                    e);
            return Optional.empty();
        }
    }

    /**
     * Serializes an object, returning {@code {}} on a logged serialization failure.
     */
    public String toJson(Object object) {
        try {
            return OBJECT_MAPPER.writeValueAsString(object);
        } catch (JsonProcessingException e) {
            log.error("[JSON][toJson] failed: sourceType={}",
                    object != null ? object.getClass().getSimpleName() : "null",
                    e);
            return "{}";
        }
    }

    /**
     * Maps a JSON node to the target type; a null result or mapping failure returns empty.
     */
    public <T> Optional<T> treeToValue(JsonNode jsonNode, Class<T> dtoClass) {
        try {
            return Optional.ofNullable(OBJECT_MAPPER.treeToValue(jsonNode, dtoClass));
        } catch (JsonProcessingException e) {
            log.error("[JSON][treeToValue] failed: targetType={}, nodeType={}",
                    dtoClass.getSimpleName(),
                    jsonNode != null ? jsonNode.getNodeType() : null,
                    e);
            return Optional.empty();
        }
    }

    /**
     * Converts an object to a JSON tree; mapping failures return empty.
     * Java null is represented by Jackson's null node.
     */
    public Optional<JsonNode> valueToTree(Object object) {
        try {
            return Optional.ofNullable(OBJECT_MAPPER.valueToTree(object));
        } catch (IllegalArgumentException e) {
            log.error("[JSON][valueToTree] failed: sourceType={}",
                    object != null ? object.getClass().getSimpleName() : "null",
                    e);
            return Optional.empty();
        }
    }
}
