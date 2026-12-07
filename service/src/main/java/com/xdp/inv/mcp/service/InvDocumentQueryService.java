package com.xdp.inv.mcp.service;

import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatDocument.Detail;
import com.xdp.inv.mcp.dto.InvChatDocument.Summary;
import com.xdp.inv.mcp.dto.InvChatDocument.WorkScope;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.mcp.support.InvMfeLinkBuilder;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.inv.mcp.utils.InvDocumentUtils;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Adapter tra chứng từ cho MCP, tái sử dụng search nghiệp vụ và reader snapshot riêng.
 * Metadata danh mục được nạp batch sau transaction đọc chi tiết.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvDocumentQueryService {
    private final InvQueryScope scopes;
    private final InvHeaderService documents;
    private final InvDocumentReader reader;
    private final MdInventoryCatalog catalog;
    private final InvMfeLinkBuilder links;

    /**
     * Tìm tóm tắt theo ngày chứng từ inclusive. Không có keyword thì bắt buộc kỳ lịch sử có giới hạn.
     */
    public InvChatPage<Summary> search(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            String keyword,
            String transaction,
            Set<Integer> statuses,
            String from,
            String to,
            boolean onlyCreatedByMe,
            WorkScope workScope,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        String query = InvToolInputUtils.text(keyword, false);
        Instant fromDate = InvToolInputUtils.instant(from);
        Instant toDate = InvToolInputUtils.instant(to);
        InvToolInputUtils.inclusiveRange(fromDate, toDate);
        if (query == null || fromDate != null && toDate != null) {
            InvToolInputUtils.historyRange(fromDate, toDate);
        }
        int statusWork = InvDocumentUtils.statusWork(workScope, onlyCreatedByMe);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        InvHeaderSearch filter = new InvHeaderSearch();
        filter.setKeyword(query);
        filter.setSiteIds(scope.siteIds());
        filter.setWarehouseIds(scope.warehouseIds());
        filter.setFromDocumentDate(fromDate);
        filter.setToDocumentDate(toDate);
        filter.setStatusWork(statusWork);
        String type = InvToolInputUtils.text(transaction, false);
        if (type != null) {
            filter.setTransactions(Set.of(type.toUpperCase(Locale.ROOT)));
        }
        if (statuses != null && !statuses.isEmpty()) {
            if (statuses.size() > InvMcpConstants.Limits.MAX_CODES || statuses.stream().anyMatch(status ->
                    status == null || !ApplicationConstants.LIST_STATUS_WORKFLOW.contains(status))) {
                throw InvToolProblem.invalid();
            }
            filter.setStatuses(Set.copyOf(statuses));
        }
        if (onlyCreatedByMe) {
            filter.setCreators(Set.of(context.getRequester()));
        }
        Page<InvHeaderDTO> result = documents.search(context, filter, paging);
        return InvChatPage.of(result.getContent().stream().map(row -> Summary.from(row).withMfeLink(
                        links.build(row.getTransaction(), row.getId(), row.getCode()))).toList(), result.getNumber(),
                result.getSize(), result.getTotalElements());
    }

    /**
     * Đọc trang dòng của mã phiếu chính xác sau kiểm quyền toàn phiếu, rồi bổ sung nhãn nguồn/đích theo batch.
     */
    public Detail detail(
            RequestContext context,
            Set<String> siteCodes,
            String documentCode,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        String code = InvToolInputUtils.code(documentCode);
        Scope scope = scopes.resolve(context, siteCodes, Set.of());
        Detail detail = reader.read(context, code, scope.siteIds(), paging);
        // Nạp metadata MD theo lô sau khi transaction DB đã đóng, không HTTP theo từng dòng.
        catalog.enrichDimensions(context, detail.lines().content());
        return detail;
    }
}
