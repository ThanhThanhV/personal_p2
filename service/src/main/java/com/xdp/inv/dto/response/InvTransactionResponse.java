package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder

public class InvTransactionResponse {
    private Long id;
    private String code;
    private Long invHeader;
    private Long itemId;
    private String itemCode;
    private String itemName;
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

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date createDate;

    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date modifiedDate;

    private Integer status;

    private Long companyId;
    private String createBy;
    private String updateBy;

    private List<InvAccounting> account;
    private List<PickItem> lot;

//    public static InvTransactionResponse of(InvTransaction invTransaction, List<InvAccounting> accounts) {
//        return InvTransactionResponse.builder()
//                .id(invTransaction.getId())
//                .code(invTransaction.getCode())
//                .invHeader(invTransaction.getInvHeader())
//                .itemId(invTransaction.getItemId())
//                .itemCode(invTransaction.getItemCode())
//                .fromSite(invTransaction.getFromSite())
//                .fromWarehouse(invTransaction.getFromWarehouse())
//                .toSite(invTransaction.getToSite())
//                .toWarehouse(invTransaction.getToWarehouse())
//                .quantity(invTransaction.getQuantity())
//                .unit(invTransaction.getUnit())
//                .unitCost(invTransaction.getUnitCost())
//                .totalAmount(invTransaction.getTotalAmount())
//                .state(invTransaction.getState())
//                .createDate(invTransaction.getCreateDate())
//                .modifiedDate(invTransaction.getModifiedDate())
//                .status(invTransaction.getStatus())
//                .companyId(invTransaction.getCompanyId())
//                .createBy(invTransaction.getCreateBy())
//                .updateBy(invTransaction.getUpdateBy())
//                .account(accounts)
//                .build();
//    }

    public static InvTransactionResponse of(InvTransaction invTransaction,Item item, List<InvAccounting> accounts) {
        return InvTransactionResponse.builder()
                .id(invTransaction.getId())
                .code(invTransaction.getCode())
                .invHeader(invTransaction.getInvHeader())
                .itemId(invTransaction.getItemId())
                .itemCode(invTransaction.getItemCode())
                .itemName(item.getName())
                .fromSite(invTransaction.getFromSite())
                .fromWarehouse(invTransaction.getFromWarehouse())
                .toSite(invTransaction.getToSite())
                .toWarehouse(invTransaction.getToWarehouse())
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

    public static InvTransactionResponse of(InvTransaction invTransaction, List<InvAccounting> accounts,List<PickItem> items) {
        return InvTransactionResponse.builder()
                .id(invTransaction.getId())
                .code(invTransaction.getCode())
                .invHeader(invTransaction.getInvHeader())
                .itemId(invTransaction.getItemId())
                .itemCode(invTransaction.getItemCode())
                .fromSite(invTransaction.getFromSite())
                .fromWarehouse(invTransaction.getFromWarehouse())
                .toSite(invTransaction.getToSite())
                .toWarehouse(invTransaction.getToWarehouse())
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
                .invHeader(invTransaction.getInvHeader())
                .itemId(invTransaction.getItemId())
                .itemName(item.getName())
                .itemCode(invTransaction.getItemCode())
                .fromSite(invTransaction.getFromSite())
                .fromWarehouse(invTransaction.getFromWarehouse())
                .toSite(invTransaction.getToSite())
                .toWarehouse(invTransaction.getToWarehouse())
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
