package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.workflow.sdk.model.WorkflowProcess;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_header_idx_ref_type", columnList = "companyId, refType"),
        @Index(name = "inv_header_idx_application", columnList = "companyId, application"),
        @Index(name = "inv_header_idx_item", columnList = "companyId, itemId"),
        @Index(name = "inv_header_idx_document_date", columnList = "companyId, documentDate"),
        @Index(name = "inv_header_idx_trans_date", columnList = "companyId, transDate"),
        @Index(name = "inv_header_idx_trans_code", columnList = "companyId, transCode"),
        @Index(name = "inv_header_idx_code", columnList = "companyId, code"),
        @Index(name = "inv_header_idx_status", columnList = "companyId, status"),
        @Index(name = "inv_header_idx_transaction", columnList = "companyId, transaction"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeader extends PersistableEntity<Long> implements WorkflowProcess {

    @Id
    Long id;

    String application;

    String refType;

    String refCode;

    // Ma giao dich (La so chung tu)
    @Column(nullable = false, length = 30)
    String code;

    // Nha may
    @Column(nullable = false)
    Long siteId;

    // Ma loai giao dich lay tu MD transactionType
    @Column(nullable = false, length = 15)
    String transCode;

    @Column(nullable = false, length = 15)
    String transaction;

    // Loai IN/OUT/TRANSFER
    String type;

    // Ky hach toan
    String period;

    // Ngay giao dich
    @Column(nullable = false)
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date transDate;

    // Loai tien te
    @Column(nullable = false, length = 15)
    String currency;

    // Ty gia
    Double exchangeRate;

    // Ngay hieu luc ty gia
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date exchangeEffectDate;

    // So hoa don
    String invoiceNo;

    // Ngay hoa don
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date invoiceDate;

    // So chung tu
    String documentNo;

    // Ngay chung tu
    @Column(nullable = false)
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date documentDate;

    // Tong gia von hang hoa
    Double totalAmount;

    // Ngay het han giao dich
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date expiredDate;

    @Column(columnDefinition = "text")
    String description;

    Long processInstanceId;

    String state;

    public static InvHeader of(RequestContext context, InvHeaderDTO dto) {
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
                .siteId(dto.getSiteId())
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

    public void update(RequestContext context, InvHeaderDTO dto) {
        this.application = dto.getApplication();
        this.refType = dto.getRefType();
        this.refCode = dto.getRefCode();
        this.transCode = dto.getTransCode();
        this.type = dto.getType();
        this.code = dto.getCode();
        this.siteId = dto.getSiteId();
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
