package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.InvHeaderRequest;
import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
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
        @Index(name = "inv_header_trans_code_idx", columnList = "companyId, transCode"),
        @Index(name = "inv_header_ref_type_idx", columnList = "companyId, refType"),
        @Index(name = "inv_header_application_idx", columnList = "companyId, application"),
        @Index(name = "inv_header_trans_date_idx", columnList = "companyId, transDate")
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
    //tỉ giá
    private Double exchangeRate;
    //ngày hiệu lực tỉ giá
    private Date currencyEffectDate;
    //mã hóa đơn
    private String invoiceNo;
    //ngày hóa đơn/ chứng từ
    private Date invoiceDate;
    //Tổng giá vốn hàng hóa
    private Double totalAmount;
    // Warehouse thông tin
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;
    @Column(columnDefinition = "text")
    private String description;

    public static InvHeader of(RequestContext context, InvHeaderRequest dto) {
        return InvHeader.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .application(dto.getApplication())
                .refType(dto.getRefType())
                .refCode(dto.getRefCode())
                .transDate(dto.getTransDate())
                .transCode(dto.getTransCode())
                .currency(dto.getCurrency())
                .exchangeRate(dto.getExchangeRate())
                .currencyEffectDate(dto.getCurrencyEffectDate())
                .invoiceNo(dto.getInvoiceNo())
                .invoiceDate(dto.getInvoiceDate())
                .totalAmount(dto.getTotalAmount())
                .fromSite(dto.getFromSite())
                .fromWarehouse(dto.getFromWarehouse())
                .toSite(dto.getToSite())
                .toWarehouse(dto.getToWarehouse())
                .description(dto.getDescription())
                .build();
    }

    public void updateFrom(RequestContext context, InvHeaderRequest dto) {
        this.application = dto.getApplication();
        this.refType = dto.getRefType();
        this.refCode = dto.getRefCode();
        this.transDate = dto.getTransDate();
        this.transCode = dto.getTransCode();
        this.currency = dto.getCurrency();
        this.exchangeRate = dto.getExchangeRate();
        this.currencyEffectDate = dto.getCurrencyEffectDate();
        this.invoiceNo = dto.getInvoiceNo();
        this.invoiceDate = dto.getInvoiceDate();
        this.totalAmount = dto.getTotalAmount();
        this.fromSite = dto.getFromSite();
        this.fromWarehouse = dto.getFromWarehouse();
        this.toSite = dto.getToSite();
        this.toWarehouse = dto.getToWarehouse();
        this.description = dto.getDescription();
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }
}
