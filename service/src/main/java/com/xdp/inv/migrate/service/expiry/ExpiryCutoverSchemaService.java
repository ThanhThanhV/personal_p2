package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaIssue;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaResponse;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.Column;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.Index;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.Metadata;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.Table;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.CURSOR_INDEX;
import static com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.HISTORY;
import static com.xdp.inv.migrate.service.expiry.ExpiryCutoverSchemaRepository.HISTORY_INDEX;

/**
 * Kiểm tra schema trước mọi truy vấn dữ liệu cutover và bổ sung phần HSD còn thiếu.
 * Schema dùng chung tenant nên DDL có transaction/khóa riêng, không chạy cùng batch.
 * Không tự đổi kiểu cột, xóa ràng buộc ngày hoặc dựng lại bảng nghiệp vụ bị thiếu.
 */
@Service
@RequiredArgsConstructor
public class ExpiryCutoverSchemaService {

    private static final List<String> CORE_TABLES = List.of("item", "inv_header", "inv_transaction",
            "lot_master", "lot_catalog");
    private static final Map<String, String> CORE_COLUMNS = Map.of(
            "item", "id:int8 company_id:int8",
            "inv_header", "id:int8 company_id:int8 transaction:text status:int4 ref_type:text trans_date:date",
            "inv_transaction", "id:int8 company_id:int8 inv_header_id:int8 item_id:int8 data:jsontext",
            "lot_master", "id:int8 expired_date:date",
            "lot_catalog", "id:int8");
    private static final Map<String, String> EXPIRY_COLUMNS = Map.of(
            "item", "expiry_managed:bool expiry_calculation_method:varchar expiry_days:int4 expiry_policy_version:int8",
            "inv_transaction", "manufactured_at:timestamptz expired_at:timestamptz",
            "lot_master", "manufactured_at:timestamptz",
            "lot_catalog", "manufactured_at:timestamptz expired_at:timestamptz",
            "lot_master_migrate", "manufactured_at:timestamptz",
            HISTORY, "id:int8 company_id:int8 item_id:int8 policy_version:int8 expiry_managed:bool "
                    + "expiry_calculation_method:varchar expiry_days:int4 source:varchar reason:text create_by:text "
                    + "create_date:timestamptz update_by:text modified_date:timestamptz status:int4 version:int8");

    private final ExpiryCutoverSchemaRepository repository;

