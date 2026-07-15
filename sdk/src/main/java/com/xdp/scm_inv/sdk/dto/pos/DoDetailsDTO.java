package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class DoDetailsDTO extends XDPBaseDTO {

    private Long id;
    private Long itemId;
    private Long centerId;
    private Long invOrgId; // khu vục luw
    private Long storeInvOrgId; // khu vực lưu trữ
    private Long invOrganizationId;
    private Long segmentValueId;
    private BigDecimal itemConvertUnitQuantity; // so luong quy doi
    private Long convertUnitId;
    private Boolean gift;
    private BigDecimal quantity;
    private BigDecimal discount;
    private BigDecimal unitPrice;
    private BigDecimal discountAmt;
    private BigDecimal price;
    private Long taxId;
    private BigDecimal totalPrice;
    private Long doId;
    private Long lotId;
    private Long lotItemId; // Lo
    private Long positionId; // Vi tri luu kho
    private Long valuationClassId; // mã định khoản
    private BigDecimal totalPriceFromTax;
    private Integer indexItem;
    private Long profitCenter; // segmentId

    // integration POS
    private String itemCode;
    private String lotCode;
    private String invOrganizationCode;
    private String convertUnitCode;
    private String taxCode;
    private BigDecimal taxAmount;
    private String profitCenterCode;
    private String detailError;
    private String warehouseError; // lỗi luồng xuất kho
    private String invoiceError;   // lỗi luồng hóa đơn
    private String paymentError;   // lỗi luồng thanh toán (AR)
    private String bomError;       // lỗi luồng BOM/work order


}
