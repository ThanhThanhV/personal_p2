package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
import org.hibernate.annotations.GenericGenerator;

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
    //Lấy từ item master
    private String transType;
    //enum ApplicationConstants.TransactionType
    private String action;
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


    public static List<LotDetail> createFromMaster(RequestContext context, List<LotMaster> masters) {
        return masters.stream().map(item -> createFromMaster(context, item)).toList();
    }

    public static LotDetail createFromMaster(RequestContext context, LotMaster master) {
        String type = getTypeFromTransType(master.getTransType());
        BigDecimal totalAmount = BigDecimal.valueOf(master.getQuantity()).multiply(BigDecimal.valueOf(master.getUnitCost()));
        return LotDetail.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action("CREATE")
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

    public static LotDetail createFromMaster(RequestContext context, LotMaster master,Double quantity,String action) {
        BigDecimal totalAmount = BigDecimal.valueOf(master.getQuantity()).multiply(BigDecimal.valueOf(master.getUnitCost()));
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
                .quality(master.getQuantity())
                .itemId(master.getItemId())
                .unitCost(master.getUnitCost())
                .totalAmount(totalAmount)
                .unit(master.getUnit())
                .build();
    }

    protected static String getTypeFromTransType(String transType) {
        if (transType.toUpperCase().startsWith(ApplicationConstants.InventoryType.GRN.name())) {
            return ApplicationConstants.TransactionType.IN.name();
        } else if (transType.toUpperCase().startsWith(ApplicationConstants.InventoryType.GI.name())) {
            return ApplicationConstants.TransactionType.OUT.name();
        }
        return null;
    }

}
