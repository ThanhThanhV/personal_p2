package com.xdp.inv.dto.integration;

import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * Compatibility DTO for scm-po-sdk 4.0.3, whose RefUsagePoDTO does not yet
 * expose targetItemId although the PO API contract consumes the ID field.
 */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
public class RefUsagePoIdDTO extends RefUsagePoDTO {
    private Long targetItemId;
}
