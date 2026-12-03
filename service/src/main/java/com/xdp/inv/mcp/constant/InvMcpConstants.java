package com.xdp.inv.mcp.constant;

import java.time.Duration;

/**
 * Quy ước dùng chung của lớp tích hợp MCP Kho.
 *
 * <p>Chỉ chứa khóa cấu hình, message key, giới hạn và mẫu log. Giá trị ứng dụng,
 * URL, token và định danh đăng ký được lấy từ application YAML/environment.</p>
 */
public final class InvMcpConstants {

    /**
     * Múi giờ của các báo cáo Kho hiện hữu; không tự đổi quy tắc ngày của báo cáo tại lớp MCP.
     */
    public static final String BUSINESS_TIME_ZONE = "Asia/Ho_Chi_Minh";
    public static final String COMPANY_CLAIM = "cid";
    public static final String SITE_AGGREGATE_POLICY = "SITE_ADMIN_OR_MEMBER_READ_GROUP";
    public static final String TRUE = "true";
    public static final String UNFILTERED_TEXT = "#";

    private InvMcpConstants() {
    }

    /**
     * Tên property của hệ thống; executor nhận giá trị application từ Spring thay vì tự đặt tên app.
     */
    public static final class Properties {
        public static final String APPLICATION_NAME = "spring.application.name";
        public static final String APPLICATION_NAME_VALUE = "${spring.application.name}";
        public static final String SERVER_PREFIX = "spring.ai.mcp.server";
        public static final String ENABLED = "enabled";
        public static final String REGISTRY_ENABLED = "mcpcenter.registry.enabled";
        public static final String REGISTRATION_TOKEN = "mcpcenter.registry.token";
        public static final String SKILLS_ENABLED = "mcpcenter.skills.enabled";
        public static final String CREDENTIAL_PROPERTY_SOURCE = "mcpCredentialAvailability";
        public static final String UPSTREAM_KEY_REQUIRED = "mcpcenter.security.require-upstream-key";
        public static final String USER_ASSERTION_ENABLED = "mcpcenter.security.user-assertion.enabled";
        public static final String SERVER_ENDPOINT = "spring.ai.mcp.server.streamable-http.mcp-endpoint";
        public static final String PROTECTED_PATH = "mcpcenter.expose.mcp-path";

        private Properties() {
        }
    }

    /**
     * Hàng rào truy vấn chat; không thay đổi giới hạn hoặc sentinel của API nghiệp vụ cũ.
     */
    public static final class Limits {
        public static final int DEFAULT_PAGE = 0;
        public static final int DEFAULT_SIZE = 20;
        public static final int MAX_PAGE = 10000;
        public static final int MAX_SIZE = 50;
        public static final int MAX_CODES = 20;
        public static final int MAX_TEXT_LENGTH = 160;
        public static final int CANDIDATE_LIMIT = 50;
        public static final int ANCHOR_PREFIX_LENGTH = 4;
        public static final int MIN_ANCHOR_LENGTH = 3;
        public static final Duration MAX_HISTORY_PERIOD = Duration.ofDays(366);

        private Limits() {
        }
    }

    /**
     * Nội dung dịch nằm trong các bundle message.properties, message_vi.properties và message_lo.properties.
     */
    public static final class Messages {
        public static final String INVALID = "mcp.query.invalid";
        public static final String DENIED = "mcp.query.denied";
        public static final String NO_MATCH = "mcp.query.no_match";
        public static final String BUSINESS_ERROR = "mcp.query.business_error";
        public static final String UNAVAILABLE = "mcp.query.unavailable";
        public static final String TRY_ANOTHER_KEYWORD = "mcp.search.try_another_keyword";
        public static final String CONFIRM_CANDIDATE = "mcp.search.confirm_candidate";

        private Messages() {
        }
    }

    /**
     * Quy tắc chuẩn hóa trong RAM, không ghép các mẫu này vào câu query.
     */
    public static final class SearchPatterns {
        public static final String WHITESPACE = "\\s+";
        public static final String COMBINING_MARKS = "\\p{M}+";
        public static final String UNBOUNDED_TEXT = ".*[#%\\\\].*";

        private SearchPatterns() {
        }
    }

    /**
     * Lỗi cấu hình dành cho người vận hành, không chứa giá trị URL/token hoặc dữ liệu khách hàng.
     */
    public static final class ConfigErrors {
        public static final String REQUIRED_PROPERTY = "MCP requires %s=true";
        public static final String ENDPOINT_MISMATCH = "MCP endpoint must match mcpcenter.expose.mcp-path";

        private ConfigErrors() {
        }
    }

    /**
     * Mẫu log không nhận payload hoặc nội dung exception có thể chứa thông tin nhạy cảm.
     */
    public static final class Logs {
        public static final String MISSING_REGISTRATION_TOKEN =
                "MCP disabled: registration token is not configured; business application startup continues.";
        public static final String BUSINESS_REJECTED = "MCP query rejected by business service, code={}";
        public static final String QUERY_FAILED = "MCP query failed, type={}, stack={}";

        private Logs() {
        }
    }
}
