package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialDetailsResponse", description = "Chi tiết tồn hiện tại và lịch sử giao dịch của một serial")
public class SerialDetailsResponse extends XDPBaseDTO {

    @Schema(description = "ID master serial")
    Long serialId;

    @Schema(description = "Mã serial chuẩn")
    String serialCode;

    @Schema(description = "Mã serial gốc do nhà cung cấp gửi")
    String supplierSerialCode;

    @Schema(description = "ID vật tư/hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư/hàng hóa")
    String itemName;

    @Schema(description = "Nguồn tạo mã", allowableValues = {"system", "supplier"})
    String sourceType;

    @Schema(description = "Trạng thái master", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"})
    String masterState;

    @Schema(description = "Trạng thái nghiệp vụ tổng hợp")
    String lifecycleStatus;

    @Schema(description = "Serial hiện đang có trong kho")
    boolean inStock;

    @Schema(description = "Serial đang được một phiếu giảm tồn hoặc điều chuyển giữ")
    boolean reserved;

    @Schema(description = "Dữ liệu ba bảng serial đang nhất quán")
    boolean dataValid;

    @Schema(description = "Vị trí tồn hiện tại; null khi serial không còn trong kho")
    SerialInventoryResponse inventory;

    @Schema(description = "Lịch sử giao dịch của serial, mới nhất trước")
    List<SerialTransactionResponse> transactionSerials;
}