    @Transactional(timeout = 60, rollbackFor = Exception.class)
    public ExpiryCutoverSchemaResponse prepare(RequestContext context, ExpiryCutoverSchemaRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || (Boolean.FALSE.equals(request.getCheck()) && !Boolean.TRUE.equals(request.getWritesPausedConfirmed()))) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        boolean check = !Boolean.FALSE.equals(request.getCheck());
        if (!check && !repository.acquire(true)) {
            throw new BusinessException(ValidationCode.lot_master_expiry_migration_busy);
        }
        List<ExpiryCutoverSchemaIssue> before = inspect();
        if (check || before.isEmpty() || before.stream().anyMatch(issue -> !issue.repairable())) {
            return response(check, false, List.of(), before);
        }
        repository.prepare();
        List<ExpiryCutoverSchemaIssue> after = inspect();
        if (!after.isEmpty()) {
            // DDL chưa đáp ứng invariant thì rollback, không trả thành công một phần.
            throw new BusinessException(ValidationCode.lot_master_expiry_migration_schema_changed);
        }
        List<String> actions = before.stream()
                .map(issue -> issue.action() + ":" + issue.table() + "." + issue.object()).toList();
        return response(false, true, actions, after);
    }

    /** Check chỉ đọc catalog theo tập; không truy vấn bảng chưa đủ cột, không DDL/DML. */
    @Transactional(readOnly = true, timeout = 60)
    public List<ExpiryCutoverSchemaIssue> inspect() {
        Metadata metadata = repository.metadata();
        List<ExpiryCutoverSchemaIssue> issues = new ArrayList<>();
        // Các vòng dưới chỉ tra map metadata đã nạp, không query theo từng bảng/cột.
        for (String name : CORE_TABLES) {
            Table table = metadata.tables().get(name);
            if (table == null) {
                issue(issues, name, "", "MISSING_CORE_TABLE", false,
                        "Thiếu bảng gốc; triển khai schema nền trước, API không tự dựng bảng nghiệp vụ.");
            } else if (validTable(name, table, issues)) {
                columns(name, table, CORE_COLUMNS.get(name), false, issues);
                if (metadata.indexes().stream().noneMatch(index -> index.table().equals(name)
                        && index.primary() && index.usable() && "id".equals(index.keys()))) {
                    issue(issues, name, "id", "INVALID_PRIMARY_KEY", false,
                            "Bảng gốc cần PRIMARY KEY(id) hợp lệ; đối soát schema riêng.");
                }
            }
        }
        for (Map.Entry<String, String> entry : EXPIRY_COLUMNS.entrySet()) {
            Table table = metadata.tables().get(entry.getKey());
            if (table == null) {
                if (HISTORY.equals(entry.getKey())) {
                    issue(issues, HISTORY, "", "MISSING_HISTORY_TABLE", true,
                            "Bổ sung bảng history HSD trống; dữ liệu do API sync đối chiếu sau.");
                }
            } else if (validTable(entry.getKey(), table, issues)) {
                columns(entry.getKey(), table, entry.getValue(), !HISTORY.equals(entry.getKey()), issues);
                if (HISTORY.equals(entry.getKey()) && metadata.indexes().stream()
                        .noneMatch(index -> index.table().equals(HISTORY) && index.primary()
                                && index.usable() && "id".equals(index.keys()))) {
                    issue(issues, HISTORY, "id", "INVALID_PRIMARY_KEY", false,
                            "History cần PRIMARY KEY(id) hợp lệ; đối soát schema riêng.");
                }
            }
        }
        index(metadata, HISTORY, HISTORY_INDEX, "company_id,item_id,policy_version", true, issues);
        index(metadata, "inv_transaction", CURSOR_INDEX, "company_id,id", false, issues);
        Table item = metadata.tables().get("item");
        if (item != null) {
            defaults(item, "expiry_managed", "false", issues);
            defaults(item, "expiry_policy_version", "1", issues);
            Column version = item.columns().get("expiry_policy_version");
            if (version != null && version.notNull()) {
                issue(issues, "item", "expiry_policy_version", "VERSION_NOT_NULL", true,
                        "Bỏ NOT NULL phiên bản để tương thích dữ liệu cũ; không thay giá trị đã lưu.");
            }
        }
        return issues.stream().sorted(Comparator.comparing(ExpiryCutoverSchemaIssue::table)
                .thenComparing(ExpiryCutoverSchemaIssue::object).thenComparing(ExpiryCutoverSchemaIssue::action)).toList();
    }

    /** Writer dữ liệu giữ khóa chia sẻ suốt batch; DDL cần khóa độc quyền cùng key. */
    public void acquireForBackfill() {
        if (!repository.acquire(false)) {
            throw new BusinessException(ValidationCode.lot_master_expiry_migration_busy);
        }
    }

    private static boolean validTable(String name, Table table, List<ExpiryCutoverSchemaIssue> issues) {
        if (!"r".equals(table.kind()) && !"p".equals(table.kind())) {
            issue(issues, name, "", "INVALID_TABLE_KIND", false, "Tên bảng đang là object khác; không tự xóa/thay thế.");
            return false;
        }
        return true;
    }

    private static void columns(String name, Table table, String specification, boolean canAdd,
            List<ExpiryCutoverSchemaIssue> issues) {
        for (String field : specification.split(" ")) {
            String[] expected = field.split(":");
            Column column = table.columns().get(expected[0]);
            if (column == null) {
                issue(issues, name, expected[0], "MISSING_COLUMN", canAdd,
                        canAdd ? "Bổ sung cột HSD nullable, giữ nguyên dữ liệu cũ."
                                : "Thiếu cột nền/history; cần DDL chuẩn và đối soát dữ liệu trước khi chuyển đổi.");
                continue;
            }
            boolean matches = switch (expected[1]) {
                case "text" -> "text".equals(column.type()) || "varchar".equals(column.type());
                case "jsontext" -> "text".equals(column.type()) || ("varchar".equals(column.type()) && column.length() < 0);
                case "varchar" -> "text".equals(column.type())
                        || ("varchar".equals(column.type()) && (column.length() < 0 || column.length() >= 30));
                case "date" -> "timestamp".equals(column.type()) || "timestamptz".equals(column.type());
                default -> expected[1].equals(column.type());
            };
            boolean writable = canAdd || HISTORY.equals(name)
                    || ("inv_transaction".equals(name) && "data".equals(expected[0]));
            if (!matches || (writable && column.generated())) {
                issue(issues, name, expected[0], "INVALID_COLUMN_TYPE", false,
                        "Kiểu/cơ chế sinh giá trị cột không đúng schema HSD; không tự CAST hoặc ghi đè cột.");
            }
            boolean nullable = (canAdd && !"expiry_managed".equals(expected[0])
                    && !"expiry_policy_version".equals(expected[0]))
                    || ("lot_master".equals(name) && "expired_date".equals(expected[0]));
            if (nullable && column.notNull()) {
                issue(issues, name, expected[0], "UNEXPECTED_NOT_NULL", false,
                        "Cột ngày/method/days cần cho phép NULL theo nghiệp vụ; đối soát ràng buộc trước.");
            }
        }
    }

    private static void defaults(Table item, String name, String expected, List<ExpiryCutoverSchemaIssue> issues) {
        Column column = item.columns().get(name);
        if (column != null && !expected.equals(column.defaultValue())) {
            issue(issues, "item", name, "DEFAULT_REQUIRED", true,
                    "Đặt DEFAULT chuẩn cho lần INSERT sau; không backfill dòng cũ.");
        }
    }

    private static void index(Metadata metadata, String table, String name, String keys, boolean unique,
            List<ExpiryCutoverSchemaIssue> issues) {
        List<Index> indexes = metadata.indexes();
        if (indexes.stream().anyMatch(index -> index.table().equals(table) && index.usable()
                && (!unique || index.unique()) && keys.equals(index.keys()))) {
            return;
        }
        boolean collision = metadata.tables().containsKey(name)
                || indexes.stream().anyMatch(index -> index.name().equals(name));
        // Không tự tạo UNIQUE trên history đã có: dữ liệu trùng cần đối soát, không sửa/xóa ngầm.
        boolean canCreate = !collision && (!unique || !metadata.tables().containsKey(table));
        issue(issues, table, name, collision ? "INDEX_NAME_CONFLICT" : "MISSING_INDEX", canCreate,
                canCreate ? "Bổ sung index chuẩn của HSD/cursor batch trong maintenance window."
                        : "Index thiếu/sai hoặc trùng tên; đối soát DDL và trùng dữ liệu trước khi tạo index chuẩn.");
    }

    private static void issue(List<ExpiryCutoverSchemaIssue> issues, String table, String object,
            String action, boolean repairable, String message) {
        issues.add(new ExpiryCutoverSchemaIssue(table, object, action, repairable, message));
    }

    private static ExpiryCutoverSchemaResponse response(boolean check, boolean changed, List<String> actions,
            List<ExpiryCutoverSchemaIssue> issues) {
        return ExpiryCutoverSchemaResponse.builder().check(check).ready(issues.isEmpty()).blocked(!issues.isEmpty())
                .changed(changed).actions(actions).issues(issues).build();
    }
}
