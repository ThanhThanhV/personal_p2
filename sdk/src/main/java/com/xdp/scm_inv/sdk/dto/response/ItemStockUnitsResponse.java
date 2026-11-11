package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.util.List;
import java.util.Map;

/** Kết quả tra hàng có số liệu đơn vị tồn do Inventory tổng hợp. */
@Getter
@Setter
@NoArgsConstructor
@SuperBuilder
public class ItemStockUnitsResponse extends ItemDTO {

    private List<Map<String, Object>> stockUnits;

    public static ItemStockUnitsResponse from(ItemSuggestResponse row) {
        return ItemStockUnitsResponse.builder()
                .id(row.getId()).code(row.getCode()).name(row.getName()).unit(row.getUnit()).status(row.getStatus())
                .itemNameXML(row.getItemNameXML())
                .lotManaged(Boolean.TRUE.equals(row.getLotManaged()))
                .useManualLot(Boolean.TRUE.equals(row.getUseManualLot()))
                .serialRequired(Boolean.TRUE.equals(row.getSerialRequired()))
                .serialSupplierRequired(Boolean.TRUE.equals(row.getSerialSupplierRequired()))
                .expiryManaged(row.getExpiryManaged()).expiryCalculationMethod(row.getExpiryCalculationMethod())
                .expiryDays(row.getExpiryDays()).expiryPolicyVersion(row.getExpiryPolicyVersion())
                .stockUnits(StringUtils.parseToList(row.getStockUnits()))
                .build();
    }
}
