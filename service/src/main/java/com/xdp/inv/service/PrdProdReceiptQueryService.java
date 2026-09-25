package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdProdReceiptSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Doc dong GR-PROD cap transaction, thay the contract legacy o InvHeader. */
@Service
@RequiredArgsConstructor
public class PrdProdReceiptQueryService {

    private final InvTransactionRepo invTransactionRepo;
    private final InvHeaderRepo invHeaderRepo;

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
        List<PrdProdReceiptLineDTO> lines = invTransactionRepo
                .findProductionProductReceiptLines(
                        context.getCompanyId(), search.getFromDate(),
                        search.getToDate(), search.getItemId());
        if (lines.isEmpty()) {
            return lines;
        }
        Set<String> codes = lines.stream()
                .map(PrdProdReceiptLineDTO::getGrCode)
                .collect(Collectors.toSet());
        Set<String> canceledCodes = invHeaderRepo.findCanceledDocumentCodes(
                context.getCompanyId(), codes);
        if (!CollectionUtils.isEmpty(canceledCodes)) {
            lines.forEach(line -> line.setCanceled(canceledCodes.contains(line.getGrCode())));
        }
        return lines;
    }
}
