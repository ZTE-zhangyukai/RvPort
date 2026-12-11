package cn.rvport.backend.report.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportEnhancementValidatorTests {

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID id1 = UUID.randomUUID();
    private final UUID id2 = UUID.randomUUID();

    private JsonNode doc(String enhancementsJson) {
        try { return mapper.readTree(enhancementsJson); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    private Map<UUID, Set<String>> allowed(String... refs) {
        return Map.of(id1, Set.of(refs), id2, Set.of());
    }

    @Test
    void acceptsValidMixedVerdicts() {
        JsonNode doc = doc("""
            {"enhancements":[
              {"findingId":"%s","verdict":"ADJUST","confidence":0.85,"reason":"r","reasonEn":"e",
               "sourceRefs":["source:key:hash:1-1"],"adjustment":{"severity":"low","suggestion":"s","suggestionEn":"s"}},
              {"findingId":"%s","verdict":"KEEP","confidence":0.9,"reason":"成立","reasonEn":"holds","sourceRefs":[],"adjustment":null}
            ],"skipped":[]}
            """.formatted(id1, id2));
        List<ReportEnhancementSuggestion> out = new ReportEnhancementValidator()
                .validate(List.of(id1, id2), allowed("source:key:hash:1-1"), doc);
        assertThat(out).hasSize(2);
        assertThat(out.get(0).verdict()).isEqualTo(EnhancementVerdict.ADJUST);
    }

    @Test
    void rejectRemoveWithoutSourceRefs() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"REMOVE","confidence":0.8,
              "reason":"误报","reasonEn":"false positive","sourceRefs":[],"adjustment":null}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed("source:key:hash:1-1"), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectConfidenceOutOfRange() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"KEEP","confidence":1.5,
              "reason":"r","reasonEn":"e","sourceRefs":[],"adjustment":null}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed(), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectUnknownFindingId() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"KEEP","confidence":0.5,
              "reason":"r","reasonEn":"e","sourceRefs":[],"adjustment":null}],"skipped":[]}
            """.formatted(UUID.randomUUID()));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed(), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectMissingItemCoverage() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"KEEP","confidence":0.5,
              "reason":"r","reasonEn":"e","sourceRefs":[],"adjustment":null}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1, id2), allowed(), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptSkippedCoverageWithReason() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"KEEP","confidence":0.5,
              "reason":"r","reasonEn":"e","sourceRefs":[],"adjustment":null}],
             "skipped":[{"findingId":"%s","reason":"上下文预算不足"}]}
            """.formatted(id1, id2));
        List<ReportEnhancementSuggestion> out = new ReportEnhancementValidator()
                .validate(List.of(id1, id2), allowed(), doc);
        assertThat(out).hasSize(1); // skipped 不产建议
    }

    @Test
    void rejectKeepWithAdjustment() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"KEEP","confidence":0.5,
              "reason":"r","reasonEn":"e","sourceRefs":[],
              "adjustment":{"severity":"low"}}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed(), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectAdjustWithoutAnyMutableField() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"ADJUST","confidence":0.5,
              "reason":"r","reasonEn":"e","sourceRefs":["source:key:hash:1"],"adjustment":{}}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed("source:key:hash:1-1"), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectAdjustSuggestionWithoutEnglishPair() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"ADJUST","confidence":0.5,
              "reason":"r","reasonEn":"e","sourceRefs":["source:key:hash:1"],
              "adjustment":{"severity":"low","suggestion":"只有中文"}}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed("source:key:hash:1-1"), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectSourceRefOutsideAllowedSet() {
        JsonNode doc = doc("""
            {"enhancements":[{"findingId":"%s","verdict":"REMOVE","confidence":0.8,
              "reason":"r","reasonEn":"e","sourceRefs":["source:other:hash:1"],"adjustment":null}],"skipped":[]}
            """.formatted(id1));
        assertThatThrownBy(() -> new ReportEnhancementValidator().validate(List.of(id1), allowed("source:key:hash:1-1"), doc))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
