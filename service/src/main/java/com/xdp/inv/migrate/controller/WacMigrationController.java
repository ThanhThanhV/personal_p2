package com.xdp.inv.migrate.controller;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;
@Slf4j
@RestController
@RequestMapping("/migrate-data")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "WAC Migration")
public class WacMigrationController {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    final WacMigrationService wacMigrationService;
    @PostMapping("/gr/calculate-avg-cost")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tính giá GR và dựng đầy đủ các cặp tồn kho V2",
            description = "Tính giá nhập GR, dựng/replay ITEM_SITE, ITEM_WAREHOUSE và LOT sang V2, "
                    + "ưu tiên kế thừa ID nguồn. check=true chỉ kiểm tra; chỉ useProd=true mới chọn production.")
    public ResponseEntity<?> calculateGrAverageCost(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody WacRecalculateRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for calculate-gr-avg-cost operation.");
            }

            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.calculateGrAverageCost(context, request));
        } catch (Exception e) {
            log.error("Failed to execute calculateGrAverageCost: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/wac/recalculate-history", "/gr/recalculate-wac"})
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Bước 1: Tính toán lại giá vốn WAC cho toàn bộ lịch sử Nhập GR & Xuất GI (Chỉ ghi item_site & item_site_history)",
            description = "Thực hiện quét lại toàn bộ dữ liệu lịch sử Nhập GR và Xuất GI đã duyệt (status = 1), tính lại giá vốn trung bình lũy tiến (WAC) di động và tồn khả dụng cho item_site và item_site_history. HOÀN TOÀN KHÔNG ghi đè giá lên các bảng giao dịch GI (lot_transaction, inv_transaction, inv_header), giúp bạn kiểm tra đối soát giá vốn WAC trước.")
    public ResponseEntity<?> recalculateHistory(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody WacRecalculateRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for recalculate-wac-history operation.");
            }

            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.recalculateHistory(context, request));
        } catch (Exception e) {
            log.error("Failed to execute recalculateHistory: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/wac/check-differences")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Quét item/site đang lệch giá WAC mà không cập nhật dữ liệu",
            description = "Replay lịch sử WAC bằng cùng thuật toán recalculate-history và trả về giá cũ/mới, "
                    + "mức chênh lệch cùng history, phiếu và transaction đầu tiên/toàn bộ gây lệch. API luôn chạy read-only.")
    public ResponseEntity<?> checkDifferences(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody WacRecalculateRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for check-wac-differences operation.");
            }

            String key = queryKey != null ? queryKey : request.getKey();
            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.checkDifferences(context, request));
        } catch (Exception e) {
            log.error("Failed to execute checkDifferences: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/gi/recalculate-cost")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Bước 2: Tính lại giá vốn và tiền cho toàn bộ chuỗi giao dịch GI",
            description = "Dùng chung engine với /wac/recalculate-all. Item AVERAGE lấy WAC đúng thời điểm phiếu GI "
                    + "để cập nhật unit_cost và unit_cost_at_time của từng lot_transaction; các phương pháp còn lại "
                    + "giữ giá thực tế từng lô. Tổng SUM(lot.quantity * lot.unit_cost) cập nhật inv_transaction, "
                    + "sau đó đồng bộ tất cả inv_accounting của transaction và SUM lên inv_header. check=true chỉ "
                    + "tính và kiểm tra; các bảng giao dịch nguồn chỉ được ghi khi useProd=true.")
    public ResponseEntity<?> recalculateGiCost(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody WacRecalculateRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for recalculate-cost operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.recalculateGiCost(context, request));
        } catch (Exception e) {
            log.error("Failed to execute recalculateGiCost: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/wac/recalculate-all")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @Operation(summary = "Tính lại toàn bộ tồn kho và WAC sang các bảng V2",
            description = "Replay theo thời gian các luồng GR, GI, hủy GR, hủy GI và các movement kho khác. "
                    + "Có thể chọn ITEM_SITE, ITEM_WAREHOUSE, LOT qua rebuildPairs; để trống chạy cả ba cặp.")
    public ResponseEntity<?> recalculateAll(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestBody WacRecalculateRequest request
    ) {
        try {
            if (request == null) {
                throw new IllegalArgumentException("Request body is required for recalculate-all operation.");
            }

            String key = queryKey;
            if (request.getKey() != null) {
                key = request.getKey();
            }

            if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
                throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
            }

            RequestContext context = RequestContext.of(cid, uid);
            return ResponseUtils.handlerSuccess(wacMigrationService.recalculateAll(context, request));
        } catch (Exception e) {
            log.error("Failed to execute recalculateAll: {}", e.getMessage(), e);
            return ResponseUtils.handlerException(e);
        }
    }
}
