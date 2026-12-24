package uk.gov.hmcts.cp.unstructureddrafts.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse;

/**
 * The WireMock {@code hearing.get.hearing} answer {@code docker/wiremock/__files/hearing-magistrates.json}:
 * the structure and IDs of a real SIT answer, with names, addresses, URNs and wording replaced by
 * synthetic values. A Magistrates' hearing sitting on 2026-08-13 with three cases and two
 * applications; the breach application's cloned offence is also an offence of a case defendant.
 */
public final class HearingFixture {

    public static final Path BODY = Path.of("docker/wiremock/__files/hearing-magistrates.json");

    public static final UUID HEARING = UUID.fromString("7f1c2a4e-0000-4000-8000-000000000001");
    public static final LocalDate DAY = LocalDate.of(2026, 8, 13);
    public static final UUID COURT_CENTRE = UUID.fromString("1a359d44-6b52-3919-b052-065413e4a801");
    public static final UUID COURT_ROOM = UUID.fromString("c99ccd3e-3402-30d9-af14-21e6ca3a2c02");

    /** Case 1: one defendant whose ID differs from its master defendant ID (M1). */
    public static final UUID CASE_1 = UUID.fromString("5b1d502e-d2a0-4404-ab77-b52d9d751486");
    public static final UUID CASE_1_DEFENDANT = UUID.fromString("581ae3cb-6235-451c-95bf-973de5c6b924");
    public static final UUID CASE_1_OFFENCE = UUID.fromString("85477bf3-36c5-41ce-ac19-9e13b35ff2d2");

    /** Case 2: two defendants with three offences each. */
    public static final UUID CASE_2 = UUID.fromString("c45897e2-d2e6-4b1a-85c5-186ede53f178");
    public static final UUID CASE_2_DEFENDANT_A = UUID.fromString("1f4c4ab5-3e4d-424c-9a31-671239704968");
    public static final UUID CASE_2_DEFENDANT_A_OFFENCE = UUID.fromString("84dbc56f-1390-402f-9044-748f99602211");
    public static final UUID CASE_2_DEFENDANT_B = UUID.fromString("7c96d855-58f8-41dc-8942-5ecae87449c7");
    public static final UUID CASE_2_DEFENDANT_B_OFFENCE = UUID.fromString("764ed3d7-7a18-435f-89b6-52c504f629db");

    /** Case 3: one defendant, M1 itself. */
    public static final UUID CASE_3 = UUID.fromString("4d61006a-1977-400a-9170-300bf95dbdba");
    public static final UUID CASE_3_DEFENDANT = UUID.fromString("55dc03b2-d9a8-40a6-ae0e-da39bf37950a");
    public static final UUID CASE_3_OFFENCE = UUID.fromString("4fd92632-751c-4507-9640-7e4f76225861");

    /** M1: the master defendant of case 1's and case 3's defendants, subject of the breach. */
    public static final UUID MASTER_DEFENDANT_1 = CASE_3_DEFENDANT;

    /** Breach of a community order: subject M1, linked to cases 1 and 3, cloned offence = case 3's offence. */
    public static final UUID BREACH_APPLICATION = UUID.fromString("2976658f-fea2-4c0e-8de2-e8d174f36fca");
    /** Application within proceedings: subject case 2's defendant B, linked to case 2, no cloned offences. */
    public static final UUID OTHER_APPLICATION = UUID.fromString("c814ddcf-0ad2-4fc1-bb00-feba8e98b696");

    private HearingFixture() {
    }

    /**
     * The answer's body.
     *
     * @return the JSON
     */
    public static String json() {
        try {
            return Files.readString(BODY);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The answer, read as the client reads it.
     *
     * @return the response
     */
    public static HearingResponse response() {
        return JsonMapper.builder().build().readValue(json(), HearingResponse.class);
    }
}
