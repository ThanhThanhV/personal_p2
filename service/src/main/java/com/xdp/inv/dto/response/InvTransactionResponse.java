package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvTransactionResponse {

    Long id;

    String code;

    Long invHeaderId;

    Long itemId;

    String itemCode;

    String itemName;

    Long siteId;

    Long warehouseId;

    // Long fromSite;

    // Long fromWarehouse;

    // Long toSite;

    // Long toWarehouse;

    // ID Vi tri trong Kho
    Long locationId;

    // Ma Vi tri trong Kho
    String locationCode;

    Double quantity;

    String unit;

    Double unitCost;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    //state
    String state;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date createDate;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date modifiedDate;

    Integer status;

    Long companyId;

    String createBy;

    String updateBy;

    List<InvAccounting> account;

    List<PickItem> lot;

    public static InvTransactionResponse of(InvTransaction invTransaction, Item item, List<InvAccounting> accounts) {
        return InvTransactionResponse.builder()
                .id(invTransaction.getId())
                .code(invTransaction.getCode())
                .invHeaderId(invTransaction.getInvHeaderId())
                .itemId(invTransaction.getItemId())
                .itemCode(invTransaction.getItemCode())
                .itemName(item.getName())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                //.fromSite(invTransaction.getFromSite())
                //.fromWarehouse(invTransaction.getFromWarehouse())
                //.toSite(invTransaction.getToSite())
                //.toWarehouse(invTransaction.getToWarehouse())
                .locationId(invTransaction.getLocationId())
                .locationCode(invTransaction.getLocationCode())
                .quantity(invTransaction.getQuantity())
                .unit(invTransaction.getUnit())
                .unitCost(invTransaction.getUnitCost())
                .totalAmount(invTransaction.getTotalAmount())
                .state(invTransaction.getState())
                .createDate(invTransaction.getCreateDate())
                .modifiedDate(invTransaction.getModifiedDate())
                .status(invTransaction.getStatus())
                .companyId(invTransaction.getCompanyId())
                .createBy(invTransaction.getCreateBy())
                .updateBy(invTransaction.getUpdateBy())
                .account(accounts)
                .build();
    }

    public static InvTransactionResponse of(InvTransaction invTransaction, List<InvAccounting> accounts, List<PickItem> items) {
        return InvTransactionResponse.builder()
                .id(invTransaction.getId())
                .code(invTransaction.getCode())
                .invHeaderId(invTransaction.getInvHeaderId())
                .itemId(invTransaction.getItemId())
                .itemCode(invTransaction.getItemCode())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                //.fromSite(invTransaction.getFromSite())
                //.fromWarehouse(invTransaction.getFromWarehouse())
                //.toSite(invTransaction.getToSite())
                //.toWarehouse(invTransaction.getToWarehouse())
                .locationId(invTransaction.getLocationId())
                .locationCode(invTransaction.getLocationCode())
                .quantity(invTransaction.getQuantity())
                .unit(invTransaction.getUnit())
                .unitCost(invTransaction.getUnitCost())
                .totalAmount(invTransaction.getTotalAmount())
                .state(invTransaction.getState())
                .createDate(invTransaction.getCreateDate())
                .modifiedDate(invTransaction.getModifiedDate())
                .status(invTransaction.getStatus())
                .companyId(invTransaction.getCompanyId())
                .createBy(invTransaction.getCreateBy())
                .updateBy(invTransaction.getUpdateBy())
                .account(accounts)
                .lot(items)
                .build();
    }

    public static InvTransactionResponse of(InvTransaction invTransaction, Item item, List<InvAccounting> accounts, List<PickItem> items) {
        return InvTransactionResponse.builder()
                .id(invTransaction.getId())
                .code(invTransaction.getCode())
                .invHeaderId(invTransaction.getInvHeaderId())
                .itemId(invTransaction.getItemId())
                .itemName(item.getName())
                .itemCode(invTransaction.getItemCode())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                //.fromSite(invTransaction.getFromSite())
                //.fromWarehouse(invTransaction.getFromWarehouse())
                //.toSite(invTransaction.getToSite())
                //.toWarehouse(invTransaction.getToWarehouse())
                .quantity(invTransaction.getQuantity())
                .unit(invTransaction.getUnit())
                .unitCost(invTransaction.getUnitCost())
                .totalAmount(invTransaction.getTotalAmount())
                .state(invTransaction.getState())
                .createDate(invTransaction.getCreateDate())
                .modifiedDate(invTransaction.getModifiedDate())
                .status(invTransaction.getStatus())
                .companyId(invTransaction.getCompanyId())
                .createBy(invTransaction.getCreateBy())
                .updateBy(invTransaction.getUpdateBy())
                .account(accounts)
                .lot(items)
                .build();
    }

}
