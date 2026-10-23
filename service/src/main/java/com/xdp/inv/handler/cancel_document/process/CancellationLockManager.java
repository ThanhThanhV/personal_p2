package com.xdp.inv.handler.cancel_document.process;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Quản lý khóa đồng thời cho luồng hủy.
 *
 * <p>Khóa advisory theo company tuần tự hóa các yêu cầu hủy trong cùng tenant.
 * Sau đó khóa hàng được lấy theo thứ tự ID cố định cho header, master và history
 * liên quan để dữ liệu không đổi trong lúc reload, validate, calculate và save.</p>
 */
@Service
@RequiredArgsConstructor
public class CancellationLockManager {

    private static final int QUERY_CHUNK_SIZE = 3_500;
    private final TenantManager tenantManager;
    private final DataSource dataSource;

    /**
     * Khóa company, phiếu hủy/phiếu nguồn trước lần đọc dữ liệu nghiệp vụ đầu tiên.
     */
    public void lockHeaders(RequestContext context, List<InvHeaderDTO> headers) {
        requireTransaction();
        withJdbc(context, jdbc -> {
            // Khóa này chỉ thuộc luồng cancel_document; không can thiệp handler tạo GR/GI/ADJ/TRANSFER.
            jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))",
                    Map.of("key", "cancel-document:" + context.getCompanyId()));
            Set<Long> ids = headers.stream().map(InvHeaderDTO::getId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            lockIds(jdbc, context, "inv_header", "id", ids);

            Set<String> refCodes = headers.stream().map(InvHeaderDTO::getRefCode)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            if (!refCodes.isEmpty()) {
                List<String> sortedCodes = refCodes.stream().sorted().toList();
                for (int from = 0; from < sortedCodes.size(); from += QUERY_CHUNK_SIZE) {
                    int to = Math.min(from + QUERY_CHUNK_SIZE, sortedCodes.size());
                    jdbc.queryForList("""
                            SELECT id FROM scm_inv_service.inv_header
                            WHERE company_id=:companyId AND code IN (:refCodes)
                            ORDER BY id FOR UPDATE
                            """, Map.of("companyId", context.getCompanyId(),
                            "refCodes", sortedCodes.subList(from, to)));
                }
            }
            return null;
        });
    }

    /**
     * Kiểm tra lại trạng thái từ database sau khi đã lấy khóa. Việc này ngăn request
     * thứ hai dùng DTO PENDING cũ để hủy lại sau khi request thứ nhất vừa commit.
     */
    public void ensureApprovable(RequestContext context, List<InvHeaderDTO> headers) {
        Set<Long> ids = headers.stream().map(InvHeaderDTO::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        withJdbc(context, jdbc -> {
            List<Map<String, Object>> current = new ArrayList<>();
            List<Long> sortedIds = ids.stream().sorted().toList();
            for (int from = 0; from < sortedIds.size(); from += QUERY_CHUNK_SIZE) {
                int to = Math.min(from + QUERY_CHUNK_SIZE, sortedIds.size());
                current.addAll(jdbc.queryForList("""
                        SELECT cancel.id,cancel.status,source.canceled source_canceled
                        FROM scm_inv_service.inv_header cancel
                        LEFT JOIN scm_inv_service.inv_header source
                          ON source.company_id=cancel.company_id AND source.code=cancel.ref_code
                        WHERE cancel.company_id=:companyId AND cancel.id IN (:ids)
                        ORDER BY cancel.id
                        """, Map.of("companyId", context.getCompanyId(),
                        "ids", sortedIds.subList(from, to))));
            }
            boolean invalid = current.size() != ids.size() || current.stream().anyMatch(row -> {
                Number status = (Number) row.get("status");
                return status == null || status.intValue() != ApplicationConstants.STATUS_PENDING
                        || Boolean.TRUE.equals(row.get("source_canceled"));
            });
            if (invalid) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_pending);
            }
            return null;
        });
    }

    /**
     * Header mới chỉ tồn tại trong snapshot; nguồn phải vẫn được duyệt và chưa bị đảo.
     */
    public void ensureNewApprovable(RequestContext context, List<InvHeaderDTO> headers) {
        requireTransaction();
        Set<String> codes = headers.stream().map(InvHeaderDTO::getRefCode).collect(Collectors.toSet());
        if (codes.contains(null) || codes.size() != headers.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_pending);
        }
        withJdbc(context, jdbc -> {
            List<Map<String, Object>> sources = jdbc.queryForList("""
                    SELECT id,status,canceled FROM scm_inv_service.inv_header
                    WHERE company_id=:companyId AND code IN (:codes)
                    ORDER BY id FOR UPDATE
                    """, Map.of("companyId", context.getCompanyId(), "codes", codes));
            if (sources.size() != codes.size() || sources.stream().anyMatch(row ->
                    !(row.get("status") instanceof Number status)
                            || status.intValue() != ApplicationConstants.STATUS_APPROVED
                            || Boolean.TRUE.equals(row.get("canceled")))) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_pending);
            }
            return null;
        });
    }

    /**
     * Khóa toàn bộ master và lịch sử sẽ được planner đọc/tính lại.
     */
    public void lockInventory(RequestContext context, CancellationSourceData source) {
        requireTransaction();
        withJdbc(context, jdbc -> {
            Set<Long> lotIds = source.lotsById().keySet();
            Set<Long> warehouseIds = source.warehousesByIdentity().values().stream()
                    .map(XDPBaseDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
            Set<Long> siteIds = source.sitesByIdentity().values().stream()
                    .map(XDPBaseDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());

            // Thứ tự bảng và ORDER BY id phải giống nhau ở mọi request để tránh deadlock chéo.
            lockIds(jdbc, context, "item_site", "id", siteIds);
            lockIds(jdbc, context, "item_warehouse", "id", warehouseIds);
            lockIds(jdbc, context, "lot_master", "id", lotIds);
            lockIds(jdbc, context, "item_site_history", "item_site_id", siteIds);
            lockIds(jdbc, context, "item_warehouse_history", "item_warehouse_id", warehouseIds);
            lockIds(jdbc, context, "lot_history", "lot_id", lotIds);
            return null;
        });
    }

    private void lockIds(NamedParameterJdbcTemplate jdbc, RequestContext context,
                         String table, String column, Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        String sql = "SELECT id FROM scm_inv_service." + table
                + " WHERE company_id=:companyId AND " + column + " IN (:ids) ORDER BY id FOR UPDATE";
        List<Long> sortedIds = ids.stream().sorted().toList();
        for (int from = 0; from < sortedIds.size(); from += QUERY_CHUNK_SIZE) {
            int to = Math.min(from + QUERY_CHUNK_SIZE, sortedIds.size());
            jdbc.queryForList(sql, Map.of("companyId", context.getCompanyId(),
                    "ids", sortedIds.subList(from, to)));
        }
    }

    private <T> T withJdbc(RequestContext context, Function<NamedParameterJdbcTemplate, T> action) {
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
        } catch (Exception e) {
            throw new IllegalStateException("Không xác định được datasource để khóa luồng hủy", e);
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return action.apply(CancellationSql.jdbc(connection));
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Khóa hủy chứng từ phải chạy bên trong transaction");
        }
    }
}
