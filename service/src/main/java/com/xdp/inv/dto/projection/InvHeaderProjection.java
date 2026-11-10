package com.xdp.inv.dto.projection;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import io.vertx.core.json.JsonObject;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public interface InvHeaderProjection {

    Long getId();
    String getCode();
    String getType();
    String getRefCode();
    String getRefType();
    String getApplication();
    String getTransCode();
    String getTransType();
    Instant getTransDate();
    String getTransaction();
    String getPeriod();
    String getCurrency();
    BigDecimal getExchangeRate();
    String getExchangeType();
    Instant getExchangeEffectDate();
    String getInvoiceNo();
    String getDocumentNo();
    Instant getDocumentDate();
    BigDecimal getTotalAmount();
    Instant getExpiredDate();
    String getDescription();
    String getData();
    Long getCompanyId();
    Instant getCreateDate();
    String getCreateBy();
    Instant getModifiedDate();
    String getUpdateBy();
    Long getVersion();
    Integer getStatus();
    Boolean getCancelable();
    String getRequestSourceType();
    @Deprecated(since = "2026-09", forRemoval = true)
    Long getProductionOrderId();

    @Deprecated(since = "2026-09", forRemoval = true)
    String getProductionOrderCode();

    Long getVendorId();

    Long getCustomerId();

    default InvHeaderDTO toDTO() {
        Map<String, Object> data = null;
        if (getData() != null && !getData().isBlank()) {
            data = new JsonObject(getData()).getMap();
        }
        return new InvHeaderDTO(
                getId(), getCode(), getType(), getRefCode(), getRefType(), getApplication(),
                getTransCode(), getTransType(), getTransDate(), getTransaction(), getPeriod(),
                getCurrency(), getExchangeRate(), getExchangeType(), getExchangeEffectDate(),
                getInvoiceNo(), getDocumentNo(), getDocumentDate(), getTotalAmount(), getExpiredDate(),
                getDescription(), data, getCompanyId(), getCreateDate(), getCreateBy(), getModifiedDate(),
                getUpdateBy(), getVersion(), getStatus(), getCancelable(), getRequestSourceType(), getProductionOrderId(), getProductionOrderCode(),
                getVendorId(), getCustomerId()
        );
    }
}
