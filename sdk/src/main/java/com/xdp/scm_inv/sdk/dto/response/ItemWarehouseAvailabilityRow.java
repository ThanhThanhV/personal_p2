package com.xdp.scm_inv.sdk.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Schema(description = "Một bucket item/site/warehouse/location/locationType; "
        + "tên danh mục là tên hiện tại tại Inventory")
public class ItemWarehouseAvailabilityRow {

    @Schema(description = "ID hàng trong Inventory")
    private Long itemId;

    @Schema(description = "Mã hàng")
    private String itemCode;

    @Schema(description = "Tên hàng")
    private String itemName;

    @Schema(description = "ID site trong Inventory")
    private Long siteId;

    @Schema(description = "Mã site")
    private String siteCode;

    @Schema(description = "Tên site")
    private String siteName;

    @Schema(description = "ID kho trong Inventory")
    private Long warehouseId;

    @Schema(description = "Mã kho")
    private String warehouseCode;

    @Schema(description = "Tên kho")
    private String warehouseName;

    @Schema(description = "ID vị trí tồn chính thức; null là bucket cấp kho")
    private Long locationId;

    @Schema(description = "Mã vị trí; null cho bucket cấp kho hoặc danh mục đã mất")
    private String locationCode;

    @Schema(description = "Tên vị trí")
    private String locationName;

    @Schema(description = "Loại vị trí bucket chính thức")
    private String locationType;

    @Schema(description = "Đơn vị cơ sở của số lượng")
    private String unit;

    @Schema(description = "Số tồn: hiện tại nếu không truyền ngày; tồn lũy kế trước toDate nếu có ngày, "
            + "bao gồm cả số dư trước fromDate")
    private BigDecimal onHand;

    @Schema(description = "Số giữ hiện tại của bucket trong item_warehouse, không thay đổi theo khoảng ngày. "
            + "Nếu mất master, dùng tổng remainingQuantity của allocation đang giữ để không bỏ sót giữ.")
    private BigDecimal allocated;

    @Schema(description = "Khả dụng = onHand - allocated; có ngày thì là tồn theo ngày trừ giữ hiện tại. "
            + "Không ép kết quả âm về 0 và không diễn giải là lịch sử giữ tại toDate.")
    private BigDecimal available;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Số giữ SO hiện tại từ remainingQuantity; chỉ trả khi lớn hơn 0", nullable = true)
    private BigDecimal allocatedSo;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Số giữ DO hiện tại, tách riêng SO; chỉ trả khi lớn hơn 0", nullable = true)
    private BigDecimal allocatedDo;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Số giữ GI và REQ_GI hiện tại; chỉ trả khi lớn hơn 0", nullable = true)
    private BigDecimal allocatedGi;
}
