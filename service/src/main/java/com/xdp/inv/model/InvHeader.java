package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.workflow.sdk.model.WorkflowProcess;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.Date;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_header_ref_type_idx", columnList = "companyId, refType"),
        @Index(name = "inv_header_application_idx", columnList = "companyId, application"),
        @Index(name = "inv_header_trans_date_idx", columnList = "companyId, transDate"),
        @Index(name = "inv_header_code_idx", columnList = "companyId, code"),
        @Index(name = "inv_header_status_idx", columnList = "companyId, status"),
        @Index(name = "inv_header_trans_code_idx", columnList = "companyId, transCode"),
        @Index(name = "inv_header_transaction_idx", columnList = "companyId, transaction"),
        @Index(name = "inv_header_invoice_date_idx", columnList = "companyId, invoiceDate"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvHeader extends PersistableEntity<Long> implements WorkflowProcess {

    @Id
    private Long id;
    private String application;
    private String refType;
    private String refCode;

    // Ma giao dich
    private String code;

    // Ma loai giao dich lay tu MD transactionType
    private String transCode;

    private String transaction;

    // Loai IN/OUT/TRANSFER
    private String type;

    // Ky hach toan
    private String period;

    // Ngay giao dich
    private Date transDate;

    // Loai tien te
    private String currency;

    // Ty gia
    private Double exchangeRate;

    // Ngay hieu luc ty gia
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date exchangeEffectDate;

    // So hoa don
    private String invoiceNo;

    // Ngay hoa don
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date invoiceDate;

    // So chung tu
    private String documentNo;

    // Ngay chung tu
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date documentDate;

    // Tong gia von hang hoa
    private Double totalAmount;

    // Ngay het han giao dich
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date expiredDate;

    @Column(columnDefinition = "text")
    private String description;

    private Long processInstanceId;

    private String state;

    public static InvHeader of(RequestContext context, InvHeaderRequest dto) {
        return InvHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .application(dto.getApplication())
                .refType(dto.getRefType())
                .refCode(dto.getRefCode())
                .code(dto.getCode())
                .transCode(dto.getTransCode())
                .transaction(dto.getType().toUpperCase().split("-")[0])
                .type(dto.getType())
                .period(dto.getPeriod())
                .transDate(dto.getTransDate())
                .currency(dto.getCurrency())
                .exchangeRate(dto.getExchangeRate())
                .exchangeEffectDate(dto.getExchangeEffectDate())
                .expiredDate(dto.getExpiredDate())
                .invoiceNo(dto.getInvoiceNo())
                .invoiceDate(dto.getInvoiceDate())
                .documentNo(dto.getDocumentNo())
                .documentDate(dto.getDocumentDate())
                .totalAmount(dto.getTotalAmount())
                .description(dto.getDescription())
                .build();
    }

    public void updateFrom(RequestContext context, InvHeaderRequest dto) {
        this.application = dto.getApplication();
        this.refType = dto.getRefType();
        this.refCode = dto.getRefCode();
        this.transCode = dto.getTransCode();
        this.type = dto.getType();
        this.code = dto.getCode();
        this.period = dto.getPeriod();
        this.transDate = dto.getTransDate();
        this.currency = dto.getCurrency();
        this.exchangeRate = dto.getExchangeRate();
        this.exchangeEffectDate = dto.getExchangeEffectDate();
        this.invoiceNo = dto.getInvoiceNo();
        this.invoiceDate = dto.getInvoiceDate();
        this.documentNo = dto.getDocumentNo();
        this.documentDate = dto.getDocumentDate();
        this.totalAmount = dto.getTotalAmount();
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
