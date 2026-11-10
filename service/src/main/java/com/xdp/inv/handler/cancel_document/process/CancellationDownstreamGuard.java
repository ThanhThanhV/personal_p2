package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.repository.CancellationDependencyRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Hàng rào fail-closed cho biến động mà cancel_document không được phép replay. */
@Service
@RequiredArgsConstructor
public class CancellationDownstreamGuard {
    private final CancellationDependencyRepo dependencyRepo;
    private final MdInventoryCatalog mdCatalog;

    /**
     * GR/GI thông thường phía sau vẫn được planner replay. TRANSFER V2 và ADJ
     * thay đổi đồng thời chuỗi lô, kho và/hoặc WAC nên phải được hoàn tác trước.
     */
    public void validateGi(RequestContext context, CancellationSourceData source) {
        Set<String> sourceCodes = new LinkedHashSet<>();
        for (InvHeaderDTO header : source.headers().values()) {
            String code = ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                    .equals(header.getRefType()) ? header.getRefCode() : header.getCode();
            if (code != null && !code.isBlank()) sourceCodes.add(code);
        }
        if (sourceCodes.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_required_ref_code);
        }
        CancellationBlockingMovement blocking = dependencyRepo
                .findUnsafeGiDownstreamMovements(context.getCompanyId(), sourceCodes)
                .stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (blocking == null) {
            return;
        }
        ItemDTO item = blocking.getItemId() == null ? null
                : mdCatalog.itemsByIds(context, Set.of(blocking.getItemId())).get(blocking.getItemId());
        SiteDTO site = blocking.getSiteId() == null ? null
                : mdCatalog.sitesByIds(context, Set.of(blocking.getSiteId())).get(blocking.getSiteId());
        throw new BusinessException(
                ApplicationConstants.ValidationCode
                        .inv_header_validate_cancel_document_downstream_inventory_movement,
                String.join(", ", sourceCodes),
                Objects.toString(blocking.getHeaderCode(), "-"),
                Objects.toString(blocking.getTransactionType(), "-"),
                Objects.toString(blocking.getTransType(), "-"),
                Objects.toString(blocking.getTransDate(), "-"),
                Objects.toString(item == null ? null : item.getCode(), "-"),
                Objects.toString(site == null ? null : site.getCode(), "-"));
    }
}
