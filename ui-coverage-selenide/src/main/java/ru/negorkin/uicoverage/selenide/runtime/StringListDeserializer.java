package ru.negorkin.uicoverage.selenide.runtime;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * List of strings from a YAML/JSON array, or from a comma-separated string
 * ({@code -Dui-coverage.known-pages=/login,/orders/{id}}).
 */
class StringListDeserializer extends JsonDeserializer<List<String>> {

    @Override
    public List<String> deserialize(JsonParser p, DeserializationContext ctx) throws IOException {
        List<String> out = new ArrayList<>();
        if (p.currentToken() == JsonToken.VALUE_STRING) {
            for (String part : p.getText().split(",")) {
                if (!part.isBlank()) out.add(part.strip());
            }
            return out;
        }
        JsonNode node = p.readValueAsTree();
        if (node != null && node.isArray()) {
            node.forEach(n -> out.add(n.asText()));
        } else if (node != null && node.isObject()) {
            // indexed keys from .properties: {"0": "...", "1": "...", "10": "..."} — numeric order
            java.util.TreeMap<Integer, String> byIndex = new java.util.TreeMap<>();
            node.fields().forEachRemaining(e -> {
                try {
                    byIndex.put(Integer.parseInt(e.getKey()), e.getValue().asText());
                } catch (NumberFormatException ignored) {
                    // not an index — skip
                }
            });
            out.addAll(byIndex.values());
        }
        return out;
    }
}
