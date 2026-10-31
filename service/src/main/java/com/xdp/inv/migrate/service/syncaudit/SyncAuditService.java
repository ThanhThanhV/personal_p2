package com.xdp.inv.migrate.service.syncaudit;

import com.xdp.inv.migrate.dto.syncaudit.SyncAuditSearchRequest;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** Use case chỉ đọc; không retry, sửa marker PO, duyệt phiếu hoặc thay dữ liệu nguồn. */
@Service
@RequiredArgsConstructor
public class SyncAuditService {

    private final SyncAuditRepository repository;

    @Transactional(readOnly = true)
    public Map<String, Object> search(RequestContext context, SyncAuditSearchRequest request) {
        SyncAuditSearchRequest filter = request == null ? new SyncAuditSearchRequest() : request;
        return repository.search(SyncAuditFilters.bindings(context.getCompanyId(), filter, false), false);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> history(RequestContext context, SyncAuditSearchRequest request) {
        SyncAuditSearchRequest filter = request == null ? new SyncAuditSearchRequest() : request;
        return repository.search(SyncAuditFilters.bindings(context.getCompanyId(), filter, true), true);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> types(RequestContext context, int page, int size) {
        SyncAuditSearchRequest filter = SyncAuditSearchRequest.builder().page(page).size(size).build();
        return repository.types(SyncAuditFilters.bindings(context.getCompanyId(), filter, false));
    }
}
