package com.localinvoice.extraction;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns a record into the JSON schema that Ollama enforces, and the answer back into the record.
 *
 * <p>Ollama writes fields in alphabetical order. A prefix (a_, b_, ...) restores the record's order,
 * so the model fills a row from left to right. That made line items far more accurate.
 */
final class AnswerFormat {

    private static final JsonMapper JSON = new JsonMapper();

    private AnswerFormat() {
    }

    /** Every field is a required string, or a list of records that follow the same rule. */
    static Map<String, Object> schemaOf(Class<?> recordType) {
        Map<String, Object> properties = new LinkedHashMap<>();
        char prefix = 'a';
        for (RecordComponent component : recordType.getRecordComponents()) {
            Map<String, Object> fieldSchema;
            if (component.getType() == String.class) {
                fieldSchema = Map.of("type", "string");
            } else {
                ParameterizedType listType = (ParameterizedType) component.getGenericType();
                Class<?> itemType = (Class<?>) listType.getActualTypeArguments()[0];
                fieldSchema = Map.of("type", "array", "items", schemaOf(itemType));
            }
            properties.put(prefix + "_" + component.getName(), fieldSchema);
            prefix++;
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", new ArrayList<>(properties.keySet()));
        return schema;
    }

    /** Throws a JacksonException when the answer is not valid JSON. */
    static JsonNode parse(String answer) {
        return withoutPrefixes(JSON.readTree(answer));
    }

    static <T> T toRecord(JsonNode answer, Class<T> recordType) {
        return JSON.treeToValue(answer, recordType);
    }

    private static JsonNode withoutPrefixes(JsonNode node) {
        if (node.isObject()) {
            ObjectNode result = JSON.createObjectNode();
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                result.set(field.getKey().replaceFirst("^[a-z]_", ""), withoutPrefixes(field.getValue()));
            }
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = JSON.createArrayNode();
            List<JsonNode> items = List.copyOf(node.values());
            for (JsonNode item : items) {
                result.add(withoutPrefixes(item));
            }
            return result;
        }
        return node;
    }
}
