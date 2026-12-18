package uk.gov.hmcts.cp.unstructureddrafts.controllers.accesscontrol;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The usersgroups permissions and groups the Drools rules under {@code src/main/resources/acl}
 * check, in the form {@code UserAndGroupProvider} compares with the logged-in user's permissions.
 */
public final class PermissionConstants {

    /** The usersgroups group of system (service-to-service) users. */
    public static final String SYSTEM_USERS = "System Users";

    private static final String OBJECT_STR = "object";
    private static final String ACTION_STR = "action";

    // The "Send results to admin (CPR)" permission, as loaded into usersgroups through SDP
    // (permission ID ffcda2c7-0924-4e1d-9ea9-4189e53321e8): its object and action.
    private static final String UDS_PERMISSION_OBJECT = "results to admin (CPR)";
    private static final String UDS_PERMISSION_ACTION = "Send";

    private static final String UDS_PERMISSION = permission(UDS_PERMISSION_OBJECT, UDS_PERMISSION_ACTION);

    private PermissionConstants() {
    }

    /**
     * The permissions any one of which admits the CPR operations (LLD section 4.9).
     *
     * @return the "Send results to admin (CPR)" permission as usersgroups JSON
     */
    public static String[] accessToUdsPermissions() {
        return new String[] {UDS_PERMISSION};
    }

    private static String permission(final String object, final String action) {
        final ObjectNode permission = JsonMapper.shared().createObjectNode();
        permission.put(OBJECT_STR, object);
        permission.put(ACTION_STR, action);
        return permission.toString();
    }
}
