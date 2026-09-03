package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Collections;
import java.util.List;
import java.util.Set;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionRequest<H> {

    @Builder.Default
    @Schema(description = "Show error")
    boolean showError = false;

    @Builder.Default
    @Schema(description = "Restore")
    boolean restore = false;

    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    @Builder.Default
    String configWarehouse = ApplicationConstants.WarehouseType.WAREHOUSE.getValue();

    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    @Builder.Default
    List<H> transactions = Collections.emptyList();

    /** Snapshot tai khoan cap la ACTIVE cua request cha (neu da preload). */
    Set<String> postableAccountCodes;

}
