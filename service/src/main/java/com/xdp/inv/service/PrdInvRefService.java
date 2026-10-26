package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.PrdInvRef;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.PrdInvRefRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Ghi so lien ket MRP - Inventory sau khi chung tu kho duoc post thanh cong.
 */
@Service
@RequiredArgsConstructor
public class PrdInvRefService {

    private static final Set<String> SUPPORTED_TYPES = Set.of(
            ApplicationConstants.TransactionType.GI_MATERIAL.getValue(),
            ApplicationConstants.TransactionType.GR_MATERIAL.getValue(),
            ApplicationConstants.TransactionType.GR_PROD.getValue());

    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final PrdInvRefRepo prdInvRefRepo;

    /**
     * Ghi ledger trong cung transaction voi cap nhat ton kho.
     *
     * <p>ID ledger bang ID inv_transaction nen retry phe duyet khong sinh dong
     * trung. DOCUMENT-CANCEL bat buoc tim thay dong ledger goc truoc khi ghi
     * dong dao de bao cao va commitment khong bi lech.</p>
     */
    @Transactional
    public void recordApproved(RequestContext context, InvHeaderDTO headerDTO) {
        if (headerDTO == null || !SUPPORTED_TYPES.contains(headerDTO.getTransType())) {
            return;
        }

        // POS/BOM ghi header cuối luồng; ledger dùng snapshot đã chốt của phiếu mới.
        InvHeader header;
        if (headerDTO.isNew()) {
            header = new InvHeader();
            BeanUtils.copyProperties(headerDTO, header);
            header.setCompanyId(context.getCompanyId());
        } else {
            header = invHeaderRepo.findByCompanyIdAndId(
                            context.getCompanyId(), headerDTO.getId())
                    .orElseThrow(() -> new BusinessException(
                            ApplicationConstants.ValidationCode.prd_inv_ref_header_not_found,
                            headerDTO.getId()));
        }
        List<InvTransaction> transactions = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), header.getId())
                .toList();
        List<InvTransaction> productionTransactions = transactions.stream()
                .filter(transaction -> transaction.getPrdOrdId() != null)
                .toList();
        if (productionTransactions.isEmpty()) {
            return;
        }

        boolean reversal = ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equals(header.getRefType());
        Set<Long> transactionIds = productionTransactions.stream()
                .map(InvTransaction::getId)
                .collect(java.util.stream.Collectors.toSet());
        Set<Long> existingIds = prdInvRefRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), transactionIds)
                .stream()
                .map(PrdInvRef::getId)
                .collect(java.util.stream.Collectors.toCollection(HashSet::new));

        if (reversal) {
            Set<Long> originalIds = productionTransactions.stream()
                    .map(InvTransaction::getRefId)
                    .collect(java.util.stream.Collectors.toSet());
            if (originalIds.contains(null)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.prd_inv_ref_original_not_found,
                        header.getCode(), null);
            }
            Map<Long, PrdInvRef> originalsById = prdInvRefRepo
                    .findAllByCompanyIdAndIdIn(context.getCompanyId(), originalIds)
                    .stream()
                    .collect(java.util.stream.Collectors.toMap(PrdInvRef::getId, row -> row));
            productionTransactions.forEach(transaction -> {
                PrdInvRef original = originalsById.get(transaction.getRefId());
                boolean validOriginal = original != null
                        && PrdInvRef.NORMAL.equals(original.getEntryType())
                        && Objects.equals(original.getPrdOrdId(), transaction.getPrdOrdId())
                        && Objects.equals(original.getItemId(), transaction.getItemId())
                        && Objects.equals(original.getTransType(), header.getTransType());
                if (!validOriginal) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.prd_inv_ref_original_not_found,
                            header.getCode(), transaction.getRefId());
                }
            });
        }

        List<PrdInvRef> rows = productionTransactions.stream()
                .filter(transaction -> !existingIds.contains(transaction.getId()))
                .map(transaction -> PrdInvRef.approved(
                        context, header, transaction, reversal))
                .toList();
        if (!rows.isEmpty()) {
            prdInvRefRepo.saveAll(rows);
        }
    }
}
