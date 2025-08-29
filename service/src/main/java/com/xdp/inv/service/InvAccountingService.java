package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvAccountingRequest;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class InvAccountingService {

    private final InvAccountingRepo invAccountingRepo;
    private final InvTransactionRepo invTransactionRepo;

    /**
     * Tạo mới InvAccounting
     */
    @Transactional
    public InvAccounting create(RequestContext context, Long invTransactionId, InvAccountingRequest request) {
        validateRequest(request);
        InvTransaction invTransaction = validateItemTransaction(context, invTransactionId);
        request.setItemTransactionId(invTransaction.getId());
        InvAccounting invAccounting = InvAccounting.of(context, request);
        return invAccountingRepo.save(invAccounting);
    }


    /**
     * Tạo nhiều InvAccounting cùng lúc
     */
    @Transactional
    public List<InvAccounting> createOrUpdateBatch(RequestContext context, InvTransaction invTransaction, List<InvAccountingRequest> requests) {
        Map<String,InvAccounting> mapper=  invAccountingRepo.findByHash(context.getCompanyId(),invTransaction.getId()).collect(Collectors.toMap(InvAccounting::getHash,item -> item ));
        List<InvAccounting> accounts=new ArrayList<>();
        Set<String> hashInUse=new HashSet<>();
        requests.forEach(request->{
            request.setItemTransactionId(invTransaction.getId());
            //update
            if(mapper.containsKey(request.getHash(context))){
                InvAccounting exits= mapper.get(request.getHash(context));
                exits.updateFrom(context,request);
                hashInUse.add(exits.getHash());
                accounts.add(exits);
            // create
            }else {
                validateRequest(request);
                request.setItemTransactionId(invTransaction.getId());
                InvAccounting insert= InvAccounting.of(context, request);
                accounts.add(insert);
                hashInUse.add(insert.getHash());
            }
        });
        List<InvAccounting> saved= invAccountingRepo.saveAll(accounts);
        mapper.keySet().removeAll(hashInUse);
        invAccountingRepo.deleteAll(mapper.values());
        return saved;
    }


    /**
     * Tạo nhiều InvAccounting cùng lúc
     */
    @Transactional
    public List<InvAccounting> createBatch(RequestContext context, Long invTransactionId, List<InvAccountingRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_list_empty);
        }
        validateItemTransaction(context, invTransactionId);
        List<InvAccounting> accounts = new ArrayList<>();
        // Validate tất cả requests
        for (InvAccountingRequest request : requests) {
            validateRequest(request);
            request.setItemTransactionId(invTransactionId);
            accounts.add(InvAccounting.of(context, request));
        }
        return invAccountingRepo.saveAll(accounts);
    }

    /**
     * Cập nhật InvAccounting
     */
    @Transactional
    public InvAccounting update(RequestContext context, Long id, InvAccountingRequest request) {
        InvAccounting invAccounting = findById(context, id);
        validateRequest(request);
        if (!invAccounting.getItemTransactionId().equals(request.getItemTransactionId())) {
            validateItemTransaction(context, request.getItemTransactionId());
        }
        invAccounting.updateFrom(context, request);
        return invAccountingRepo.save(invAccounting);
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
    public List<InvAccounting> findByItemTransaction(RequestContext context, Long itemTransactionId) {
        validateItemTransaction(context, itemTransactionId);
        return invAccountingRepo.findByCompanyIdAndItemTransactionId(context.getCompanyId(), itemTransactionId);
    }


    @Transactional(readOnly = true)
    public List<InvAccounting> findByItemTransaction(RequestContext context, InvTransaction invTransaction) {
        return invAccountingRepo.findByCompanyIdAndItemTransactionId(context.getCompanyId(), invTransaction.getId());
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
    private void validateRequest(InvAccountingRequest request) {
        if (request.getItemTransactionId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_required);
        }
        if (request.getAccounting() == null || request.getAccounting().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_accounting_required);
        }
        if (request.getType() == null || request.getType().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_type_required);
        }
        if (request.getAmount() == null || request.getAmount() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_amount_required);
        }
        if (!request.getType().equals("DEBIT") && !request.getType().equals("CREDIT")) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_type_invalid);
        }
    }
    /**
     * Validate ItemTransaction tồn tại
     */
    private InvTransaction validateItemTransaction(RequestContext context, Long itemTransactionId) {
        if (itemTransactionId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_required);
        }
        try {
            return invTransactionRepo.findByCompanyIdAndId(context.getCompanyId(), itemTransactionId)
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_not_found));
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_item_transaction_not_found);
        }
    }
}
