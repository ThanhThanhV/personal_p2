package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvTransactionRequest;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_po.sdk.dto.GrnTransactionDTO;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_transaction_inv_header_idx", columnList = "companyId, invHeader"),
        @Index(name = "inv_transaction_item_idx", columnList = "companyId, itemId"),
        @Index(name = "inv_transaction_state_idx", columnList = "companyId,invHeader, state"),
        @Index(name = "inv_transaction_status_idx", columnList = "companyId, status"),
        @Index(name = "inv_transaction_item_code_idx", columnList = "companyId, itemCode"),
        @Index(name = "inv_transaction_code_idx", columnList = "companyId, code"),
        @Index(name = "inv_transaction_from_warehouse_idx", columnList = "companyId, fromWarehouse"),
        @Index(name = "inv_transaction_to_warehouse_idx", columnList = "companyId, toWarehouse"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvTransaction extends PersistableEntity<Long> {

    @Id
    Long id;

    String code;

    Long invHeader;

    Long lotId;

    Long itemId;

    String itemCode;

    Long fromSite;

    Long fromWarehouse;

    Long toSite;

    Long toWarehouse;

    Long refId;

    String refCode;

    Double quantity;

    // Vi tri trong kho (Ke)
    String location;

    String unit;

    Double unitCost;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    String state;

    public static InvTransaction of(RequestContext context, InvTransactionRequest dto, Item item) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .invHeader(dto.getInvHeader())
                .itemId(dto.getItemId())
                .itemCode(item.getCode())
                .fromSite(dto.getFromSite())
                .fromWarehouse(dto.getFromWarehouse())
                .toSite(dto.getToSite())
                .toWarehouse(dto.getToWarehouse())
                .quantity(dto.getQuantity())
                .location(dto.getLocation())
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(dto.getTotalAmount())
                .state(dto.getState())
                .build();
    }

    public static InvTransaction of(RequestContext context, InvTransactionRequest dto) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .invHeader(dto.getInvHeader())
                .itemId(dto.getItemId())
                .itemCode(dto.getItemCode())
                .fromSite(dto.getFromSite())
                .fromWarehouse(dto.getFromWarehouse())
                .toSite(dto.getToSite())
                .toWarehouse(dto.getToWarehouse())
                .quantity(dto.getQuantity())
                .location(dto.getLocation())
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(dto.getTotalAmount())
                .state(dto.getState())
                .build();
    }

    private static InvTransaction baseBuilder(
            RequestContext context,
            InvHeader invHeader,
            String itemCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            String code
    ) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeader(invHeader.getId())
                .code(code)
                .itemCode(itemCode)
                .quantity(quantity.doubleValue())
                .unitCost(unitCost.doubleValue())
                .totalAmount(totalAmount)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .version(0L)
                .isNew(true)
                .build();
    }

    public static InvTransaction build(
            RequestContext context,
            InvHeader invHeader,
            GrnTransactionDTO dto,
            String itemCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            String code
    ) {
        InvTransaction invTransaction = baseBuilder(context, invHeader, itemCode, quantity, unitCost, totalAmount, code);
        invTransaction.setItemId(dto.getItemId());
        invTransaction.setRefId(dto.getPoHeaderId());
        invTransaction.setRefCode(dto.getPoHeaderCode());
        invTransaction.setUnit(dto.getUnit());
        invTransaction.setFromWarehouse(dto.getWarehouseId());
        invTransaction.setFromSite(dto.getSiteId());
        invTransaction.setStatus(dto.getStatus());
        return invTransaction;
    }

    public static InvTransaction build(
            RequestContext context,
            InvHeader invHeader,
            DoTransactionDTO dto,
            String itemCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            String code
    ) {
        InvTransaction invTransaction = baseBuilder(context, invHeader, itemCode, quantity, unitCost, totalAmount, code);
        invTransaction.setItemId(dto.getItemId());
        invTransaction.setRefId(dto.getSoHeaderId());
        invTransaction.setRefCode(dto.getSoHeaderCode());
        invTransaction.setUnit(dto.getUnit());
        invTransaction.setFromWarehouse(dto.getWarehouseId());
        invTransaction.setFromSite(dto.getSiteId());
        invTransaction.setStatus(dto.getStatus());
        return invTransaction;
    }

    public void updateFrom(RequestContext context, InvTransactionRequest dto) {
        this.invHeader = dto.getInvHeader();
        this.itemId = dto.getItemId();
        this.fromSite = dto.getFromSite();
        this.fromWarehouse = dto.getFromWarehouse();
        this.toSite = dto.getToSite();
        this.toWarehouse = dto.getToWarehouse();
        this.quantity = dto.getQuantity();
        this.location = dto.getLocation();
        this.unit = dto.getUnit();
        this.unitCost = dto.getUnitCost();
        this.totalAmount = dto.getTotalAmount();
        this.state = dto.getState();
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

}
