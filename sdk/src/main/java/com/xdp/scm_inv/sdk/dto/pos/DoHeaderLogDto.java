package com.xdp.scm_inv.sdk.dto.pos;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class DoHeaderLogDto extends XDPBaseDTO {
    private Long id;
    private String doCode;
    private String doName;
    private Long customerId;
    private Date deliDate;
    private String billId;
    private Date deliReqDate;
    private Integer doStage;
    private String type;
    private Long soType;
    private Integer module;
    private Integer funcType;
    private Long refId;
    private Long currencyId;
    private String paymentMethodCode;
    private String accountNumber;
    private String description;
    private BigDecimal totalPrice;
    private Long centerId;
    private Integer objectType;
    private Boolean isReturn;
    private Long processInstanceId;
    private String state;
    private Long segmentValueId;
    private Date invoiceDate;
    private String invoiceSym;
    private Long invoiceNum;

    private String requestId; // UUID để track unique request
    private List<DoDetailsDTO> detailsData; // JSON string của List<DoDetailsDTO>
    private List<DoPaymentDTO> paymentData; // JSON string của List<DoPaymentDTO>
    private String processingStatus;
    private Long doHeaderId; // ID của DoHeader được tạo thành công
    private String errorMessage;
}
