package com.xdp.inv.mobile.service;

import com.xdp.inv.mobile.dto.filter.TransferTransactionMobileFilter;
import com.xdp.inv.mobile.dto.response.LotTransactionMobileDTO;
import com.xdp.inv.mobile.dto.response.TransferTransactionMobileResponse;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.integration.MdInventoryCatalog;
import java.util.Set;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransferTransactionService {

    final LotTransactionRepo lotTransactionRepo;
    final MdInventoryCatalog mdCatalog;


    public Page<TransferTransactionMobileResponse> search(RequestContext context, TransferTransactionMobileFilter search, Pageable pageable) {

        Set<Long> keywordItemIds = mdCatalog.itemIdsForSqlLike(context, search.getKeyword(), null);
        if (keywordItemIds.isEmpty()) keywordItemIds = Set.of(-2L);
        Page<String> page = lotTransactionRepo.searchTransferMobileRefCode(context.getCompanyId(),
                search.getKeyword(), keywordItemIds,
                search.getStatus(),
                pageable);

        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        List<LotTransactionMobileDTO> transactions = lotTransactionRepo.findTransferByRefCodeIn(context.getCompanyId(), page.getContent());
        mdCatalog.enrichCatalogRows(context, transactions);

        Map<String, List<LotTransactionMobileDTO>> transactionMap = transactions.stream()
                .collect(Collectors.groupingBy(
                        LotTransactionMobileDTO::getRefCode
                ));

        List<TransferTransactionMobileResponse> responses = page.getContent()
                .stream()
                .map(refCode -> {
                    List<LotTransactionMobileDTO> rows = transactionMap.getOrDefault(
                            refCode,
                            Collections.emptyList()
                    );

                    LotTransactionMobileDTO source = rows.stream()
                            .filter(this::isSource)
                            .findFirst()
                            .orElse(null);

                    LotTransactionMobileDTO destination = rows.stream()
                            .filter(this::isDestination)
                            .findFirst()
                            .orElse(null);

                    return mapToResponse(refCode, source, destination);
                }).toList();

        return new PageImpl<>(responses, pageable, page.getTotalElements());
    }

    private boolean isSource(LotTransactionMobileDTO transaction) {
        return "source".equals(transaction.getRefType());
    }

    private boolean isDestination(LotTransactionMobileDTO transaction) {
        return "target".equals(transaction.getRefType());
    }

    private TransferTransactionMobileResponse mapToResponse(
            String refCode,
            LotTransactionMobileDTO source,
            LotTransactionMobileDTO destination
    ) {
        LotTransactionMobileDTO main =
                source != null ? source : destination;

        TransferTransactionMobileResponse response = new TransferTransactionMobileResponse();

        if (main != null) {
            response.setLotCode(main.getLotCode());
            response.setStatus(main.getStatus());
            response.setDocumentCode(main.getDocumentCode());
            response.setDocumentDate(main.getDocumentDate());
            response.setTransactionDate(main.getTransactionDate());
            response.setCreateBy(main.getCreatedBy());
            response.setTotalAmount(main.getTotalAmount());
        }

        return response;
    }
}
