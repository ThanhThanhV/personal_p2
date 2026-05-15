package com.xdp.scm_inv.sdk.dto.request;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Collections;
import java.util.List;
import java.util.Set;

@Data
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionRequest<H> {

    @Builder.Default
    boolean showError = false;

    @Builder.Default
    boolean restore = false;

    String type;

    @Builder.Default
    String configWarehouse = ApplicationConstants.WarehouseType.WAREHOUSE.getValue();

    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    @Builder.Default
    List<H> transactions = Collections.emptyList();

}
