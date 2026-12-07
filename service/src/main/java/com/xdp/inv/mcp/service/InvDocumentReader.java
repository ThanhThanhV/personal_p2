package com.xdp.inv.mcp.service;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatDocument.Detail;
import com.xdp.inv.mcp.dto.InvChatDocument.Line;
import com.xdp.inv.mcp.dto.InvChatDocument.Summary;
import com.xdp.inv.mcp.dto.InvChatDocument.Reference;
import com.xdp.inv.mcp.dto.InvChatDocument.Execution;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.repository.InvDocumentLineRepository;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.mcp.support.InvMfeLinkBuilder;
import com.xdp.inv.mcp.utils.InvDocumentUtils;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Snapshot chỉ đọc để kiểm quyền toàn bộ phiếu và đọc trang chi tiết không bị race với sửa phiếu.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvDocumentReader {
    private final InvHeaderRepo headers;
    private final InvDocumentLineRepository lines;
    private final InvMfeLinkBuilder links;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    /** Kiểm site của mọi dòng trong cùng snapshot trước khi trả trang chi tiết; một dòng ngoài quyền chặn cả phiếu. */
    public Detail read(
            RequestContext context,
            String code,
            Set<Long> permittedSites,
            Pageable pageable
    ) {
        InvHeader header = headers.findByCompanyIdAndCode(context.getCompanyId(), code)
                .orElseThrow(InvToolProblem::noMatch);
        if (lines.countOutsideSites(context.getCompanyId(), header.getId(), permittedSites) != 0) {
            throw InvToolProblem.denied();
        }
        Page<InvTransaction> result = lines.findLines(context.getCompanyId(), header.getId(), pageable);
        if (result.getTotalElements() == 0) {
            // Phiếu không có dòng chưa xác định được site, không suy quyền từ mã phiếu hoặc tenant.
            throw InvToolProblem.denied();
        }
        Summary summary = new Summary(header.getCode(), header.getTransaction(), header.getTransType(),
                header.getDocumentNo(), header.getDocumentDate(), header.getTransDate(), header.getStatus(),
                links.build(header.getTransaction(), header.getId(), header.getCode()));
        return new Detail(context.getRequestTime(), summary,
                InvChatPage.of(result.getContent().stream().map(this::line).toList(),
                        result.getNumber(), result.getSize(), result.getTotalElements()),
                new Execution(InvDocumentUtils.postingState(header), Boolean.TRUE.equals(header.getCanceled()),
                        header.getRequestSourceType()), new Reference(header.getRefType(), header.getRefCode(), null));
    }

    private Line line(InvTransaction source) {
        Line row = new Line();
        // Chỉ map field cần thiết; không copy audit của entity sang base DTO.
        row.setItemId(source.getItemId());
        row.setSiteId(source.getSiteId());
        row.setWarehouseId(source.getWarehouseId());
        row.setLocationId(source.getLocationId());
        row.setToSiteId(source.getToSiteId());
        row.setToWarehouseId(source.getToWarehouseId());
        row.setToLocationId(source.getToLocationId());
        row.setQuantity(source.getQuantity());
        row.setUnit(source.getUnit());
        row.setLineId(source.getId());
        row.setReference(new Reference(source.getRefType(), source.getRefHeaderCode(), source.getRefCode()));
        return row;
    }
}
