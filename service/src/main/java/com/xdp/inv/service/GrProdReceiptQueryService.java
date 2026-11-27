package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.search.GrProdReceiptSearch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-09", forRemoval = true)
public class GrProdReceiptQueryService {

    private final InvHeaderRepo invHeaderRepo;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(readOnly = true)
    public List<GrProdReceiptLineDTO> search(RequestContext context, GrProdReceiptSearch search) {
        List<GrProdReceiptLineDTO> lines = invHeaderRepo.findGrProdReceiptLines(
                context.getCompanyId(), search.getFromDate(), search.getToDate());
        if (lines.isEmpty()) {
            return lines;
        }

        mdCatalog.enrichCatalogRows(context, lines);

        Set<String> grCodes = lines.stream().map(GrProdReceiptLineDTO::getGrCode).collect(Collectors.toSet());
        Set<String> canceledCodes = invHeaderRepo.findCanceledDocumentCodes(context.getCompanyId(), grCodes);
        if (CollectionUtils.isEmpty(canceledCodes)) {
            return lines;
        }
        lines.forEach(line -> line.setCanceled(canceledCodes.contains(line.getGrCode())));
        return lines;
    }
}
