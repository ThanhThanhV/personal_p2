package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.ApplicationConstants.AccountType;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class InvAccountingService {

    final InvAccountingRepo invAccountingRepo;
    final InvTransactionRepo invTransactionRepo;

    final TransactionTypeSharedService transactionTypeSharedService;

    /**
     * Tạo mới InvAccounting
     */
    @Transactional
    public InvAccounting create(RequestContext context, Long invTransactionId, InvAccountingDTO dto) {
        validate(dto);
        InvTransaction invTransaction = validateInvTransaction(context, invTransactionId);
        dto.setInvTransactionId(invTransaction.getId());
        InvAccounting invAccounting = InvAccounting.of(context, dto);
        return invAccountingRepo.save(invAccounting);
    }

    /**
     * Tạo nhiều InvAccounting cùng lúc
     */
    @Transactional
    public List<InvAccounting> createOrUpdateBatch(RequestContext context, InvTransaction invTransaction, List<InvAccountingDTO> DTOs) {
        Map<String, InvAccounting> mapper = invAccountingRepo.findByHash(context.getCompanyId(), invTransaction.getId()).collect(Collectors.toMap(InvAccounting::getHash, item -> item));
        List<InvAccounting> accounts = new ArrayList<>();
        Set<String> hashInUse = new HashSet<>();
        DTOs.forEach(dto -> {
            dto.setInvTransactionId(invTransaction.getId());
            // Update
            if (mapper.containsKey(dto.getHash(context.getCompanyId()))) {
                InvAccounting exits = mapper.get(dto.getHash(context.getCompanyId()));
                exits.update(context, dto);
                hashInUse.add(exits.getHash());
                accounts.add(exits);
                // create
            } else {
                validate(dto);
                dto.setInvTransactionId(invTransaction.getId());
                InvAccounting insert = InvAccounting.of(context, dto);
                accounts.add(insert);
                hashInUse.add(insert.getHash());
            }
        });
        List<InvAccounting> saved = invAccountingRepo.saveAll(accounts);
        mapper.keySet().removeAll(hashInUse);
        invAccountingRepo.deleteAll(mapper.values());
        return saved;
    }

    /**
     * Tạo nhiều InvAccounting cùng lúc
     */
    @Transactional
    public List<InvAccounting> createBatch(RequestContext context, Long invTransactionId, List<InvAccountingDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_list_empty);
        }
        validateInvTransaction(context, invTransactionId);
        List<InvAccounting> accounts = new ArrayList<>();
        // Validate tất cả requests
        for (InvAccountingDTO dto : DTOs) {
            validate(dto);
            dto.setInvTransactionId(invTransactionId);
            accounts.add(InvAccounting.of(context, dto));
        }
        return invAccountingRepo.saveAll(accounts);
    }

    /**
     * Cập nhật InvAccounting
     */
    @Transactional
    public InvAccounting update(RequestContext context, Long id, InvAccountingDTO dto) {
        InvAccounting invAccounting = findById(context, id);
        validate(dto);
        if (!invAccounting.getInvTransactionId().equals(dto.getInvTransactionId())) {
            validateInvTransaction(context, dto.getInvTransactionId());
        }
        invAccounting.update(context, dto);
        return invAccountingRepo.save(invAccounting);
    }

    @Transactional
    public void processInvAccounting(
            RequestContext context, InvHeader invHeader,
            List<InvTransaction> invTransactions,
            Map<Long, Item> itemByMap
    ) {
        String transCode = invHeader.getTransCode();
        String transaction = invHeader.getTransaction();
        Long companyId = context.getCompanyId();

        Set<Long> invTransactionIds = new HashSet<>();

        // Xác định loại tài khoản (credit/debit)
        boolean isCreditAccount = false;

        switch (ApplicationConstants.TransactionType.fromValue(transaction)) {
            case GR -> isCreditAccount = true;
            case ADJ -> {
                if (StringUtils.startsWith(transCode, "IN")) {
                    isCreditAccount = true;
                }
            }
        }

        // Lay thong tin Loai giao dich
        TransactionTypeDTO transactionTypeDTO = transactionTypeSharedService
                .getList(companyId, context.getRequester(), "#", 1)
                .stream()
                .filter(item -> item.getType().equalsIgnoreCase(transCode))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found_data_transaction_type));

        // Tao ban ghi InvAccounting
        List<InvAccounting> invAccountings = new ArrayList<>();

        for (InvTransaction invTransaction : invTransactions) {
            invTransactionIds.add(invTransaction.getId());
            BigDecimal amount = invTransaction.getTotalAmount();
            Long transactionId = invTransaction.getId();

            String type = isCreditAccount ? AccountType.CREDIT.name() : AccountType.DEBIT.name();
            String typeOpposite = isCreditAccount ? AccountType.DEBIT.name() : AccountType.CREDIT.name();
            String account = isCreditAccount ? transactionTypeDTO.getCreditAccount() : transactionTypeDTO.getDebitAccount();
            String description = String.format("Auto create accounting for transaction: %s, type: %s", invTransaction.getCode(), type);
            String descriptionOpposite = String.format("Auto create accounting for transaction: %s, type: %s", invTransaction.getCode(), typeOpposite);

            // Ban ghi chinh
            invAccountings.add(InvAccounting.of(context, transactionId, type, account, amount, description));

            // Ban ghi doi ung
            Item item = itemByMap.get(invTransaction.getItemId());
            String itemAccountId = ObjectUtils.isNotEmpty(item) ? item.getAccountId() : "ERROR";
            invAccountings.add(InvAccounting.of(context, transactionId, typeOpposite, itemAccountId, amount, descriptionOpposite));
        }

        invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(companyId, invTransactionIds);
        invAccountingRepo.saveAll(invAccountings);
    }

    /**
     * Tìm InvAccounting theo ID
     */
    @Transactional(readOnly = true)
    public InvAccounting findById(RequestContext context, Long id) {
        return invAccountingRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvAccounting.class, id));
    }

    /**
     * Tìm tất cả InvAccounting theo ItemTransaction
     */
    @Transactional(readOnly = true)
    public List<InvAccounting> findByItemTransaction(RequestContext context, Long invTransactionId) {
        validateInvTransaction(context, invTransactionId);
        return invAccountingRepo.findByCompanyIdAndInvTransactionId(context.getCompanyId(), invTransactionId);
    }


    @Transactional(readOnly = true)
    public List<InvAccounting> findByItemTransaction(RequestContext context, InvTransaction invTransaction) {
        return invAccountingRepo.findByCompanyIdAndInvTransactionId(context.getCompanyId(), invTransaction.getId());
    }

    /**
     * Xóa InvAccounting theo ID
     */
    @Transactional
    public void deleteById(RequestContext context, Long id) {
        InvAccounting invAccounting = findById(context, id);
        invAccountingRepo.delete(invAccounting);
    }

    /**
     * Validate request
     */
    private void validate(InvAccountingDTO dto) {
        if (dto.getInvTransactionId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_required);
        }
        if (dto.getAccounting() == null || dto.getAccounting().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_accounting_required);
        }
        if (dto.getType() == null || dto.getType().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_type_required);
        }
        if (dto.getAmount() == null || dto.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_amount_required);
        }
        if (!dto.getType().equals("DEBIT") && !dto.getType().equals("CREDIT")) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_type_invalid);
        }
    }

    /**
     * Validate ItemTransaction tồn tại
     */
    private InvTransaction validateInvTransaction(RequestContext context, Long invTransactionId) {
        if (invTransactionId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_required);
        }
        try {
            return invTransactionRepo.findByCompanyIdAndId(context.getCompanyId(), invTransactionId)
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_not_found));
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_not_found);
        }
    }

}
