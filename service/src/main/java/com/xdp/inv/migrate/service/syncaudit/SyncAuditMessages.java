package com.xdp.inv.migrate.service.syncaudit;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;

import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Giữ thông báo nghiệp vụ; lỗi JDBC/SQL/credential và stack trace chỉ đọc trong log server theo log_id. */
final class SyncAuditMessages {

    private static final Pattern MISSING_OBJECT = Pattern.compile(
            "(?:column|relation)\\s+([\\w\".]{1,160})\\s+does not exist", Pattern.CASE_INSENSITIVE);

    private static final Pattern TECHNICAL = Pattern.compile(
            "(?is)(SQLException|PSQLException|SQLSTATE|JdbcTemplate|SQLGrammar|bad SQL|"
                    + "\\b(select|insert|update|delete|alter|drop)\\s+.{0,80}\\b(from|into|set|table)\\b|"
                    + "\\bat [\\w.$]+\\([^)]*\\.java:\\d+\\)|password|authorization|bearer\\s|jdbc:|"
                    + "access[_-]?token|refresh[_-]?token|api[_-]?key|client[_-]?secret|^\\s*[\\[{])");
    private static final int MAX_ERROR_LENGTH = 4000;

    private SyncAuditMessages() {
    }

    static String safeError(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (TECHNICAL.matcher(value).find()) {
            return MessageContext.getMessage("sync_audit.error.technical");
        }
        return value.length() > MAX_ERROR_LENGTH ? value.substring(0, MAX_ERROR_LENGTH) + "…" : value;
    }

    static BusinessException readFailure(String target, RuntimeException cause) {
        String detail = "Vui lòng kiểm tra log của service tương ứng và cấu hình kết nối/quyền truy cập.";
        // Chỉ đưa SQLSTATE/tên đối tượng vào lỗi trả về; giữ SQL, payload và stack trace trong nguyên nhân.
        Throwable current = cause;
        for (int depth = 0; current != null && depth < 20; depth++, current = current.getCause()) {
            if (current instanceof SQLException sqlException) {
                String sqlState = String.valueOf(sqlException.getSQLState());
                Matcher missing = MISSING_OBJECT.matcher(String.valueOf(sqlException.getMessage()));
                detail = switch (sqlState) {
                    case "42703" -> "Thiếu cột " + (missing.find() ? missing.group(1) : "trong truy vấn")
                            + ". Vui lòng đối chiếu schema và migration đã triển khai.";
                    case "42P01" -> "Không tìm thấy bảng " + (missing.find() ? missing.group(1) : "cần đọc")
                            + ". Vui lòng kiểm tra schema và migration đã triển khai.";
                    case "42883" -> "Kiểu dữ liệu hoặc toán tử không tương thích. Vui lòng đối chiếu kiểu cột"
                            + " và phiên bản truy vấn đã triển khai.";
                    case "22P02" -> "Dữ liệu không đúng định dạng. Nếu lỗi ở inv_header, hãy kiểm tra cột data"
                            + " của nhóm mã GR: giá trị khác rỗng phải là JSON hợp lệ.";
                    case "42501" -> "Tài khoản kết nối chưa có quyền đọc bảng/schema cần thiết.";
                    default -> detail;
                };
                detail += " (SQLSTATE " + sqlState + ").";
                break;
            }
        }
        BusinessException exception = new BusinessException("Không thể tra soát đồng bộ khi đọc "
                + target + ". " + detail);
        exception.initCause(cause);
        return exception;
    }
}
