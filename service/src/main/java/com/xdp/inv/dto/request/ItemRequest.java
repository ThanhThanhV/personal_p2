package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemRequest implements Serializable {

    @Schema(description = "Ids")
    Set<Long> ids;

    @Schema(description = "Codes")
    Set<String> codes;

    @Schema(description = "ID đầu phiếu")
    Long headerId;

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "ID goods loại")
    Long goodsTypeId;

    @Schema(description = "ID goods origin")
    Long goodsOriginId;

    @Schema(description = "ID goods nhóm")
    Long goodsGroupId;

    @Schema(description = "Goods nhóm mã")
    String goodsGroupCode;

    @Schema(description = "ID goods property")
    Long goodsPropertyId;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Builder.Default
    @Schema(description = "Cờ quản lý lô hiện hữu dùng cho điều chuyển; độc lập với useManualLot")
    Boolean lotManaged = false;

    @Builder.Default
    @Schema(description = "Bật để bắt buộc chọn mã lô trong danh mục khi nhập kho; "
            + "tắt để hệ thống tự sinh mã lô như hiện tại. Có thể thay đổi tự do và không ảnh hưởng dữ liệu đã duyệt.",
            defaultValue = "false")
    Boolean useManualLot = false;

    @Schema(description = "Vật tư/hàng hóa loại")
    String itemType;

    // Hang hoa luu kho (Mac dinh la False)
    @Builder.Default
    @Schema(description = "Stock")
    Boolean stock = false;

    // So ngay mua toi thieu cua Hang hoa
    @Schema(description = "Lead time")
    Integer leadTime;

    // Ton kho an toan
    @Schema(description = "Safety stock")
    Long safetyStock;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;
    @Schema(description = "Sku")
    String sku;

    @Schema(description = "Hạn sử dụng (số ngày)")
    Integer shelfLife;

    @Schema(description = "Min on hand")
    Integer minOnHand;

    @Schema(description = "Max on hand")
    Integer maxOnHand;

    // Tai khoan ke toan
    @Schema(description = "ID tài khoản")
    String accountId;

    // Tai khoan doanh thu
    @Schema(description = "Revenue tài khoản")
    String revenueAccount;

    // Tai khoan ke toan
    @Schema(description = "Cogs tài khoản")
    String cogsAccount;

    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    // Trong luong vat tu
    @Schema(description = "Gross weight")
    Double grossWeight;

    // Don vi tinh cua trong luong
    @Schema(description = "Weight unit")
    String weightUnit;

    // Quy cach dong kien
    @Schema(description = "Size")
    String size;

    // Khoi luong tinh (kg)
    @Schema(description = "Net weight (kg)")
    Double netWeight;

    // Ma vat tu thay the
    @Schema(description = "Old material number")
    String oldMaterialNumber;

    @Schema(name = "vendorId", description = "ID nha cung cap")
    Long vendorId;

    @Schema(name = "vendorItemCode", description = "Mã hàng NCC quản lý")
    String vendorItemCode;

    @Schema(name = "itemCodeXML", description = "Mã hàng hoá theo XML (không bắt buộc, không đồng bộ MDM)", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    String itemCodeXML;

    @Schema(name = "itemNameXML", description = "Tên hàng hoá theo XML (không bắt buộc, không đồng bộ MDM)", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    String itemNameXML;

    @Schema(name = "orgId", description = "ID to chuc")
    Long orgId;

    @Builder.Default
    @Schema(description = "Bật quản lý từng đơn vị hàng hóa bằng serial. "
            + "Khi false, serialSupplierRequired bắt buộc phải false.", defaultValue = "false")
    Boolean serialRequired = false;

    @Builder.Default
    @JsonAlias("supplierSerialRequired")
    @Schema(description = "Bắt buộc nhập serial vật lý của nhà cung cấp/người dùng. "
            + "Chỉ được bật khi serialRequired=true; false nghĩa là hệ thống tự sinh serial vật lý.",
            defaultValue = "false")
    Boolean serialSupplierRequired = false;

    List<ItemAttributeRequest> attributes;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = ApplicationConstants.ENTITY_ACTIVE;

    @Schema(description = "Exchanges")
    List<ItemExchangeRequest> exchanges;

    @Schema(description = "Hình thức hàng hoá (code Category type=form)")
    String tagType;

    @Schema(description = "Tags nội bộ/khách hàng (list code Category type=form)")
    List<String> tags;

    public String getCode() {
        if (this.code != null) {
            return this.code.toUpperCase();
        }
        return null;
    }

}
