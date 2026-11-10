package com.xdp.inv.service;

import com.xdp.inv.repository.PrdInvRefRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdMatIssueSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PrdMatIssueQueryService {

    private final PrdInvRefRepo prdInvRefRepo;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(readOnly = true)
    public List<PrdMatIssueLineDTO> search(RequestContext context, PrdMatIssueSearch search) {
        if (search.getFromDate().isAfter(search.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        List<PrdMatIssueLineDTO> lines = prdInvRefRepo.findMaterialIssueLines(
                context.getCompanyId(), search.getFromDate(), search.getToDate(), search.getItemId());
        if (lines.isEmpty()) {
            return lines;
        }

        mdCatalog.enrichCatalogRows(context, lines);
        Set<Long> transactionIds = lines.stream()
                .map(PrdMatIssueLineDTO::getTransactionId)
                .collect(Collectors.toSet());
        Set<Long> reversedIds = prdInvRefRepo.findReversedOriginalIds(
                context.getCompanyId(), transactionIds);
        lines.forEach(line -> line.setCanceled(reversedIds.contains(line.getTransactionId())));
        return lines;
    }
}
