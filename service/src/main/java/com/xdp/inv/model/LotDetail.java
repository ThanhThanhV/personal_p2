package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class LotDetail extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long lotMasterId;
    private String transType;
    private Long itemId;
    //ngày giao dịch
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date transDate;

    //số lượng
    private Double quality;
    private String transactionRef;
    //đơn vị tính
    private String unit;
    //giá
    private Double unitCost;
    //total amount = unitCost * quantity
    private BigDecimal totalAmount;
    /**
     * Lot -> các giao dịch của lô tạo, tách, gộp , chuyển lô
     */
    private String type;
    /**
     * với type = lot
     * action: create, split, merge, transfer
     */
    private String action;
    // Increase/Decrease
    private String command;
    //quản lý gốc
    private String parentType;
    private Long parentId;


    public static LotDetail createFromMaster(RequestContext context, LotActionInfo info, LotMaster master) {
        return createFromMaster(context, info, null, null, master);
    }

    public static LotDetail createFromMaster(RequestContext context, LotActionInfo info, String parentType, Long parentId, LotMaster master) {
        BigDecimal totalAmount = BigDecimal.valueOf(master.getQuantity()).multiply(BigDecimal.valueOf(master.getUnitCost()));
        return LotDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .type(info.getType())
                .action(info.getAction())
                .command(info.getCommand())
                .parentType(parentType)
                .parentId(parentId)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotMasterId(master.getId())
                .transType(master.getTransType())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quality(master.getQuantity())
                .itemId(master.getItemId())
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .unit(master.getUnit())
                .build();
    }

    public static List<LotDetail> createFromMaster(RequestContext context, LotActionInfo info, LotMaster source, List<LotMaster> masters) {
        return masters.stream().map(item -> createFromMaster(context, info, source.getClass().getSimpleName(), source.getId(), item)).toList();
    }


    public static LotDetail createFromMaster(RequestContext context, String type, String action, String command, String parentType, Long parentId, LotMaster master) {
        BigDecimal totalAmount = BigDecimal.valueOf(master.getQuantity()).multiply(BigDecimal.valueOf(master.getUnitCost()));
        return LotDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .type(type)
                .action(action)
                .command(command)
                .parentType(parentType)
                .parentId(parentId)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotMasterId(master.getId())
                .transType(master.getTransType())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quality(master.getQuantity())
                .itemId(master.getItemId())
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .unit(master.getUnit())
                .build();
    }

    public static LotDetail createFromMaster(RequestContext context, LotMaster master, Double quantity, String action) {
        BigDecimal totalAmount = BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(master.getUnitCost()));
        return LotDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(action)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotMasterId(master.getId())
                .transType(master.getTransType())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quality(quantity)
                .itemId(master.getItemId())
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .unit(master.getUnit())
                .build();
    }


}
