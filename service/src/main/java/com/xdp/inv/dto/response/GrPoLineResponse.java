package com.xdp.inv.dto.response;

import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "So luong theo don vi dong GR, availableQuantity bao gom phan cua chinh phieu dang sua")
public record GrPoLineResponse(GrTransactionDTO source, BigDecimal usedQuantity,
                               BigDecimal draftQuantity, BigDecimal ownQuantity,
                               BigDecimal availableQuantity) { }
