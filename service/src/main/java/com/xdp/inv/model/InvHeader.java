package com.xdp.inv.model;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.workflow.sdk.model.WorkflowProcess;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_header_idx_ref_type", columnList = "companyId, refType, refCode"),
        @Index(name = "inv_header_idx_application", columnList = "companyId, application"),
        @Index(name = "inv_header_idx_document_date", columnList = "companyId, documentDate"),
        @Index(name = "inv_header_idx_trans_date", columnList = "companyId, transDate"),
        @Index(name = "inv_header_idx_trans_code", columnList = "companyId, transCode"),
        @Index(name = "inv_header_idx_code", columnList = "companyId, code"),
        @Index(name = "inv_header_idx_status", columnList = "companyId, status"),
        @Index(name = "inv_header_idx_period", columnList = "companyId, period"),
        @Index(name = "inv_header_idx_trans_type", columnList = "companyId, transType"),
        @Index(name = "inv_header_idx_transaction", columnList = "companyId, transaction"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeader extends PersistableEntity<Long> implements WorkflowProcess {

    @Id
    @IdSnowflake
    Long id;

    String application;

    String refType;

    String refCode;

    // Ma giao dich
    @Column(nullable = false, length = 30)
    String code;

    // Nha may
    Long siteId;

    // Den nha may (Cho dieu chuyen)
    Long toSiteId;

    // Loai giao dich lay tu MD transactionType lay truong Code
    @Column(nullable = false, length = 15)
    String transCode;

    // Loai giao dich lay tu MD transactionType lay truong Type
    @Column(nullable = false, length = 15)
    String transType;

    String transaction;

    // Loai IN/OUT/TRANSFER
    String type;

    // Ky hach toan
    String period;

    // Ngay giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    // Loai tien te
    @Column(nullable = false, length = 15)
    String currency;

    Long coaId;

    Long sobId;

    // Ty gia
    Double exchangeRate;

    // Loai ty gia
    String exchangeType;

    // Ngay hieu luc ty gia
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant exchangeEffectDate;

    // So hoa don
    String invoiceNo;

    // So chung tu
    String documentNo;

    // Ngay chung tu
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant documentDate;

    // Tong gia von hang hoa
    Double totalAmount;

    // Ngay het han giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expiredDate;

    // Da huy chung tu
    Boolean canceled;

    @Column(columnDefinition = "text")
    String description;

    Long processInstanceId;

    String state;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> data;

    public static InvHeader of(RequestContext context, InvHeaderDTO dto) {
        String transType = dto.getTransType().toUpperCase();
        String transaction =
                (transType.equals(TransactionType.ADJ_IN.getValue()) ||
                        transType.equals(TransactionType.ADJ_OUT.getValue()))
                        ? transType
                        : transType.split("-")[0];
        dto.setTransaction(transaction);

        return InvHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .application(Optional.ofNullable(dto.getApplication()).orElse(ApplicationConstants.Application.scm_inv_service.getValue()))
                .refType(dto.getRefType())
                .refCode(dto.getRefCode())
                .code(dto.getCode())
                .siteId(dto.getSiteId())
                .toSiteId(dto.getToSiteId())
                .transCode(dto.getTransCode())
                .transType(dto.getTransType())
                .transaction(transaction)
                .type(dto.getType())
                .period(dto.getPeriod())
                .transDate(dto.getTransDate())
                .currency(dto.getCurrency())
                .exchangeRate(dto.getExchangeRate())
                .exchangeType(dto.getExchangeType())
                .exchangeEffectDate(dto.getExchangeEffectDate())
                .expiredDate(dto.getExpiredDate())
                .invoiceNo(dto.getInvoiceNo())
                .documentNo(dto.getDocumentNo())
                .documentDate(dto.getDocumentDate())
                .totalAmount(dto.getTotalAmount())
                .description(dto.getDescription())
                .data(dto.getData())
                .build();
    }

    public static InvHeader ofDocumentCancel(RequestContext context, InvHeaderDTO dto) {
        String transType = dto.getTransType().toUpperCase();
        String transaction =
                (transType.equals(TransactionType.ADJ_IN.getValue()) ||
                        transType.equals(TransactionType.ADJ_OUT.getValue()))
                        ? transType
                        : transType.split("-")[0];

        return InvHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .application(dto.getApplication())
                .refCode(dto.getCode())
                .refType(RefType.DOCUMENT_CANCEL.getValue())
                .siteId(dto.getSiteId())
                .toSiteId(dto.getToSiteId())
                .transCode(dto.getTransCode())
                .transType(dto.getTransType())
                .transaction(transaction)
                .type(dto.getType())
                .period(dto.getPeriod())
                .transDate(dto.getTransDate())
                .currency(dto.getCurrency())
                .exchangeRate(dto.getExchangeRate())
                .exchangeType(dto.getExchangeType())
                .exchangeEffectDate(dto.getExchangeEffectDate())
                .expiredDate(dto.getExpiredDate())
                .invoiceNo(dto.getInvoiceNo())
                .documentNo(dto.getDocumentNo())
                .documentDate(dto.getDocumentDate())
                .totalAmount(dto.getTotalAmount())
                .description(dto.getDescription())
                .data(dto.getData())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .build();
    }

    public static InvHeader cloneForLot(RequestContext context, LotMaster lotMaster) {
        Long id = SnowflakeId.getInstance().nextId();
        return InvHeader.builder()
                .id(id)
                .code(String.format("GR-MERGE-LOT_%s", id))
                .siteId(lotMaster.getSiteId())
                .transCode("MERGE-LOT")
                .transType("MERGE-LOT")
                .transaction("MERGE")
                .transDate(context.getRequestTime())
                .currency("VND")
                .exchangeRate(1.0)
                .documentDate(context.getRequestTime())
                .totalAmount(lotMaster.getTotalAmount().doubleValue())
                .description("CREATE FROM MERGE LOT MASTER ID: " + lotMaster.getId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    public void update(RequestContext context, InvHeaderDTO dto) {
        String transType = dto.getTransType().toUpperCase();
        String transaction =
                (transType.equals(TransactionType.ADJ_IN.getValue()) ||
                        transType.equals(TransactionType.ADJ_OUT.getValue()))
                        ? transType
                        : transType.split("-")[0];

        this.application = dto.getApplication();
        this.refType = dto.getRefType();
        this.refCode = dto.getRefCode();
        this.transCode = dto.getTransCode();
        this.transType = dto.getTransType();
        this.transaction = transaction;
        this.type = dto.getType();
        this.code = dto.getCode();
        this.siteId = dto.getSiteId();
        this.toSiteId = dto.getToSiteId();
        this.period = dto.getPeriod();
        this.transDate = dto.getTransDate();
        this.currency = dto.getCurrency();
        this.exchangeRate = dto.getExchangeRate();
        this.exchangeType = dto.getExchangeType();
        this.exchangeEffectDate = dto.getExchangeEffectDate();
        this.invoiceNo = dto.getInvoiceNo();
        this.documentNo = dto.getDocumentNo();
        this.documentDate = dto.getDocumentDate();
        this.totalAmount = dto.getTotalAmount();
        this.description = dto.getDescription();
        this.data = dto.getData();

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void resetRef() {
        this.refCode = null;
        this.refType = null;
    }

}
