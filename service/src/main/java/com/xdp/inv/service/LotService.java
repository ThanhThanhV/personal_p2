package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.LotMasterRequest;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;
    private final ItemTransactionRepo itemTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final CodeGeneratorService codeGeneratorService;


    @Transactional
    public void createLotsFromInvHeader(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        if (!invHeader.getStatus().equals(ApplicationConstants.ENTITY_DRAFT)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.header_approve_not_create_lot);
        }
        removeAllLot(context, invHeaderId);
        List<LotMasterRequest> itemTransactions = itemTransactionRepo.findItemTransactionsWithItemForLot(context.getCompanyId(), invHeader.getId());
        if (itemTransactions.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_item_not_found);
        }
        List<LotMaster> lotMasters = new ArrayList<>();
        itemTransactions.forEach(transaction -> {
            String lotCode = generateCode(context, transaction);
            lotMasters.add(LotMaster.createLotMaster(context, transaction, lotCode));
        });
        lotMasterRepo.saveAll(lotMasters);
    }

    public void removeAllLot(RequestContext context, Long invHeaderId) {
        lotMasterRepo.deleteByHeaderId(context.getCompanyId(), invHeaderId);
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, LotMasterRequest request) {
        try {
            return codeGeneratorService.generateCode(context, "Lot", null, Map.of("TRANSACTION", request.getCode()));
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

}
