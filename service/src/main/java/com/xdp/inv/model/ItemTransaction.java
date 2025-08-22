package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemTransactionRequest;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.math.BigDecimal;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_transaction_inv_header_idx", columnList = "companyId, invHeader"),
        @Index(name = "item_transaction_item_idx", columnList = "companyId, itemId"),
        @Index(name = "item_transaction_state_idx", columnList = "companyId, state")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemTransaction extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private String code;
    private Long invHeader;
    private Long itemId;
    private String itemCode;
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;

    private Double quantity;
    private String unit;
    private Double unitCost;
    //total amount = unitCost * quantity
    private BigDecimal totalAmount;
    //state
    private String state;

    public static ItemTransaction of(RequestContext context, ItemTransactionRequest dto,Item item) {
        return ItemTransaction.builder()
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
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(dto.getTotalAmount())
                .state(dto.getState())
                .build();
    }

    public static ItemTransaction of(RequestContext context,ItemTransactionRequest dto, String code) {
        return ItemTransaction.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(code)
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
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(dto.getTotalAmount())
                .state(dto.getState())
                .build();
    }

    public void updateFrom(RequestContext context, ItemTransactionRequest dto) {
        this.invHeader = dto.getInvHeader();
        this.itemId = dto.getItemId();
        this.fromSite = dto.getFromSite();
        this.fromWarehouse = dto.getFromWarehouse();
        this.toSite = dto.getToSite();
        this.toWarehouse = dto.getToWarehouse();
        this.quantity = dto.getQuantity();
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
