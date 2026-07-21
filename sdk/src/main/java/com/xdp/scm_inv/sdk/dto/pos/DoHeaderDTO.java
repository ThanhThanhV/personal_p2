package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@EqualsAndHashCode(callSuper = true)
public class DoHeaderDTO extends XDPBaseDTO {
    private Long id;
    private String doCode;
    private String doName;
    private String billId;
    private Long customerId;
    private Date deliDate;
    private Date deliReqDate;
    private Integer doStage;
    private Long soType;
    private Integer module;
    private Integer funcType;
    private Long refId;
    private Long currencyId;
    private Long centerId;
    private String description;
    private Integer objectType;
    //    private Long invOrganizationId;
    private String invoiceSerial;
    private String invoiceNo;
    private String invoiceFormat;
    private Long segmentValueId;
    private Date invoiceDate;
    private String profitCenterId;
    private Long processInstanceId;
    private String state;
    private List<DoDetailsDTO> details;
    private List<DoPaymentDTO> payment;
    private String deliPerson;
    private BigDecimal totalPrice;
    private Boolean isReturn;

    // integration POS
    private String customerCode;
    private String invOrganizationCode;
    private String soTypeCode;
    private String currencyCode;
    private String profitCenterCode;
    private String warehouseStatus; // trạng thái xử lý phiếu xuất kho
    private String invoiceStatus;   // trạng thái xử lý hóa đơn
    private String paymentStatus;   // trạng thái xử lý ar payment
    private String bomStatus;       // trạng thái xử lý bom

    private String warehouseErrors; // lỗi xử lý phiếu xuất kho
    private String invoiceErrors;   // lỗi xử lý hóa đơn
    private String paymentErrors;   // lỗi xử lý thanh toán (AR)
    private String bomErrors;       // lỗi xử lý bom


    public DoHeaderDTO(Instant createDate, Instant modifiedDate, Integer status, String createBy, String updateBy, Long id, String doCode, String doName, Long customerId, Date deliDate, Date deliReqDate, Integer doStage, Long soType, Integer module, Integer funcType, Long refId, Long currencyId, String description, String deliPerson, BigDecimal totalPrice, Integer objectType, Boolean isReturn, Long processInstanceId, String bomStatus, String bomErrors, String warehouseErrors, String paymentErrors, String state, String paymentStatus) {
        this.id = id;
        this.createDate = createDate;
        this.modifiedDate = modifiedDate;
        this.status = status;
        this.createBy = createBy;
        this.updateBy = updateBy;
        this.doCode = doCode;
        this.doName = doName;
        this.customerId = customerId;
        this.deliDate = deliDate;
        this.deliReqDate = deliReqDate;
        this.doStage = doStage;
        this.soType = soType;
        this.module = module;
        this.funcType = funcType;
        this.refId = refId;
        this.currencyId = currencyId;
        this.description = description;
        this.deliPerson = deliPerson;
        this.totalPrice = totalPrice;
        this.objectType = objectType;
        this.isReturn = isReturn;
        this.processInstanceId = processInstanceId;
        this.bomStatus = bomStatus;
        this.bomErrors = bomErrors;
        this.warehouseErrors = warehouseErrors;
        this.paymentErrors = paymentErrors;
        this.state = state;
        this.paymentStatus = paymentStatus;
    }
}
