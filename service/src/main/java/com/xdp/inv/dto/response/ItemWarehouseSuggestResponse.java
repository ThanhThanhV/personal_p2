package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonRawValue;

import java.math.BigDecimal;
import java.util.List;

public interface ItemWarehouseSuggestResponse {

    Long getId();

    String getPricingMethod();

    String getAccountId();

    String getRevenueAccount();
    String getCogsAccount();

    String getGoodsGroupCode();

    String getCode();

    String getName();

    String getUnit();

    @Schema(description = "Có bắt buộc chọn mã lô từ danh mục khi nhập kho hay không. "
            + "false: hệ thống tự sinh lô; true: người dùng chọn lô thủ công.",
            defaultValue = "false")
    Boolean getUseManualLot();

    @Schema(description = "Cờ quản lý lô hiện hữu dùng cho điều chuyển; độc lập với useManualLot",
            defaultValue = "false")
    Boolean getLotManaged();

    @Schema(description = "Item có bắt buộc quản lý từng đơn vị bằng serial hay không",
            defaultValue = "false")
    Boolean getSerialRequired();

    @Schema(description = "Serial vật lý do nhà cung cấp/người dùng cung cấp; false dùng serial hệ thống",
            defaultValue = "false")
    Boolean getSupplierSerialRequired();

    @Schema(description = "Cờ tương thích cho serial hệ thống; đồng bộ ngược với supplierSerialRequired",
            defaultValue = "true")
    Boolean getSystemSerial();

    List<String> getExchanges();

    BigDecimal getMinOnHand();

    BigDecimal getMaxOnHand();

    BigDecimal getSite();

    BigDecimal getAvailable();

    @JsonRawValue
    String getWarehouses();

    @JsonRawValue
    String getLocations();

}
