package uk.gov.hmcts.cp.unstructureddrafts.services.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Priority;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;

/**
 * The request's tree as stored content (generated, as CDKS's mappers). What the store does not keep
 * is dropped by having no target: {@code caseUrn} and {@code name} (from the hearing on every load,
 * ADR-006), {@code changeType} and {@code previousText} (submit's, not the request's).
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface DraftContentMapper {

    /**
     * The stored content, schema version {@value SubmissionContent#SCHEMA_VERSION}, the announced
     * time as sent.
     *
     * @param draft the request
     * @return the content
     */
    @Mapping(target = "schemaVersion", constant = "" + SubmissionContent.SCHEMA_VERSION)
    SubmissionContent toContent(DraftContent draft);

    /**
     * A case.
     *
     * @param resultCase the request's case
     * @return the stored case
     */
    ContentCase toCase(ResultCase resultCase);

    /**
     * A defendant.
     *
     * @param defendant the request's defendant
     * @return the stored defendant
     */
    ContentDefendant toDefendant(ResultDefendant defendant);

    /**
     * An offence.
     *
     * @param offence the request's offence
     * @return the stored offence
     */
    ContentOffence toOffence(ResultOffence offence);

    /**
     * An application.
     *
     * @param application the request's application
     * @return the stored application
     */
    ContentApplication toApplication(ResultApplication application);

    /**
     * Priority by name.
     *
     * @param priority the request's priority, or {@code null}
     * @return the stored priority
     */
    SubmissionPriority toPriority(Priority priority);
}
