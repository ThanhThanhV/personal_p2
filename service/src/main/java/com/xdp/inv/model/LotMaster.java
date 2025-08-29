package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.request.LotSplitItem;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.DateUtils;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Date;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class LotMaster extends PersistableEntity<Long> {
    @Id
    private Long id;
    private String code;
    private String transType;
    private Long invTransactionId;
    private Long index;
    private String itemCode;
    private Long itemId;
    //site nhập
    private Long siteId;
    //kho nhập
    private Long warehouseId;
    //Ngày nhập hàng default = ngày giao dịch của inv header
    private Date receiverDate;
    //Ngày hết hạn bằng ngày nhập hàng  + ngày lưu kho của item (shelfLife)
    private Date expiredDate;

    //tổng số hàng nhập về
    private Double quantity;
    //số lượng còn lại
    private Double available;
    //đơn vị tính
    private String unit;
    //giá
    private Double unitCost;
    //total amount = unitCost * quantity
    private BigDecimal totalAmount;

    public void setAvailable(Double available) {
        this.available = available;
        setTotalAmount(BigDecimal.valueOf(getQuantity()).multiply(BigDecimal.valueOf(getUnitCost())));
        if (this.available == 0) {
            setStatus(ApplicationConstants.ENTITY_INACTIVE);
        }
    }

    public void setQuantity(Double quantity) {
        this.quantity = quantity;
        this.available = quantity;
    }

    public void setUnitCost(Double unitCost) {
        this.unitCost = unitCost;
        setTotalAmount(BigDecimal.valueOf(getQuantity()).multiply(BigDecimal.valueOf(getUnitCost())));
    }


    public static LotMaster createLotMaster(RequestContext context, LotMasterRequest request, String lotCode) {
        return createLotMaster(context, request, lotCode, 0L);
    }

    public static LotMaster createLotMaster(RequestContext context, LotMaster request, String lotCode) {
        return createLotMaster(context, request, lotCode, 0L);
    }


    public static LotMaster splitLotMaster(RequestContext context, LotMaster master, LotSplitItem request, Long index) {
        BigDecimal totalAmount = BigDecimal.valueOf(request.getQuantity()).multiply(BigDecimal.valueOf(master.getUnitCost()));
        //nếu request không có unit thì lấy từ master
        String unit = request.getUnit() != null ? request.getUnit() : master.getUnit();
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(request.getCode())
                .invTransactionId(master.getInvTransactionId())
                .index(index)
                .transType(master.getTransType())
                .itemCode(master.getItemCode())
                .itemId(master.getItemId())
                .receiverDate(master.getReceiverDate())
                .siteId(master.getSiteId())
                .warehouseId(master.getWarehouseId())
                .expiredDate(master.getExpiredDate())
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(unit)
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .build();
    }

    public void transferQuantity(Double quantity, LotActionInfo lotActionInfo) {
        if(this.getAvailable()>=quantity){

        }

    }



    public static LotMaster createLotMaster(RequestContext context, LotMasterRequest request, String lotCode, Long index) {
        Date expiredDate = DateUtils.addDays(request.getTransDate(), request.getShelfLife());
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(lotCode)
                .transType(request.getTransType())
                .invTransactionId(request.getId())
                .index(index)
                .itemCode(request.getItemCode())
                .itemId(request.getItemId())
                .receiverDate(request.getTransDate())
                .siteId(request.getFromSiteId() != null ? request.getFromSiteId() : request.getToSiteId())
                .warehouseId(request.getFromWarehouseId() != null ? request.getFromWarehouseId() : request.getToWarehouseId())
                .expiredDate(expiredDate)
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(request.getUnit())
                .unitCost(request.getCost())
                .totalAmount(request.getTotalAmount())
                .build();
    }

    public static LotMaster createLotMaster(RequestContext context, LotMaster request, String lotCode, Long index) {
        return LotMaster.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .code(lotCode)
                .transType(request.getTransType())
                .invTransactionId(request.getId())
                .index(index)
                .itemCode(request.getItemCode())
                .itemId(request.getItemId())
                .receiverDate(request.getReceiverDate())
                .siteId(request.getSiteId())
                .warehouseId(request.getWarehouseId())
                .expiredDate(request.getExpiredDate())
                .quantity(request.getQuantity())
                .available(request.getQuantity()) // Ban đầu available = quantity
                .unit(request.getUnit())
                .unitCost(request.getUnitCost())
                .totalAmount(request.getTotalAmount())
                .build();
    }

}
