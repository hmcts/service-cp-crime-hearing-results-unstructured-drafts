package uk.gov.hmcts.cp.unstructureddrafts.controllers;

import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.SendStatusApi;

/**
 * Serves the {@link SendStatusApi} operations of the API contract: send status (one hearing day, a court list).
 *
 * <p>Stub (CRA-475): no method is overridden yet, so every operation answers with the contract's
 * default 501 Not Implemented once the authorisation filter admits it.</p>
 */
@RestController
public class SendStatusController implements SendStatusApi {
}
