package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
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
public class InvHeader extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private String application;
    private String refType;
    private String refCode;
    //ngày giao dịch
    private Date transDate;
    private String transCode;
    //loại tiền
    private String currency;
    private Double exchangeRate;
    private Date currencyEffectDate;
    //mã hóa đơn
    private String invoiceNo;
    //ngày hóa đơn
    private Date invoiceDate;
    private Double totalAmount;
    @Column(columnDefinition = "text")
    private String description;


}
