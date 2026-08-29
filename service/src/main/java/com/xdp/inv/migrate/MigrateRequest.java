
package com.xdp.inv.migrate;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.math.BigDecimal;
import java.time.LocalDate;

public class MigrateRequest {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Bộ lọc tra soát việc chuyển GR từ SCM-PO sang SCM-INV")
    public static class GrPoSyncAuditRequest {
        @Schema(description = "Danh sách mã GR cần tra soát")
        private List<String> codes;

        @Schema(description = "Tìm gần đúng theo mã GR hoặc mã giao dịch")
        private String keyword;

        @Schema(description = "Lọc từ ngày chứng từ PO (bao gồm ngày này)", example = "2026-08-01")
        private LocalDate fromDate;

        @Schema(description = "Lọc đến ngày chứng từ PO (bao gồm ngày này)", example = "2026-08-31")
        private LocalDate toDate;

        @Schema(description = "Trạng thái cần xem: NOT_IN_INV, SYNC_ERROR, SYNCED. Trống mặc định chỉ trả dữ liệu có vấn đề")
        private List<String> states;

        @Schema(description = "Số trang, bắt đầu từ 0", defaultValue = "0")
        @Builder.Default
        private Integer page = 0;

        @Schema(description = "Số bản ghi mỗi trang, tối đa 500", defaultValue = "50")
        @Builder.Default
        private Integer size = 50;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ kiểm tra trước đồng bộ (Dry Run)")
    public static class CheckRequest {
        @Schema(description = "Danh sách mã phiếu cần kiểm tra", example = "[\"GR-2026-0001\"]")
        private List<String> codes;

        @Schema(description = "Hiển thị chi tiết sử dụng dòng hàng/lô hàng", defaultValue = "false", example = "true")
        private Boolean showUsed;

        @Schema(description = "Danh sách mã phiếu bỏ qua không đồng bộ", example = "[\"GR_IGNORE_1\"]")
        private List<String> ignoreCodes;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ đồng bộ chứng từ GR")
    public static class SyncRequest {
        @Schema(description = "Danh sách mã phiếu cần đồng bộ cụ thể. Nếu trống, hệ thống sẽ tự quét đồng bộ toàn bộ phiếu chưa sync.", example = "[\"GR-2026-0001\"]")
        private List<String> codes;

        @Schema(description = "Danh sách mã phiếu bỏ qua không đồng bộ", example = "[\"GR_IGNORE_1\"]")
        private List<String> ignoreCodes;

        @Schema(description = "Chạy đồng bộ bất đồng bộ (async) dưới background", defaultValue = "false", example = "false")
        private Boolean async;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request đồng bộ lại nhiều GR độc lập cho màn hình tra soát")
    public static class RetryBatchRequest {
        @Schema(description = "Danh sách mã GR được chọn; mỗi mã chạy trong transaction riêng",
                requiredMode = Schema.RequiredMode.REQUIRED)
        private List<String> codes;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED)
        private String key;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO for detecting and resyncing previously migrated GR-PO vouchers")
    public static class ResyncRequest {
        @Schema(description = "Voucher codes to scan. Empty means all synced GR-PO vouchers.", example = "[\"GR_20260714_00002\"]")
        private List<String> codes;

