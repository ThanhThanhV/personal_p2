package com.xdp.inv.model.pos;

import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.MapperUtils;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "do_header_log")
public class DoHeaderLog extends PersistableEntity<Long> {
    @Id
    @IdSnowflake
    private Long id;
    private String doCode;
    private String doName;
    private Long customerId;
    private Date deliDate;
    private String billId;
    private Date deliReqDate;
    private Integer doStage;
    private Long soType;
    private Integer module;
    private Integer funcType;
    private Long refId;
    private Long currencyId;
    private String paymentMethodCode;
    private String accountNumber;
    private String description;
    @Column(precision = 38, scale = 6)
    private BigDecimal totalPrice;
    private Long centerId;
    private Integer objectType;
    private Boolean isReturn;
    private Long processInstanceId;
    private String state;
    private String type;
    private Long segmentValueId;
    private Date invoiceDate;
    private String invoiceSerial;
    private String invoiceNo;
    private String invoiceFormat;

    @Column(name = "request_id", unique = true)
    private String requestId; // UUID để track unique request
    @Column(name = "details_data", columnDefinition = "TEXT")
    private String detailsData; // JSON string của List<DoDetailsDTO>
    @Column(name = "payments_data", columnDefinition = "TEXT")
    private String paymentData; // JSON string của List<DoPaymentDTO>
    @Column(name = "processing_status")
    private String processingStatus;
    @Column(name = "do_header_id")
    private Long doHeaderId; // ID của DoHeader được tạo thành công
    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;
    @Column(name = "raw_data", columnDefinition = "TEXT")
    private String rawData;

    public static DoHeaderLog of(DoHeaderDTO doHeaderDTO) {
        DoHeaderLog doHeader = DoHeaderLog.builder()
                .doCode(doHeaderDTO.getDoCode())
                .segmentValueId(doHeaderDTO.getSegmentValueId())
                .invoiceDate(doHeaderDTO.getInvoiceDate())
                .invoiceSerial(doHeaderDTO.getInvoiceSerial())
                .invoiceNo(doHeaderDTO.getInvoiceNo())
                .invoiceFormat(doHeaderDTO.getInvoiceFormat())
                .doName(doHeaderDTO.getDoName())
                .billId(doHeaderDTO.getBillId())
                .customerId(doHeaderDTO.getCustomerId())
                .deliDate(doHeaderDTO.getDeliDate())
                .deliReqDate(doHeaderDTO.getDeliReqDate())
                .doStage(doHeaderDTO.getDoStage())
                .soType(doHeaderDTO.getSoType())
                .module(doHeaderDTO.getModule())
                .funcType(doHeaderDTO.getFuncType())
                .refId(doHeaderDTO.getRefId())
                .currencyId(doHeaderDTO.getCurrencyId())
                .description(doHeaderDTO.getDescription())
                .centerId(doHeaderDTO.getCenterId())
                .objectType(doHeaderDTO.getObjectType())
                .isReturn(doHeaderDTO.getIsReturn())
                .processInstanceId(doHeaderDTO.getProcessInstanceId())
                .state(doHeaderDTO.getState())
                .build();
        return doHeader;
    }

    public DoHeaderDTO toDTO(DoHeaderLog doHeader) {
        DoHeaderDTO doHeaderDTO = new DoHeaderDTO();
        MapperUtils.copy(doHeader, doHeaderDTO);
        return doHeaderDTO;
    }

    public DoHeaderDTO toDTO() {
        return toDTO(this);
    }

    public static List<DoHeaderDTO> toDTOs(List<DoHeaderLog> doHeaders) {
        return doHeaders.stream().map(DoHeaderLog::toDTO).collect(Collectors.toList());
    }
}
