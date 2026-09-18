package com.xdp.inv.dto.response;

import com.xdp.inv.model.ItemExchangeHistory;

import java.math.BigDecimal;
import java.time.Instant;

public record ItemExchangeHistoryResponse(
        Long id,
        Long itemExchangeId,
        Long itemId,
        String fromUnit,
        String toUnit,
        BigDecimal rate,
        BigDecimal quantityStep,
        Boolean lock,
        ItemExchangeHistory.Source changeSource,
        Integer status,
        String createBy,
        Instant createDate,
        Long version
) {
    public static ItemExchangeHistoryResponse of(ItemExchangeHistory history) {
        return new ItemExchangeHistoryResponse(
                history.getId(),
                history.getItemExchangeId(),
                history.getItemId(),
                history.getFromUnit(),
                history.getToUnit(),
                history.getRate(),
                history.getQuantityStep(),
                history.getLock(),
                history.getChangeSource(),
                history.getStatus(),
                history.getCreateBy(),
                history.getCreateDate(),
                history.getVersion());
    }
}
