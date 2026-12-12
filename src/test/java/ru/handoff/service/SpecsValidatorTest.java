package ru.handoff.service;

import org.junit.jupiter.api.Test;
import ru.handoff.exception.BadRequestException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpecsValidatorTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void shouldNormalizeNullToEmptyMapAndPreserveValidNestedPayloadIncludingNullValues() {
        assertThat(SpecsValidator.validateAndNormalize(null, objectMapper)).isEmpty();
        assertThat(SpecsValidator.validateAndNormalize(Map.of(), objectMapper)).isEmpty();

        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("label", "equipment/epson/label.jpg");
        nested.put("optionalNote", null);

        Map<String, Object> input = new LinkedHashMap<>();
        input.put("lumens", 3600);
        input.put("ports", List.of("HDMI", "VGA"));
        input.put("extra", nested);
        input.put("nullableField", null);

        Map<String, Object> normalized = SpecsValidator.validateAndNormalize(input, objectMapper);
        assertThat(normalized).containsEntry("lumens", 3600);
        assertThat(normalized).containsEntry("nullableField", null);
        assertThat(normalized.get("ports")).isEqualTo(List.of("HDMI", "VGA"));
        assertThat(normalized.get("extra")).isEqualTo(nested);
    }

    @Test
    void shouldAllowDepth8AndRejectDepth9InMapsOrLists() {
        Map<String, Object> depth8 = buildNestedMap(8);
        assertThat(SpecsValidator.validateAndNormalize(depth8, objectMapper)).isNotNull();

        Map<String, Object> depth9 = buildNestedMap(9);
        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(depth9, objectMapper))
                .isInstanceOf(BadRequestException.class);

        Object nestedList = "leaf";
        for (int i = 0; i < 8; i++) {
            nestedList = List.of(nestedList);
        }
        Map<String, Object> listDepth9 = Map.of("matrix", nestedList);
        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(listDepth9, objectMapper))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shouldRejectBlankKeysOverlongKeysNullBytesNonFiniteNumbersAndOversizedJson() {
        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(Map.of("   ", "val"), objectMapper))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(Map.of("", "val"), objectMapper))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(
                Map.of("k".repeat(101), "val"), objectMapper))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(
                Map.of("bad\0key", "val"), objectMapper))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(
                Map.of("notes", "hello\0world"), objectMapper))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(
                Map.of("weight", Double.NaN), objectMapper))
                .isInstanceOf(BadRequestException.class);

        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(
                Map.of("notes", "x".repeat(33_000)), objectMapper))
                .isInstanceOf(BadRequestException.class);

        List<Object> badList = new ArrayList<>();
        badList.add(new Object());
        assertThatThrownBy(() -> SpecsValidator.validateAndNormalize(Map.of("bad", badList), objectMapper))
                .isInstanceOf(BadRequestException.class);
    }

    private static Map<String, Object> buildNestedMap(int levels) {
        Map<String, Object> current = new LinkedHashMap<>();
        current.put("leaf", "ok");
        for (int i = 1; i < levels; i++) {
            Map<String, Object> parent = new LinkedHashMap<>();
            parent.put("level" + i, current);
            current = parent;
        }
        return current;
    }
}
