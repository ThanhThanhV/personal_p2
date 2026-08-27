package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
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
public class InvHeader extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    String application;

    String refType;

    String refCode;

    Long productionOrderId;

    String productionOrderCode;

    // Ma giao dich
    @Column(nullable = false, length = 30)
    String code;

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
    @Column(nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    // Loai tien te
    @Column(nullable = false, length = 15)
    String currency;

    Long coaId;

    Long sobId;

    // Ty gia
    @Column(precision = 38, scale = 6)
    BigDecimal exchangeRate;

    // Loai ty gia
    String exchangeType;

    // Ngay hieu luc ty gia
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant exchangeEffectDate;

    // So hoa don
    String invoiceNo;

    @Column(name = "bill_id")
    String billId;

    // So chung tu
    String documentNo;

    // Ngay chung tu
    @Column(nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant documentDate;

    // Tong gia von hang hoa
    @Column(precision = 38, scale = 6)
    BigDecimal totalAmount;

    // Ngay het han giao dich
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expiredDate;

    // Da huy chung tu
    Boolean canceled;

    @Column(columnDefinition = "text")
    String description;

    String syncStatus;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> data;

    @Transient
    Boolean autoFindTargetLot;

    public static InvHeader of(RequestContext context, InvHeaderDTO dto) {
        String transType = dto.getTransType().toUpperCase();
        String transaction = resolveTransaction(transType, dto.getTransaction());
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
                .productionOrderId(dto.getProductionOrderId())
                .productionOrderCode(dto.getProductionOrderCode())
                .code(dto.getCode())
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
                .billId(dto.getBillId())
                .documentNo(dto.getDocumentNo())
                .documentDate(dto.getDocumentDate())
                .totalAmount(dto.getTotalAmount())
                .description(dto.getDescription())
                .data(dto.getData())
                .autoFindTargetLot(dto.getAutoFindTargetLot())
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
                .billId(dto.getBillId())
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
                .transCode("MERGE-LOT")
                .transType("MERGE-LOT")
                .transaction("MERGE")
                .transDate(context.getRequestTime())
                .currency("VND")
                .exchangeRate(BigDecimal.ONE)
                .documentDate(context.getRequestTime())
                .totalAmount(lotMaster.getTotalAmount())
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
        String requestedTransaction = ObjectUtils.isNotEmpty(dto.getTransaction())
                ? dto.getTransaction() : this.transaction;
        String transaction = resolveTransaction(transType, requestedTransaction);

        this.application = dto.getApplication();
        this.refType = dto.getRefType();
        this.refCode = dto.getRefCode();
        this.productionOrderId = dto.getProductionOrderId();
        this.productionOrderCode = dto.getProductionOrderCode();
        this.transCode = dto.getTransCode();
        this.transType = dto.getTransType();
        this.transaction = transaction;
        this.type = dto.getType();
        this.code = dto.getCode();
        this.period = dto.getPeriod();
        this.transDate = dto.getTransDate();
        this.currency = dto.getCurrency();
        this.exchangeRate = dto.getExchangeRate();
        this.exchangeType = dto.getExchangeType();
        this.exchangeEffectDate = dto.getExchangeEffectDate();
        this.invoiceNo = dto.getInvoiceNo();
        this.billId = dto.getBillId();
        this.documentNo = dto.getDocumentNo();
        this.documentDate = dto.getDocumentDate();
        this.totalAmount = dto.getTotalAmount();
        this.description = dto.getDescription();
        this.data = dto.getData();

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    /**
     * TRANSFER V2 tạm thời dùng chung cấu hình transaction type TRN trong Master
     * Data. Chỉ preserve alias khi caller đã chọn rõ TRANSFER; V1 vẫn route TRN.
     */
    static String resolveTransaction(String transType, String requestedTransaction) {
        String normalizedType = transType.toUpperCase();
        String derived = (normalizedType.equals(TransactionType.ADJ_IN.getValue())
                || normalizedType.equals(TransactionType.ADJ_OUT.getValue()))
                ? normalizedType
                : normalizedType.split("-")[0];
        return TransactionType.TRANSFER.getValue().equalsIgnoreCase(requestedTransaction)
                && TransactionType.TRN.getValue().equalsIgnoreCase(derived)
                ? TransactionType.TRANSFER.getValue()
                : derived;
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
