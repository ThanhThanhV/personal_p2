package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.inv.dto.request.ItemTransactionRequest;
import com.xdp.inv.model.ItemTransaction;
import com.xdp.inv.repository.ItemTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ItemTransactionService {
    @Autowired
    private ItemTransactionRepo repo;

    @Autowired
    private InvHeaderService invHeaderService;

    @Autowired
    private ItemService itemService;

    private void valid(RequestContext context, ItemTransactionRequest request) {
        if (request.getInvHeader() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_inv_header_required);
        }
        if (request.getItemId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_item_id_required);
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_quantity_required);
        }
        if (StringUtils.isEmpty(request.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_required);
        }
        if (request.getUnitCost() == null || request.getUnitCost() < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
        }
    }

    @Transactional
    public ItemTransaction create(RequestContext context, ItemTransactionRequest request) {
        valid(context, request);
        // Validate InvHeader exists
        invHeaderService.findById(context, request.getInvHeader());
        // Validate Item exists
        itemService.findById(context, request.getItemId());
        
        // Calculate total amount if not provided
        if (request.getTotalAmount() == null) {
            request.setTotalAmount(request.getQuantity() * request.getUnitCost());
        }
        
        return repo.save(ItemTransaction.of(context, request));
    }

    @Transactional
    public ItemTransaction update(RequestContext context, Long id, ItemTransactionRequest request) {
        ItemTransaction itemTransaction = findById(context, id);
        valid(context, request);
        // Validate InvHeader exists
        invHeaderService.findById(context, request.getInvHeader());
        // Validate Item exists
        itemService.findById(context, request.getItemId());
        // Calculate total amount if not provided
        if (request.getTotalAmount() == null) {
            request.setTotalAmount(request.getQuantity() * request.getUnitCost());
        }
        
        itemTransaction.updateFrom(context, request);
        return repo.save(itemTransaction);
    }

    @Transactional
    public ItemTransaction disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public ItemTransaction changeStatus(RequestContext context, Long id, Integer status) {
        ItemTransaction itemTransaction = findById(context, id);
        itemTransaction.changeStatus(context, status);
        return itemTransaction;
    }

    @Transactional
    public ItemTransaction enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public ItemTransaction findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemTransaction.class, id));
    }

    @Transactional(readOnly = true)
    public List<ItemTransaction> findByInvHeader(RequestContext context, Long invHeader) {
        return repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader);
    }

    @Transactional(readOnly = true)
    public List<ItemTransaction> findByItemId(RequestContext context, Long itemId) {
        return repo.findByCompanyIdAndItemId(context.getCompanyId(), itemId);
    }

    @Transactional(readOnly = true)
    public List<ItemTransaction> findByState(RequestContext context, String state) {
        return repo.findByCompanyIdAndState(context.getCompanyId(), state);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransaction> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransaction> getAllByInvHeader(RequestContext context, Long invHeader, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader, keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransaction> getAllByItemId(RequestContext context, Long itemId, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndItemId(context.getCompanyId(), itemId, keyword, status, pageable);
    }
}
