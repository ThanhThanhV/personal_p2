package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** Snapshot chi doc tu DB, dung ma hang trong dung company; khong dung cache. */
@Schema(description = "Dữ liệu sử dụng và cấu hình hiện tại của hàng hóa trong Inventory. "
        + "Chỉ là snapshot tại thời điểm kiểm tra; không thay thế kiểm tra PO hoặc kiểm tra lại khi lưu.",
        requiredProperties = {"found", "storageChecked", "storageSources"})
public record ItemUsageDTO(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "true",
                description = "Có hàng hóa theo itemCode trong company, gồm cả hàng ngừng hoạt động. "
                        + "false chỉ xác nhận chưa có hàng hóa tại Inventory, không xác nhận dữ liệu PO.")
        Boolean found,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "true",
                description = "Đã yêu cầu kiểm tra bảy nguồn dữ liệu kho; phản ánh query checkStorage. "
                        + "false thì storageSources luôn rỗng, vẫn kiểm tra phiếu kho.")
        Boolean storageChecked,
        @Schema(nullable = true, example = "EA",
                description = "Đơn vị gốc hiện tại trong DB; null hoặc không có khi found=false.")
        String unit,
        @Schema(nullable = true, example = "FIFO",
                description = "Phương pháp tính giá hiện tại; có thể null/rỗng với hàng service hoặc asset, "
                        + "hoặc null/không có khi found=false.",
                allowableValues = {"NO_COST", "STANDARD_COST", "LOT", "MOVING_AVERAGE", "MANUAL_SPECIFIC_COST",
                        "AVERAGE_PERIOD", "FIFO", "LIFO", "FEFO", ""})
        String pricingMethod,
        @Schema(nullable = true, example = "INV-000123",
                description = "Mã chứng từ sử dụng hàng hóa với status 1/2/5: phiếu kho, kiểm kê, yêu cầu WMS hoặc tác vụ WMS. "
                        + "Ưu tiên nguồn theo thứ tự trên; chặn đổi đơn vị, phương pháp tính giá và ngừng sử dụng. "
                        + "null/không có nếu không tìm thấy chứng từ.")
        String documentCode,
        @Schema(nullable = true, example = "2", allowableValues = {"1", "2", "5"},
                description = "Trạng thái phiếu documentCode: 1=đã duyệt, 2=chờ duyệt, 5=nháp. "
                        + "null hoặc không có khi documentCode không có.")
        Integer documentStatus,
        @ArraySchema(arraySchema = @Schema(
                description = "Nguồn dữ liệu kho chặn đổi đơn vị theo tồn tại bản ghi cùng company và Item, "
                        + "không lọc status hoặc số dư. Luôn là list, rỗng khi không có dữ liệu hoặc không kiểm tra.",
                example = "[\"ITEM_WAREHOUSE\",\"LOT_MASTER\"]"),
                schema = @Schema(type = "string", allowableValues = {"ITEM_SITE", "ITEM_SITE_HISTORY",
                        "ITEM_WAREHOUSE", "ITEM_WAREHOUSE_HISTORY", "LOT_MASTER", "LOT_HISTORY",
                        "ITEM_WAREHOUSE_ALLOCATION"}))
        List<String> storageSources,
        @Schema(nullable = true, example = "BOX",
                description = "Đơn vị đích đã trim và viết hoa; null/không có nếu request không gửi targetUnit.")
        String targetUnit,
        @Schema(nullable = true, example = "true",
                description = "Quyết định preflight đổi đơn vị tại Inventory; luôn có boolean nếu gửi targetUnit. "
                        + "true nếu chưa có Item, giữ nguyên đơn vị hoặc thay đổi hợp lệ theo usage và quy đổi kho. "
                        + "false nếu bị chặn; null/không có khi không gửi targetUnit. true chưa xác nhận điều kiện PO.")
        Boolean unitChangeValid,
        @Schema(nullable = true, example = "Không thể thay đổi đơn vị của hàng hóa TPS-01 vì đã có dữ liệu sử dụng.",
                description = "Lý do khi unitChangeValid=false, theo ngôn ngữ yêu cầu EN/VI/LO; "
                        + "null hoặc không có khi không yêu cầu đổi đơn vị hoặc preflight hợp lệ.")
        String unitChangeMessage,
        @Schema(example = "true", description = "Đã kiểm tra số dư để ngừng sử dụng theo checkInactive. "
                + "Mặc định false; chỉ kết luận an toàn khi caller yêu cầu và nhận true.")
        Boolean inactiveChecked,
        @Schema(nullable = true, description = "Lý do không thể ngừng sử dụng do tồn kho hoặc lượng bị giữ, "
                + "gồm mã kho, onHand, allocated, mã lô và available; null khi không có số dư chặn. "
                + "Caller vẫn phải kiểm tra documentCode/status và usage PO.",
                example = "Không thể ngừng sử dụng hàng hóa TPS-01 vì kho NK còn tồn 2, bị giữ 1.")
        String inactiveMessage) {

    public ItemUsageDTO(Boolean found, Boolean storageChecked, String unit, String pricingMethod,
                        String documentCode, Integer documentStatus, List<String> storageSources,
                        String targetUnit, Boolean unitChangeValid, String unitChangeMessage) {
        this(found, storageChecked, unit, pricingMethod, documentCode, documentStatus, storageSources,
                targetUnit, unitChangeValid, unitChangeMessage, false, null);
    }
}
