package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.search.GiProdIssueSearch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Doi xung {@link GrProdReceiptQueryService} nhung cho chieu xuat kho NVL san xuat (GI-PROD) -
 * nguon cho RPT-04 "Bao cao xuat kho NVL theo LSX" (SCR-GT-25) ben cum Gia thanh mrp-service.
 */
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-09", forRemoval = true)
public class GiProdIssueQueryService {

    private final InvHeaderRepo invHeaderRepo;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(readOnly = true)
    public List<GiProdIssueLineDTO> search(RequestContext context, GiProdIssueSearch search) {
        List<GiProdIssueLineDTO> lines = invHeaderRepo.findGiProdIssueLines(
                context.getCompanyId(), search.getFromDate(), search.getToDate(), search.getItemId());
        if (lines.isEmpty()) {
            return lines;
        }

        mdCatalog.enrichCatalogRows(context, lines);

        Set<String> giCodes = lines.stream().map(GiProdIssueLineDTO::getGiCode).collect(Collectors.toSet());
        Set<String> canceledCodes = invHeaderRepo.findCanceledDocumentCodes(context.getCompanyId(), giCodes);
        if (CollectionUtils.isEmpty(canceledCodes)) {
            return lines;
        }
        lines.forEach(line -> line.setCanceled(canceledCodes.contains(line.getGiCode())));
        return lines;
    }
}
