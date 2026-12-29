package uk.gov.hmcts.cp.unstructureddrafts.services.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ChangeType;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Priority;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;

class DraftContentMapperTest {

    private static final UUID CASE = UUID.randomUUID();
    private static final UUID DEFENDANT = UUID.randomUUID();
    private static final UUID OFFENCE = UUID.randomUUID();
    private static final UUID APPLICATION = UUID.randomUUID();

    private final DraftContentMapper mapper = new DraftContentMapperImpl();

    @Test
    void map_request_should_keepTheTreeAsSentAndDropUrnNameAndChangeFields() {
        final ResultOffence offence = ResultOffence.builder().offenceId(OFFENCE).number("1A").title("SYNTH-TITLE")
                .wording("SYNTH-WORDING").text("SYNTH-TEXT").changeType(ChangeType.values()[0])
                .previousText("SYNTH-PREVIOUS").build();
        final DraftContent draft = DraftContent.builder().announcedTime("9:5")
                .cases(List.of(ResultCase.builder().caseId(CASE).caseUrn("SYNTHURN").defendants(List.of(
                        ResultDefendant.builder().defendantId(DEFENDANT).name("SYNTH NAME").selected(true)
                                .offences(List.of(offence)).build())).build()))
                .applications(List.of(ResultApplication.builder().applicationId(APPLICATION).title("SYNTH-APP")
                        .subjectDefendantId(DEFENDANT).linkedCaseIds(List.of(CASE)).text("SYNTH-APP-TEXT")
                        .offences(List.of()).build()))
                .build();

        final ContentOffence stored = new ContentOffence(OFFENCE, "1A", "SYNTH-TITLE", "SYNTH-WORDING", "SYNTH-TEXT");
        assertThat(mapper.toContent(draft)).isEqualTo(new SubmissionContent(SubmissionContent.SCHEMA_VERSION, "9:5",
                List.of(new ContentCase(CASE, List.of(new ContentDefendant(DEFENDANT, true, List.of(stored))))),
                List.of(new ContentApplication(APPLICATION, "SYNTH-APP", DEFENDANT, List.of(CASE),
                        "SYNTH-APP-TEXT", List.of()))));
    }

    @Test
    void map_priority_should_mapByNameAndKeepNull() {
        assertThat(mapper.toPriority(Priority.URGENT)).isEqualTo(SubmissionPriority.URGENT);
        assertThat(mapper.toPriority(null)).isNull();
    }
}
