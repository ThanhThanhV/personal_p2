package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.LotActionInfo;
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
    private Long itemId;
    //ngày giao dịch
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date transDate;
    private String transType;
    private String action;
    private String command;
    private String type;
    //số lượng
    private Double quality;
    private String transactionRef;
    //đơn vị tính
    private String unit;
    //giá
    private Double unitCost;
    //total amount = unitCost * quantity
    private BigDecimal totalAmount;
    //quản lý lô gốc
    private String parentType;
    private Long parentId;

    /**
     * Tạo LotDetail từ LotActionInfo và LotMaster
     */
    public static LotDetail createFromMaster(RequestContext context, LotActionInfo info, LotMaster master) {
        return createFromMaster(context, info, null, null, master);
    }

    /**
     * Tạo LotDetail từ LotActionInfo, parent info và LotMaster
     */
    public static LotDetail createFromMaster(RequestContext context, LotActionInfo info, String parentType, Long parentId, LotMaster master) {
        BigDecimal totalAmount = BigDecimal.valueOf(master.getAvailable()).multiply(BigDecimal.valueOf(master.getUnitCost()));
        return LotDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transType(master.getTransType())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotMasterId(master.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quality(master.getAvailable())
                .itemId(master.getItemId())
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .unit(master.getUnit())
                .parentType(parentType)
                .parentId(parentId)
                .build();
    }

    /**
     * Tạo nhiều LotDetail từ LotActionInfo, source và list masters
     */
    public static List<LotDetail> createFromMaster(RequestContext context, LotActionInfo info, LotMaster source, List<LotMaster> masters) {
        return masters.stream().map(item -> createFromMaster(context, info, source.getClass().getSimpleName(), source.getId(), item)).toList();
    }
}
