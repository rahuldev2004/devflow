package com.devflow.entity.converter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.List;

/**
 * Stores a {@code List<String>} as a JSON array in a plain {@code TEXT} column.
 *
 * <p>PostgreSQL has {@code jsonb} and H2 does not, and the project has to run
 * on both (H2 for the zero-setup dev profile, PostgreSQL in production). A
 * portable {@code TEXT} column plus this converter keeps one schema for both
 * rather than two dialect-specific mappings.
 *
 * <p>Hibernate instantiates converters itself, so this class cannot rely on
 * injection - hence the static mapper, which is thread-safe once configured.
 */
@Converter
public class StringListConverter implements AttributeConverter<List<String>, String> {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> LIST_OF_STRING = new TypeReference<>() {
    };

    @Override
    public String convertToDatabaseColumn(List<String> attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(attribute);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialise list to JSON", e);
        }
    }

    @Override
    public List<String> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return List.of();
        }
        try {
            return MAPPER.readValue(dbData, LIST_OF_STRING);
        } catch (Exception e) {
            // A single malformed row must not break the whole query. The value
            // is presentational (AI bullet points), so degrading to empty is
            // better than a 500.
            return List.of();
        }
    }
}
