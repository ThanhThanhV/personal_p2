package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
    // lưu dư thừa để biết giao dịch tăng hay giảm
    private String transType;
    private Long invTransactionId;

    private String itemCode;
    private Long itemId;
    //Ngày nhập hàng
    private Date receiverDate;
    private Long siteId;
    private Long warehouseId;

    private Date expiredDate;
    private Double originQuantity;
    private Double available;

}
