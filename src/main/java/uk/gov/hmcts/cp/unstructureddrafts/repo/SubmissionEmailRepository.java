package uk.gov.hmcts.cp.unstructureddrafts.repo;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmail;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmailId;

/**
 * The {@code submission_email} rows, read only in this service until submit ships.
 */
public interface SubmissionEmailRepository extends JpaRepository<SubmissionEmail, SubmissionEmailId> {
}