        @Schema(description = "Security key", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Only report differences without updating inventory data", defaultValue = "true", example = "true")
        @Builder.Default
        private Boolean check = true;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ thu hồi phiếu GR")
    public static class RollbackRequest {
        @Schema(description = "Danh sách mã phiếu cần thu hồi", requiredMode = Schema.RequiredMode.REQUIRED, example = "[\"GR-2026-0001\"]")
        private List<String> codes;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Chỉ kiểm tra ràng buộc mà không thực hiện xóa (Dry Run)", defaultValue = "false", example = "false")
        private Boolean check;

        @Schema(description = "Giữ inv_header, inv_transaction và inv_accounting để phê duyệt lại. "
                + "Header về status=5; lot và toàn bộ dữ liệu tồn/history của lần duyệt cũ bị xóa. "
                + "false sẽ xóa hẳn chứng từ INV.", defaultValue = "false")
        @Builder.Default
        private Boolean keepDocument = false;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ quét lô hàng đã dùng")
    public static class ScanUsedLotsRequest {
        @Schema(description = "Mã lô hàng cần quét", example = "LOT-2026-0001")
        private String lotCode;

        @Schema(description = "Mã sản phẩm cần quét", example = "SP0001")
        private String itemCode;

        @Schema(description = "Mã phiếu gốc", example = "GR-2026-0001")
        private String headerCode;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor

    @Schema(description = "Request DTO cho nghiệp vụ điều chỉnh phiếu GR")
    public static class AdjustGrRequest {
        @Schema(description = "Mã phiếu cần điều chỉnh", requiredMode = Schema.RequiredMode.REQUIRED, example = "GR-2026-0001")
        private String code;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Danh sách các dòng sản phẩm cần điều chỉnh hoặc xóa", requiredMode = Schema.RequiredMode.REQUIRED)
        private List<AdjustItem> items;

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        @Schema(description = "Chi tiết dòng sản phẩm cần điều chỉnh hoặc xóa")
        public static class AdjustItem {
            @Schema(description = "ID dòng giao dịch trong inv_transaction (Khuyên dùng)", example = "102930491023")
            private Long transactionId;

            @Schema(description = "ID dòng nguồn gr_transaction bên PO. Bắt buộc khi dòng mới chưa có inv_transaction.",
                    example = "102930491024")
            private Long sourceTransactionId;

            @Schema(description = "ID sản phẩm (Dùng nếu không truyền transactionId)", example = "10001")
            private Long itemId;

            @Schema(description = "ID kho (Dùng nếu không truyền transactionId)", example = "20002")
            private Long warehouseId;

            @Schema(description = "Số lượng mới sau điều chỉnh", example = "150.0")
            private Double newQuantity;

            @Schema(description = "Đơn giá mới sau điều chỉnh", example = "12500.0")
            private Double newUnitCost;

            @Schema(description = "Đánh dấu xóa dòng này khỏi phiếu", defaultValue = "false", example = "false")
            private Boolean delete;
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ rollback lịch sử phiếu xuất GI")
    public static class RollbackGiRequest {
        @Schema(description = "Mã phiếu xuất kho GI cần rollback lịch sử", requiredMode = Schema.RequiredMode.REQUIRED, example = "GI-2026-0001")
        private String code;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Chỉ kiểm tra và trả dữ liệu sẽ bị tác động, không rollback", defaultValue = "false")
        @Builder.Default
        private Boolean check = false;

        @Schema(description = "Giữ inv_header/inv_transaction/lot_transaction/inv_accounting "
                + "để phê duyệt lại. Header về status=5; false sẽ xóa sạch chứng từ.",
                defaultValue = "true")
        @Builder.Default
        private Boolean keepDocument = true;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ sinh lại dữ liệu phiếu xuất GI")
    public static class RegenerateGiRequest {
        @Schema(description = "Mã phiếu xuất kho GI cần sinh lại dữ liệu (lot_transaction, inv_accounting)", requiredMode = Schema.RequiredMode.REQUIRED, example = "GI-2026-0001")
        private String code;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ xóa phiếu xuất GI")
    public static class DeleteGiRequest {
        @Schema(description = "Mã phiếu xuất kho GI cần xóa", requiredMode = Schema.RequiredMode.REQUIRED, example = "GI-2026-0001")
        private String code;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ điều chỉnh phiếu xuất GI")
    public static class AdjustGiRequest {
        @Schema(description = "Mã phiếu GI cần điều chỉnh", requiredMode = Schema.RequiredMode.REQUIRED, example = "GI-2026-0001")
        private String code;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Danh sách các dòng sản phẩm cần điều chỉnh hoặc xóa", requiredMode = Schema.RequiredMode.REQUIRED)
        private List<AdjustGiItem> items;

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        @Schema(description = "Chi tiết dòng sản phẩm cần điều chỉnh hoặc xóa của phiếu GI")
        public static class AdjustGiItem {
            @Schema(description = "ID dòng giao dịch trong inv_transaction (Khuyên dùng)", example = "102930491023")
            private Long transactionId;

            @Schema(description = "ID sản phẩm (Dùng nếu không truyền transactionId)", example = "10001")
            private Long itemId;

            @Schema(description = "ID kho (Dùng nếu không truyền transactionId)", example = "20002")
            private Long warehouseId;

            @Schema(description = "Số lượng mới sau điều chỉnh", example = "150.0")
            private Double newQuantity;

            @Schema(description = "Đơn giá mới sau điều chỉnh", example = "12500.0")
            private Double newUnitCost;

            @Schema(description = "ID lô mới để gán lại (nếu có)", example = "123456")
            private Long newLotId;

            @Schema(description = "Đánh dấu xóa dòng này khỏi phiếu", defaultValue = "false", example = "false")
            private Boolean delete;
        }
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ rollback phiếu nhập GR trong GrMigrationService")
    public static class RollbackGrRequest {

        @Schema(description = "Danh sách mã phiếu GR cần rollback (truyền 1 hoặc nhiều mã phiếu)", example = "[\"GR-2026-0001\"]")
        private List<String> codes;

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Giữ lại chứng từ (inv_header, inv_transaction, inv_accounting) và chuyển trạng thái về 5 (Nháp). Nếu false sẽ xóa hẳn phiếu.", defaultValue = "true", example = "true")
        @Builder.Default
        private Boolean keepDocument = true;

        @Schema(description = "Chỉ kiểm tra ràng buộc mà không thực hiện rollback (Dry Run)", defaultValue = "false", example = "false")
        @Builder.Default
        private Boolean check = false;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request rollback phiếu điều chuyển TRANSFER đã phê duyệt")
    public static class RollbackTransferRequest {

        @Schema(description = "Danh sách mã phiếu TRANSFER cần rollback",
                requiredMode = Schema.RequiredMode.REQUIRED,
                example = "[\"TRF-2026-0001\"]")
        private List<String> codes;

        @Schema(description = "Khóa bảo mật migration",
                requiredMode = Schema.RequiredMode.REQUIRED,
                example = "vip.hieuboy")
        private String key;

        @Schema(description = "Giữ inv_header/inv_transaction/inv_accounting/lot_transaction "
                + "để phê duyệt lại. Header về status=5; false sẽ xóa sạch chứng từ.",
                defaultValue = "true")
        @Builder.Default
        private Boolean keepDocument = true;

        @Schema(description = "Chỉ kiểm tra và trả phạm vi ảnh hưởng, không ghi dữ liệu",
                defaultValue = "false")
        @Builder.Default
        private Boolean check = false;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request DTO cho nghiệp vụ quét và tính lại giá trung bình WAC (item_site & item_site_history)")
    public static class RecalculateWacRequest {

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED, example = "vip.hieuboy")
        private String key;

        @Schema(description = "Danh sách ID nhà máy / site cần tính lại (Để trống nếu tính toàn bộ)", example = "[10001]")
        private List<Long> siteIds;

        @Schema(description = "Danh sách ID sản phẩm / item cần tính lại (Để trống nếu tính toàn bộ)", example = "[20001]")
        private List<Long> itemIds;

        @Schema(description = "Exact item/site pairs to recalculate. When supplied, itemIds/siteIds are ignored.")
        private List<ItemSiteTarget> targets;

        @Schema(description = "Các cặp dữ liệu cần dựng và replay sang V2. Hỗ trợ ITEM_SITE, ITEM_WAREHOUSE, LOT; để trống là chạy cả ba.",
                example = "[\"ITEM_SITE\", \"ITEM_WAREHOUSE\", \"LOT\"]")
        private List<String> rebuildPairs;

        @Schema(description = "Danh sách tháng chứng từ cần đồng bộ, định dạng yyyy-MM. Để trống là toàn bộ lịch sử.",
                example = "[\"2026-07\", \"2026-08\"]")
        private List<String> months;

        @Schema(description = "Chỉ kiểm tra mà không cập nhật DB (Dry Run)", defaultValue = "false", example = "false")
        @Builder.Default
        private Boolean check = false;

        @Schema(description = "Chạy vào bảng gốc sản xuất (true) hay bảng v2 thử nghiệm (false - mặc định)", defaultValue = "false", example = "false")
        @Builder.Default
        private Boolean useProd = false;

        @Schema(description = "Tên phiên bản bảng mục tiêu: 'v2' (mặc định) hoặc 'prod' / 'main'", example = "v2")
        private String targetTable;

        @Schema(description = "Tái tạo sạch dữ liệu lịch sử từ chứng từ inv_header & inv_transaction (bỏ qua dữ liệu rác ở item_site_history)", defaultValue = "false", example = "false")
        @Builder.Default
        private Boolean rebuildFromHeader = false;

        @Schema(description = "Ngưỡng chênh lệch giá WAC được xem là lỗi khi chạy API check", defaultValue = "0.000001", example = "0.000001")
        private BigDecimal differenceTolerance;

        @Schema(description = "Số history lệch tối đa trả về cho mỗi item/site; null hoặc <= 0 là không giới hạn", example = "100")
        private Integer maxDifferenceDetails;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "Request đồng bộ toàn phần các cặp bảng tồn kho từ V2 sang bảng gốc")
    public static class MergeInventoryV2Request {

        @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "vip.hieuboy")
        private String key;

        @Schema(description = "Các cặp bảng cần đồng bộ. Hỗ trợ ITEM_SITE, ITEM_WAREHOUSE, LOT; để trống là cả ba.",
                example = "[\"ITEM_SITE\", \"ITEM_WAREHOUSE\", \"LOT\"]")
        private List<String> pairs;

        @Schema(description = "Chỉ thống kê số bản ghi sẽ insert/update/delete, không ghi bảng gốc",
                defaultValue = "true", example = "true")
        @Builder.Default
        private Boolean check = true;

        @Schema(description = "Cho phép xóa dữ liệu bảng gốc khi cả master và history V2 của cặp đều rỗng. "
                + "Mặc định false để tránh xóa trắng ngoài ý muốn.", defaultValue = "false", example = "false")
        @Builder.Default
        private Boolean allowEmptySource = false;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemSiteTarget {
        private Long itemId;
        private Long siteId;
    }

}
