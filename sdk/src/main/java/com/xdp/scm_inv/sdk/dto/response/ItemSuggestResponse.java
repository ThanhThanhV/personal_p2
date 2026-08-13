package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.lib.models.CouchDbEntity;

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
