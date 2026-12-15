package com.apargo.services.template.common.constant;

/**
 * Names defined by Meta's Graph API (WhatsApp Business Management): path
 * segments, query parameters, headers and response fields. Meta owns these
 * spellings (snake_case); keeping them here means a Meta rename is a
 * one-line change and a typo cannot hide in a parser.
 *
 * <p>Base URL and API version are configuration
 * ({@code facebook-service.base-url}, {@code facebook-service.api-version}),
 * not constants.
 */
public final class MetaGraph {

    private MetaGraph() {
    }

    /** Path segments after {@code /{version}/{id}/}. */
    public static final class Paths {

        private Paths() {
        }

        /** {@code /{wabaId}/message_templates}: create, list, delete. */
        public static final String MESSAGE_TEMPLATES = "message_templates";

        /** {@code /{appId}/uploads}: start a resumable upload session. */
        public static final String UPLOADS = "uploads";

        /** {@code /{wabaId}/template_analytics}: sent, delivered, read, clicks and cost per template. */
        public static final String TEMPLATE_ANALYTICS = "template_analytics";
    }

    /** Query parameters. */
    public static final class Params {

        private Params() {
        }

        public static final String STATUS = "status";
        public static final String LANGUAGE = "language";
        public static final String CATEGORY = "category";
        public static final String NAME = "name";
        /** Meta template id; with {@link #NAME}, limits a delete to that one language. */
        public static final String HSM_ID = "hsm_id";
        public static final String LIMIT = "limit";
        public static final String AFTER = "after";
        public static final String FILE_NAME = "file_name";
        public static final String FILE_LENGTH = "file_length";
        public static final String FILE_TYPE = "file_type";
        public static final String ACCESS_TOKEN = "access_token";
    }

    /**
     * {@code template_analytics}: its parameters, and the fields of its answer
     * ({@code data[].data_points[]}).
     */
    public static final class TemplateAnalytics {

        private TemplateAnalytics() {
        }

        public static final String START = "start";
        public static final String END = "end";
        public static final String GRANULARITY = "granularity";
        public static final String GRANULARITY_DAILY = "DAILY";
        public static final String METRIC_TYPES = "metric_types";
        public static final String METRICS = "SENT,DELIVERED,READ,CLICKED,COST";
        public static final String TEMPLATE_IDS = "template_ids";
        /** With it, {@code start} and {@code end} must be {@code yyyy-MM-dd}. */
        public static final String USE_WABA_TIMEZONE = "use_waba_timezone";

        public static final String WABA_TIMEZONE = "waba_timezone";
        public static final String DATA_POINTS = "data_points";
        public static final String SENT = "sent";
        public static final String DELIVERED = "delivered";
        public static final String READ = "read";
        public static final String CLICKED = "clicked";
        public static final String COST = "cost";
        public static final String TYPE = "type";
        public static final String BUTTON_CONTENT = "button_content";
        public static final String COUNT = "count";
        public static final String VALUE = "value";

        public static final String CLICK_QUICK_REPLY = "quick_reply_button";
        public static final String CLICK_URL = "url_button";
        /** Different people who tapped the link that day. */
        public static final String CLICK_URL_UNIQUE = "unique_url_button";
        public static final String COST_AMOUNT_SPENT = "amount_spent";
    }

    /** Request headers specific to Meta. */
    public static final class Headers {

        private Headers() {
        }

        /** Byte offset for a resumable upload chunk. */
        public static final String FILE_OFFSET = "file_offset";

        /** {@code Authorization} scheme for the resumable upload endpoints. */
        public static final String OAUTH_SCHEME = "OAuth ";
    }

    /** Response body fields. */
    public static final class Fields {

        private Fields() {
        }

        public static final String ID = "id";
        public static final String NAME = "name";
        public static final String LANGUAGE = "language";
        public static final String STATUS = "status";
        public static final String CATEGORY = "category";
        public static final String DATA = "data";
        public static final String PAGING = "paging";
        public static final String NEXT = "next";
        public static final String CURSORS = "cursors";
        public static final String AFTER = "after";
        public static final String ERROR = "error";
        public static final String ERROR_USER_MSG = "error_user_msg";
        public static final String ERROR_USER_TITLE = "error_user_title";
        public static final String MESSAGE = "message";
    }

    /**
     * WhatsApp Business Account webhook: the template {@code field} values and
     * the keys of their {@code value} object.
     */
    public static final class Webhook {

        private Webhook() {
        }

        public static final String FIELD_STATUS_UPDATE = "message_template_status_update";
        public static final String FIELD_QUALITY_UPDATE = "message_template_quality_update";
        public static final String FIELD_CATEGORY_UPDATE = "template_category_update";

        public static final String MESSAGE_TEMPLATE_ID = "message_template_id";
        public static final String MESSAGE_TEMPLATE_NAME = "message_template_name";
        public static final String MESSAGE_TEMPLATE_LANGUAGE = "message_template_language";
        public static final String EVENT = "event";
        public static final String REASON = "reason";
        public static final String OTHER_INFO = "other_info";
        public static final String DESCRIPTION = "description";
        public static final String NEW_QUALITY_SCORE = "new_quality_score";
        public static final String NEW_CATEGORY = "new_category";

        /** {@code reason} when there is none. */
        public static final String REASON_NONE = "NONE";
        /** Back in service after a pause; recorded as APPROVED. */
        public static final String EVENT_REINSTATED = "REINSTATED";
        /** Deleted on Meta (e.g. in WhatsApp Manager). */
        public static final String EVENT_DELETED = "DELETED";
    }
}
