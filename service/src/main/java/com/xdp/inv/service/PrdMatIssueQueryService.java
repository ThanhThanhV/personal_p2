package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdMatIssueSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PrdMatIssueQueryService {

    private final InvTransactionRepo invTransactionRepo;
    private final InvHeaderRepo invHeaderRepo;

    @Transactional(readOnly = true)
    public List<PrdMatIssueLineDTO> search(RequestContext context, PrdMatIssueSearch search) {
        if (search.getFromDate().isAfter(search.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        List<PrdMatIssueLineDTO> lines = invTransactionRepo.findProductionMaterialIssueLines(
                context.getCompanyId(), search.getFromDate(), search.getToDate(), search.getItemId());
        if (lines.isEmpty()) {
            return lines;
        }

        Set<String> giCodes = lines.stream()
                .map(PrdMatIssueLineDTO::getGiCode)
                .collect(Collectors.toSet());
        Set<String> canceledCodes = invHeaderRepo.findCanceledDocumentCodes(context.getCompanyId(), giCodes);
        if (!CollectionUtils.isEmpty(canceledCodes)) {
            lines.forEach(line -> line.setCanceled(canceledCodes.contains(line.getGiCode())));
        }
        return lines;
    }
}
