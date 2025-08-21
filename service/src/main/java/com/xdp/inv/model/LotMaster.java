package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.ItemTransactionWithItemProjection;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.DateUtils;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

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
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private String code;
    private Long invTransactionId;

    private String itemCode;
    private Long itemId;
    //Ngày nhập hàng default = ngày giao dịch của inv header
    private Date receiverDate;
    //site nhập
    private Long siteId;
    //kho nhập
    private Long warehouseId;
    //Ngày hết hạn bằng ngày nhập hàng  + ngày lưu kho của item (shelfLife)
    private Date expiredDate;
    private Double originQuantity;
    private Double available;

    private LotMaster create(RequestContext context, ItemTransactionWithItemProjection transaction, String lotCode) {
        Date expiredDate = null;
        // Validate shelfLife
        if (transaction.getShelfLife() != null && transaction.getShelfLife() > 0) {
            expiredDate = DateUtils.addDays(transaction.getTransDate(), transaction.getShelfLife());
        }
        return LotMaster.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE) // Active
                .code(lotCode)
                .invTransactionId(transaction.getId())
                .itemCode(transaction.getItemCode())
                .itemId(transaction.getItemId())
                .receiverDate(transaction.getTransDate())
                .siteId(transaction.getToSite())
                .warehouseId(transaction.getToWarehouse())
                .expiredDate(expiredDate)
                .originQuantity(transaction.getQuantity())
                .available(transaction.getQuantity()) // Ban đầu available = originQuantity
                .build();
    }


}
