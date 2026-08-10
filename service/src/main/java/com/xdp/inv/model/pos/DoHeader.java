package com.xdp.inv.model.pos;

import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.MapperUtils;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;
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
@Table(name = "do_header")
@ToString
public class DoHeader extends PersistableEntity<Long> {
    @Id
    @IdSnowflake
    private Long id;
    private String doCode;
    private String doName;
    private Long customerId;
    private String customerCode;
    private Date deliDate;
    @Column(name = "bill_id", unique = true)
    private String billId;
    private Date deliReqDate;
    private Integer doStage;
    private Long soType;
    private String soTypeCode;
    private Integer module;
    private Integer funcType;
    private Long refId;
    private Long currencyId;
    private String currencyCode;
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
    private Long segmentValueId;
    private Date invoiceDate;
    private String invoiceSerial;
    private String invoiceNo;
    private String invoiceFormat;
    private String warehouseStatus; // trạng thái xử lý phiếu xuất kho
    private String invoiceStatus;   // trạng thái xử lý hóa đơn
    private String paymentStatus;   // trạng thái xử lý ar payment
    private String bomStatus;       // trạng thái xử lý bom

    @Column(columnDefinition = "TEXT")
    private String warehouseErrors; // lỗi xử lý phiếu xuất kho
    @Column(columnDefinition = "TEXT")
    private String invoiceErrors;   // lỗi xử lý hóa đơn
    @Column(columnDefinition = "TEXT")
    private String paymentErrors;   // lỗi xử lý thanh toán (AR)
    @Column(columnDefinition = "TEXT")
    private String bomErrors;       // lỗi xử lý bom


    public static DoHeader of(DoHeaderDTO doHeaderDTO) {
        DoHeader doHeader = DoHeader.builder()
                .doCode(doHeaderDTO.getDoCode())
                .segmentValueId(doHeaderDTO.getSegmentValueId())
                .invoiceDate(doHeaderDTO.getInvoiceDate())
                .invoiceFormat(doHeaderDTO.getInvoiceFormat())
                .invoiceNo(doHeaderDTO.getInvoiceNo())
                .invoiceSerial(doHeaderDTO.getInvoiceSerial())
                .doName(doHeaderDTO.getDoName())
                .billId(doHeaderDTO.getBillId())
                .warehouseStatus(doHeaderDTO.getWarehouseStatus())
                .invoiceStatus(doHeaderDTO.getInvoiceStatus())
                .paymentStatus(doHeaderDTO.getPaymentStatus())
                .bomStatus(doHeaderDTO.getBomStatus())
                .customerId(doHeaderDTO.getCustomerId())
                .customerCode(doHeaderDTO.getCustomerCode())
                .currencyCode(doHeaderDTO.getCurrencyCode())
                .deliDate(doHeaderDTO.getDeliDate())
                .deliReqDate(doHeaderDTO.getDeliReqDate())
                .doStage(doHeaderDTO.getDoStage())
                .soType(doHeaderDTO.getSoType())
                .soTypeCode(doHeaderDTO.getSoTypeCode())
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
                .warehouseErrors(doHeaderDTO.getWarehouseErrors())
                .invoiceErrors(doHeaderDTO.getInvoiceErrors())
                .paymentErrors(doHeaderDTO.getPaymentErrors())
                .bomErrors(doHeaderDTO.getBomErrors())
                .build();
        return doHeader;
    }

    public DoHeaderDTO toDTO(DoHeader doHeader) {
        DoHeaderDTO doHeaderDTO = new DoHeaderDTO();
        MapperUtils.copy(doHeader, doHeaderDTO);
        return doHeaderDTO;
    }

    public DoHeaderDTO toDTO() {
        return toDTO(this);
    }

    public static List<DoHeaderDTO> toDTOs(List<DoHeader> doHeaders) {
        return doHeaders.stream().map(DoHeader::toDTO).collect(Collectors.toList());
    }
}
