package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Adapter cho batch cũ; mọi SQL ghi header thuộc InvHeaderWriter.
 */
@Service
@RequiredArgsConstructor
public class InvHeaderCustomRepo {
    private final InvHeaderWriter headerWriter;

    public void processSave(Connection connection, RequestContext context, InvHeaderDTO header) {
        if (header != null) headerWriter.saveAll(connection, context, List.of(header));
    }

    public void processSaveAll(Connection connection, RequestContext context, List<InvHeaderDTO> headers) {
        headerWriter.saveAll(connection, context, headers);
    }

    /**
     * Sync thủ công: đọc tổng sau chi tiết rồi ghi toàn bộ header và tổng trong cùng lần lưu.
     */
    public void processSaveWithTotals(Connection connection, RequestContext context, InvHeaderDTO header) {
        if (header == null) return;
        calculateTotals(connection, context, List.of(header));
        processSave(connection, context, header);
    }

    /**
     * Import: tính tổng theo batch, mỗi header chỉ có một INSERT/UPDATE chứa cả total_amount.
     */
    public void processSaveAllWithTotals(Connection connection, RequestContext context, List<InvHeaderDTO> headers) {
        if (headers == null || headers.isEmpty()) return;
        calculateTotals(connection, context, headers);
        processSaveAll(connection, context, headers);
    }

    public void calculateTotals(Connection connection, RequestContext context, List<InvHeaderDTO> headers) {
        Set<Long> ids = headers.stream().map(InvHeaderDTO::getId).collect(Collectors.toSet());
        Map<Long, BigDecimal> totals = headerWriter.totals(connection, context, ids);
        headers.forEach(header -> header.setTotalAmount(totals.get(header.getId())));
    }

    /**
     * Chỉ tính vào snapshot; caller tạo/sửa phiếu chịu trách nhiệm ghi header cuối.
     */
    public void calculateAmount(Connection connection, RequestContext context, InvHeader header) {
        headerWriter.calculateTotal(connection, context, header);
    }

    public void updateFields(Connection connection, RequestContext context, Object header, Map<String, Object> fields) {
        headerWriter.patch(connection, context, MapUtils.getField(header, "id"), MapUtils.getField(header, "version"), fields);
    }

    public void updateStatus(Connection connection, RequestContext context, InvHeaderDTO header) {
        updateFields(connection, context, header, Map.of("status", header.getStatus()));
    }

    public void updateAmountAndStatus(Connection connection, RequestContext context, InvHeader header) {
        updateFields(connection, context, header, Map.of("total_amount", header.getTotalAmount(), "status", header.getStatus()));
    }
}
