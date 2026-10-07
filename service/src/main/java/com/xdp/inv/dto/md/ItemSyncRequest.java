package com.xdp.inv.dto.md;

// import com.fasterxml.jackson.annotation.JsonFormat;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemSyncRequest {

    @Schema(description = "Mã định danh (ID)")
    Long id;
    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày cập nhật bản ghi")
    Instant modifiedDate;

    @Schema(description = "Stock")
    Boolean stock;
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status;
    @Schema(description = "Người tạo bản ghi")
    String createBy;
    @Schema(description = "Người cập nhật bản ghi")
    String updateBy;
    @Builder.Default
    String pricingMethod = ApplicationConstants.PricingMethod.LIFO.name();
    @Builder.Default
    @Schema(description = "Cờ quản lý lô hiện hữu dùng cho điều chuyển; độc lập với useManualLot")
    Boolean lotManaged = false;
    @Builder.Default
    @Schema(description = "Bắt buộc chọn lô danh mục khi nhập kho; false dùng cơ chế tự sinh lô")
    Boolean useManualLot = false;
    @Schema(description = "Giá tiêu chuẩn bắt buộc khi pricingMethod là STANDARD_COST")
    BigDecimal standardCost;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;
    @Schema(description = "Sku")
    String sku;
    @Schema(description = "Tên đối tượng")
    String name;
    @Schema(description = "Mô tả / Ghi chú")
    String description;
    @Schema(description = "ID goods loại")
    Long goodsTypeId;
    @Schema(description = "ID goods nhóm")
    Long goodsGroupId;
    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Khối lượng tịnh (kg)")
    Double netWeight;

    @Schema(description = "Hình thức hàng hoá (code Category type=form)")
    String tagType;

    @Schema(description = "Tags nội bộ/khách hàng (list code Category type=form)")
    List<String> tags;

    @Schema(name = "vendorItemCode", description = "Mã hàng NCC quản lý")
    String vendorItemCode;

    @Schema(name = "orgId", description = "ID to chuc")
    Long orgId;

    @Schema(description = "Bật quản lý từng đơn vị hàng hóa bằng serial. "
            + "Khi false, serialSupplierRequired bắt buộc phải false.", defaultValue = "false")
    @Builder.Default
    Boolean serialRequired = false;

    @Schema(description = "Bắt buộc nhập serial vật lý do nhà cung cấp/người dùng cung cấp. "
            + "Chỉ được bật khi serialRequired=true; false nghĩa là hệ thống tự sinh serial vật lý.",
            defaultValue = "false")
    @Builder.Default
    @JsonAlias("supplierSerialRequired")
    Boolean serialSupplierRequired = false;

}
