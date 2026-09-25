package com.xdp.inv.handler.import_data.dto;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;

/**
 * Request dung chung de import nhieu phieu kho trong mot batch.
 *
 * <p>type chon handler nghiep vu; transCode cua tung header van duoc doi chieu
 * voi Master Data de ngan import nham subtype.</p>
 */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(
        name = "InventoryImportRequest",
        description = "Payload import phiếu kho. GI-MATERIAL, GR-MATERIAL và GR-PROD yêu cầu mỗi dòng có "
                + "prdOrdCode, itemCode, quantity và thông tin kho hoặc vị trí; prdOrdId được tự động "
                + "resolve từ MRP và được đối chiếu nếu payload có truyền vào.")
public class ImportRequest {

    @Schema(
            description = "Loại nghiệp vụ import",
            allowableValues = {"GR", "GI", "ADJ-IN", "ADJ-OUT", "TRANSFER", "GI-MATERIAL", "GR-MATERIAL", "GR-PROD"},
            example = "GI-MATERIAL",
            requiredMode = Schema.RequiredMode.REQUIRED)
    String type;

    @ArraySchema(
            minItems = 1,
            arraySchema = @Schema(
                    description = "Danh sách đầu phiếu và các dòng giao dịch cần import",
                    requiredMode = Schema.RequiredMode.REQUIRED),
            schema = @Schema(implementation = InvHeaderDTO.class))
    List<InvHeaderDTO> headers;

}
