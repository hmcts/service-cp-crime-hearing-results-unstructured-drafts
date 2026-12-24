package uk.gov.hmcts.cp.unstructureddrafts.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.PreconditionRequiredException;

/**
 * TS-101 and TS-102 (ADR-008): what an {@code If-Match} value means, and the form of an ETag.
 */
class EntityTagsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
        "'\"6\"'          | 6",
        "'6'              | 6",
        "'  \"6\"  '      | 6",
        "'\"0\"'          | 0",
        "'\"123456789\"'  | 123456789",
        "'123456789'      | 123456789"})
    void parseIfMatch_usableForm_should_returnVersion(final String raw, final int expected) {
        assertThat(EntityTags.parseIfMatch(raw)).isEqualTo(OptionalInt.of(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "W/\"6\"", "*", "\"6\", \"7\"", "abc", "\"6a\"", "\"\"", "\"1234567890\"", "1234567890", "-1", "\"6",
        "६"})
    void parseIfMatch_unusableForm_should_neverMatch(final String raw) {
        assertThat(EntityTags.parseIfMatch(raw)).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void parseIfMatch_blankValue_should_refuseAsPreconditionRequired(final String raw) {
        assertThatThrownBy(() -> EntityTags.parseIfMatch(raw)).isInstanceOf(PreconditionRequiredException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
        "0  | '\"0\"'",
        "1  | '\"1\"'",
        "42 | '\"42\"'"})
    void format_version_should_returnStrongQuotedTag(final int version, final String expected) {
        assertThat(EntityTags.format(version)).isEqualTo(expected).doesNotStartWith("W/");
    }

    @Test
    void format_thenParse_should_roundTrip() {
        assertThat(EntityTags.parseIfMatch(EntityTags.format(7))).isEqualTo(OptionalInt.of(7));
    }
}
