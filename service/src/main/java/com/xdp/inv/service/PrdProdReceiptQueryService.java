package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.PrdInvRefRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdProdReceiptSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Doc dong GR-PROD cap transaction, thay the contract legacy o InvHeader. */
@Service
@RequiredArgsConstructor
@Slf4j
public class PrdProdReceiptQueryService {

    private final PrdInvRefRepo prdInvRefRepo;
    private final InvHeaderRepo invHeaderRepo;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(readOnly = true)
    public List<PrdProdReceiptLineDTO> search(
            RequestContext context,
            PrdProdReceiptSearch search
    ) {
        if (search == null
                || search.getFromDate() == null
                || search.getToDate() == null
                || search.getFromDate().isAfter(search.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        List<PrdProdReceiptLineDTO> lines = invHeaderRepo
                .findPrdProdReceipts(
                        context.getCompanyId(), search.getFromDate(),
                        search.getToDate(), search.getItemId());
        log.info("process PrdProdReceiptQueryService search total lines: {}", lines.size());
        if (lines.isEmpty()) {
            return lines;
        }
        mdCatalog.enrichCatalogRows(context, lines);

        Set<Long> transactionIds = lines.stream()
                .map(PrdProdReceiptLineDTO::getTransactionId)
                .collect(Collectors.toSet());
        Set<Long> reversedIds = prdInvRefRepo.findReversedOriginalIds(
                context.getCompanyId(), transactionIds);
        lines.forEach(line -> line.setCanceled(reversedIds.contains(line.getTransactionId())));
        return lines;
    }
}
