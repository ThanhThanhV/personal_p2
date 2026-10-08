package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.mobile.dto.response.InvHeaderMobileResponse;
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
import java.util.LinkedHashMap;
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

    public static final String WMS_GI_EXECUTION_STATE_KEY = "wmsGiExecutionState";
    public static final String WMS_GI_RELEASED = "RELEASED_FOR_PICKING";
    public static final String WMS_GI_POSTED = "POSTED";
    public static final String WMS_TRANSFER_EXECUTION_STATE_KEY =
            "wmsTransferExecutionState";
    public static final String WMS_TRANSFER_RELEASED =
            "RELEASED_FOR_TRANSFER";
    public static final String WMS_TRANSFER_POSTED = "POSTED";
    public static final String WMS_TRANSFER_CANCELLED = "CANCELLED";

    @Id
    // @IdSnowflake
    Long id;

    String application;

    String refType;

    String refCode;

    @Deprecated(since = "2026-09", forRemoval = true)
    Long productionOrderId;

    @Deprecated(since = "2026-09", forRemoval = true)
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

    @Column(name = "request_source_type", nullable = false, length = 20)
    @Builder.Default
    String requestSourceType = ApplicationConstants.InventoryRequestSource.DIRECT.getCode();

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

    /**
     * Kiểm tra phiếu có phải GI đang chờ workflow xử lý hay không.
     */
    public boolean isPendingGoodsIssue() {
        return ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                && ApplicationConstants.STATUS_PENDING.equals(getStatus());
    }

    /**
     * GI đã được workflow phê duyệt và được phép làm nguồn cho Picking, nhưng chưa ghi sổ xuất kho.
     */
    public boolean isReleasedGoodsIssue() {
        return ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                && ApplicationConstants.STATUS_APPROVED.equals(getStatus())
                && WMS_GI_RELEASED.equals(getWmsGiExecutionState());
    }

    public boolean isPostedGoodsIssue() {
        return ApplicationConstants.TransactionType.GI.getValue().equals(transaction)
                && WMS_GI_POSTED.equals(getWmsGiExecutionState());
    }

    public String getWmsGiExecutionState() {
        Object value = data != null ? data.get(WMS_GI_EXECUTION_STATE_KEY) : null;
        return value != null ? value.toString() : null;
    }

    public void markWmsGiExecutionState(String state) {
        Map<String, Object> mutableData = data != null
                ? new LinkedHashMap<>(data)
                : new LinkedHashMap<>();
        mutableData.put(WMS_GI_EXECUTION_STATE_KEY, state);
        data = mutableData;
    }

    public boolean isReleasedTransfer() {
        return ApplicationConstants.TransactionType.TRN.getValue()
                .equals(transaction)
                && ApplicationConstants.STATUS_APPROVED.equals(getStatus())
                && WMS_TRANSFER_RELEASED.equals(getWmsTransferExecutionState());
    }

    public boolean isPostedTransfer() {
        return ApplicationConstants.TransactionType.TRN.getValue()
                .equals(transaction)
                && WMS_TRANSFER_POSTED.equals(getWmsTransferExecutionState());
    }

    public String getWmsTransferExecutionState() {
        Object value = data != null
                ? data.get(WMS_TRANSFER_EXECUTION_STATE_KEY)
                : null;
        return value != null ? value.toString() : null;
    }

    public void markWmsTransferExecutionState(String state) {
        Map<String, Object> mutableData = data != null
                ? new LinkedHashMap<>(data)
                : new LinkedHashMap<>();
        mutableData.put(WMS_TRANSFER_EXECUTION_STATE_KEY, state);
        data = mutableData;
    }

    /**
     * Kiểm tra GI có lấy nguồn từ yêu cầu xuất kho WMS hay không.
     */
    public boolean isWmsRequestSource() {
        return ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(requestSourceType);
    }

    /**
     * Tạo phiếu điều chuyển vị trí phát sinh sau khi hoàn thành cất hàng.
     */
    public static InvHeader locationTransfer(RequestContext context, String taskCode) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        Long id = SnowflakeId.getInstance().nextId();
        String transactionType = ApplicationConstants.TransactionType.TRN.name();

        return InvHeader.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .code("TRN-" + taskCode + "-" + id)
                .transaction(transactionType)
                .transType(transactionType)
                .documentDate(now)
                .transDate(now)
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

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
                .application(TransactionType.GR_PO.getValue().equals(dto.getTransType())
                        ? ApplicationConstants.Application.scm_po_service.getValue()
                        : Optional.ofNullable(dto.getApplication()).orElse(ApplicationConstants.Application.scm_inv_service.getValue()))
                .refType(dto.getRefType())
                .refCode(dto.getRefCode())
                .productionOrderId(dto.getProductionOrderId())
                .productionOrderCode(dto.getProductionOrderCode())
                .code(dto.getCode())
                .transCode(dto.getTransCode())
                .transType(dto.getTransType())
                .transaction(transaction)
                .type(dto.getType())
                .requestSourceType(normalizeRequestSourceType(dto.getRequestSourceType()))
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
                .data(manualGrPoData(dto))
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
        if (TransactionType.GR_PO.getValue().equals(this.transType)
                && (!TransactionType.GR_PO.getValue().equals(dto.getTransType())
                    || !java.util.Objects.equals(this.code, dto.getCode())
                    || !java.util.Objects.equals(this.refType, dto.getRefType()))) {
            throw new com.xdp.lib.exceptions.BusinessException(ApplicationConstants.ValidationCode.gr_po_reference_invalid);
        }
        Map<String, Object> oldData = this.data;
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
        if (dto.getRequestSourceType() != null) {
            this.requestSourceType = normalizeRequestSourceType(dto.getRequestSourceType());
        }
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
        if (TransactionType.GR_PO.getValue().equals(this.transType)) {
            this.application = ApplicationConstants.Application.scm_po_service.getValue();
            this.data = manualGrPoData(dto);
            if (oldData != null && oldData.containsKey(ApplicationConstants.GR_PO_SOURCE_CODE)) {
                this.data.put(ApplicationConstants.GR_PO_SOURCE_CODE, oldData.get(ApplicationConstants.GR_PO_SOURCE_CODE));
                this.data.put(ApplicationConstants.GR_PO_SYNC_AUTO, oldData.get(ApplicationConstants.GR_PO_SYNC_AUTO));
            }
        }

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    private static Map<String, Object> manualGrPoData(InvHeaderDTO dto) {
        Map<String, Object> metadata = dto.getData() == null ? new java.util.HashMap<>() : new java.util.HashMap<>(dto.getData());
        if (TransactionType.GR_PO.getValue().equals(dto.getTransType())) {
            metadata.remove(ApplicationConstants.GR_PO_SOURCE_CODE);
            metadata.remove(ApplicationConstants.GR_PO_SYNC_AUTO);
            metadata.put(ApplicationConstants.GR_PO_MANUAL, true);
        }
        return metadata;
    }

    /** Mã Master Data INV_TRN/INV-TRN chỉ là cấu hình; phiếu kho luôn lưu TRANSFER. */
    static String resolveTransaction(String transType, String requestedTransaction) {
        String normalizedType = transType.toUpperCase();
        if (normalizedType.startsWith(TransactionType.INV_TRN.name())
                || normalizedType.startsWith(TransactionType.INV_TRN.getValue())) {
            return TransactionType.TRANSFER.getValue();
        }
        String derived = (normalizedType.equals(TransactionType.ADJ_IN.getValue())
                || normalizedType.equals(TransactionType.ADJ_OUT.getValue()))
                ? normalizedType
                : normalizedType.split("-")[0];
        return derived;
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

    private static String normalizeRequestSourceType(String requestSourceType) {
        ApplicationConstants.InventoryRequestSource source =
                ApplicationConstants.InventoryRequestSource.fromCode(requestSourceType);
        return source != null
                ? source.getCode()
                : requestSourceType;
    }

}
