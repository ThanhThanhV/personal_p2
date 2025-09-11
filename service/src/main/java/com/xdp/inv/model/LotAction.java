package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotMasterRequest;
import com.xdp.inv.dto.request.LotSplitItem;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.DateUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "lot_master_item_idx", columnList = "companyId, itemId"),
        @Index(name = "lot_master_warehouse_idx", columnList = "companyId, warehouseId"),
        @Index(name = "lot_master_site_warehouse_idx", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "lot_master_inv_transaction_idx", columnList = "companyId, invTransactionId"),
        @Index(name = "lot_master_status_idx", columnList = "companyId, status"),
        @Index(name = "lot_master_expired_date_idx", columnList = "companyId, expiredDate"),
        @Index(name = "lot_master_receiver_date_idx", columnList = "companyId, receiverDate"),
        @Index(name = "lot_master_item_code_idx", columnList = "companyId, itemCode"),
        @Index(name = "lot_master_code_idx", columnList = "companyId, code"),
        @Index(name = "lot_master_item_warehouse_status_idx", columnList = "companyId, itemId, warehouseId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class LotAction extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long invHeader;
    private Long invTransactionId;
    private Long lotId;
    private Long itemId;
    //site nhập
    private Long siteId;
    //kho nhập
    private Long warehouseId;
    //tổng số hàng nhập về
    private Double quantity;
    private Double unitCost;
    //ADJ-IN : Điều chỉnh tăng,
    //ADJ-OUT: Điều chỉnh giảm
    private String transType;

}
