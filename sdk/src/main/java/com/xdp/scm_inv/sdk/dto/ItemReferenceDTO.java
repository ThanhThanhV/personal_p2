package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

/** Bo ba dinh danh vat tu dung chung cho response can hien thi truc tiep. */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PROTECTED)
@Schema(name = "ItemReferenceDTO", description = "Thông tin định danh vật tư/hàng hóa")
public class ItemReferenceDTO extends XDPBaseDTO {

    @Schema(description = "ID vật tư/hàng hóa", example = "101")
    Long itemId;

    @Schema(description = "Mã vật tư/hàng hóa", example = "PHONE-001")
    String itemCode;

    @Schema(description = "Tên vật tư/hàng hóa", example = "Điện thoại A")
    String itemName;
}
