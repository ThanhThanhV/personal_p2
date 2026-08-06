package com.xdp.inv.model.pos;

import com.xdp.scm_inv.sdk.dto.pos.DoDetailsDTO;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.MapperUtils;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Column;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "do_details", indexes = {
        @Index(name = "do_details_ref_idx", columnList = "companyId,itemId")
})
public class DoDetails extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    private Long id;
    private Long itemId;
    private String itemCode;
    private Long centerId;
    private Long invOrganizationId;
    private Long convertUnitId;
    private String convertUnitCode;
    private Boolean gift;
    @Column(precision = 38, scale = 6)
    private BigDecimal itemConvertUnitQuantity; // so luong quy doi
    @Column(precision = 38, scale = 6)
    private BigDecimal quantity;
    @Column(precision = 38, scale = 6)
    private BigDecimal discount; // chiet khau %
    @Column(precision = 38, scale = 6)
    private BigDecimal discountAmt;
    @Column(precision = 38, scale = 6)
    private BigDecimal unitPrice;
    @Column(precision = 38, scale = 6)
    private BigDecimal price;
    private Long taxId;
    private String taxCode;
    @Column(precision = 38, scale = 6)
    private BigDecimal taxAmount;
    @Column(precision = 38, scale = 6)
    private BigDecimal totalPrice;
    private Long doId;
    private Long lotId;
    private Long lotItemId; // Lo
    private Long positionId; // Vi tri luu kho
    private Long valuationClassId; // mã định khoản
    private Long profitCenter; // segmentId
    @Column(precision = 38, scale = 6)
    private BigDecimal totalPriceFromTax;
    private Integer indexItem;
    @Column(precision = 38, scale = 6)
    private BigDecimal costPrice;
    @Column(precision = 38, scale = 6)
    private BigDecimal costAmt;
    private Long invOrgId; // kho chính
    private Long storeInvOrgId; // khu vực lưu trữ
    private Long segmentValueId; // trung tam luu tru

    private String warehouseError; // lỗi luồng xuất kho
    private String invoiceError;   // lỗi luồng hóa đơn
    private String paymentError;   // lỗi luồng thanh toán (AR)
    private String bomError;       // lỗi luồng BOM/work order

    public static DoDetails of(Long cid, String uid, DoDetailsDTO doDetailsDTO) {
        DoDetails doDetails = DoDetails.builder()
                .itemId(doDetailsDTO.getItemId())
                .itemCode(doDetailsDTO.getItemCode())
                .centerId(doDetailsDTO.getCenterId())
                .invOrganizationId(doDetailsDTO.getInvOrganizationId())
                .convertUnitId(doDetailsDTO.getConvertUnitId())
                .convertUnitCode(doDetailsDTO.getConvertUnitCode())
                .gift(doDetailsDTO.getGift())
                .quantity(doDetailsDTO.getQuantity())
                .discount(doDetailsDTO.getDiscount())
                .discountAmt(doDetailsDTO.getDiscountAmt())
                .taxAmount(doDetailsDTO.getTaxAmount())
                .unitPrice(doDetailsDTO.getUnitPrice())
                .price(doDetailsDTO.getPrice())
                .taxId(doDetailsDTO.getTaxId())
                .taxCode(doDetailsDTO.getTaxCode())
                .warehouseError(doDetailsDTO.getWarehouseError())
                .invoiceError(doDetailsDTO.getInvoiceError())
                .paymentError(doDetailsDTO.getPaymentError())
                .bomError(doDetailsDTO.getBomError())
                .totalPrice(doDetailsDTO.getTotalPrice())
                .doId(doDetailsDTO.getDoId())
                .invOrgId(doDetailsDTO.getInvOrgId())
                .storeInvOrgId(doDetailsDTO.getStoreInvOrgId())
                .segmentValueId(doDetailsDTO.getSegmentValueId())
                .lotId(doDetailsDTO.getLotId())
                .lotItemId(doDetailsDTO.getLotItemId())
                .positionId(doDetailsDTO.getPositionId())
                .valuationClassId(doDetailsDTO.getValuationClassId())
                .totalPriceFromTax(doDetailsDTO.getTotalPriceFromTax())
                .profitCenter(doDetailsDTO.getProfitCenter())
                .indexItem(doDetailsDTO.getIndexItem())
                .itemConvertUnitQuantity(doDetailsDTO.getItemConvertUnitQuantity())
                .build();
        doDetails.setCompanyId(cid);
        doDetails.setCreateBy(uid);
        return doDetails;
    }

    public static DoDetailsDTO toDTOEntity(DoDetails doDetails) {
        DoDetailsDTO doDetailsDTO = new DoDetailsDTO();
        MapperUtils.copy(doDetails, doDetailsDTO);
        return doDetailsDTO;
    }

    public DoDetailsDTO toDTO() {
        return toDTOEntity(this);
    }

    public static List<DoDetailsDTO> toDTOs(List<DoDetails> doDetails) {
        return doDetails.stream().map(DoDetails::toDTO).collect(Collectors.toList());
    }

}
