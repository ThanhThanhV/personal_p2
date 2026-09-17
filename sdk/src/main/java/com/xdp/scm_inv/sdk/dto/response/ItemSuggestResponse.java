package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.lib.models.CouchDbEntity;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public interface ItemSuggestResponse extends CouchDbEntity {

    Long getId();

    String getPricingMethod();

    BigDecimal getLastCost();

    String getAccountId();

    String getRevenueAccount();

    String getCogsAccount();

    String getCode();

    String getName();

    String getUnit();

    String getItemType();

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

    String getGoodsGroupCode();

    List<String> getExchanges();

    Integer getStatus();

    String getStockUnits();

    // add from ItemDTO

    String getSku();

    String getDescription();

    Long getGoodsTypeId();

    Long getGoodsOriginId();

    Long getGoodsGroupId();

    Double getStandardCost();

    Integer getLeadTime();

    Long getSafetyStock();

    Boolean getStock();

    Integer getShelfLife();

    Integer getMinOnHand();

    Integer getMaxOnHand();

    Long getVendorId();

    String getVendorItemCode();

    Long getOrgId();

    Long getCompanyId();

    Instant getCreateDate();

    String getCreateBy();

    Instant getModifiedDate();

    String getUpdateBy();

    Long getVersion();

}
