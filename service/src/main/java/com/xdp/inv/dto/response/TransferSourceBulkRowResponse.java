package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Summary tồn nguồn của một dòng TRANSFER trong bulk response")
public class TransferSourceBulkRowResponse {

    @Schema(description = "Vị trí dòng trong request, bắt đầu từ 0")
    Integer rowIndex;

    @Schema(description = "Khóa tạm của dòng giao dịch do UI truyền vào")
    Long checkId;

    @Schema(description = "Dòng có tham chiếu và đơn vị hợp lệ")
    Boolean valid;

    @Builder.Default
    @Schema(description = "Danh sách lỗi của riêng dòng; rỗng nghĩa là hợp lệ")
    List<InfoMessageDTO> infoMessages = List.of();

    Long itemId;
    String itemCode;
    String itemName;
    Boolean lotManaged;
    Boolean lotSelectionRequired;
    String pricingMethod;

    Long siteId;
    String siteCode;
    Long warehouseId;
    String warehouseCode;
    Long locationId;
    String locationCode;

    String baseUnit;
    String selectedUnit;

    Integer lotCount;
    BigDecimal lotAvailableBeforePendingBase;
    BigDecimal pendingTransferBase;
    BigDecimal lotAvailableBase;

    BigDecimal warehouseOnHandBase;
    BigDecimal warehouseAllocatedBase;
    BigDecimal warehouseAllocatedSoBase;
    BigDecimal warehouseAllocatedGiBase;
    BigDecimal warehouseHeldBase;
    BigDecimal warehouseAvailableBase;
    BigDecimal warehouseAvailableAfterPendingBase;
    BigDecimal transferableAvailableBase;

    BigDecimal lotAvailableBeforePending;
    BigDecimal lotAvailable;
    BigDecimal pendingTransfer;
    BigDecimal warehouseOnHand;
    BigDecimal warehouseAllocated;
    BigDecimal warehouseAllocatedSo;
    BigDecimal warehouseAllocatedGi;
    BigDecimal warehouseHeld;
    BigDecimal warehouseAvailable;
    BigDecimal warehouseAvailableAfterPending;
    BigDecimal transferableAvailable;
}
