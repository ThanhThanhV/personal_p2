package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemTransactionRequest;
import com.xdp.inv.dto.respons.ItemSuggestResponse;
import com.xdp.inv.dto.respons.ItemTransactionResponse;
import com.xdp.inv.model.ItemTransaction;
import com.xdp.inv.repository.ItemTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ItemTransactionService {
    @Autowired
    private ItemTransactionRepo repo;

    @Autowired
    private InvHeaderService invHeaderService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    private void validBatch(RequestContext context, List<ItemTransactionRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty);
        }
        Map<String, ItemTransactionRequest> codeMapping = requests.stream().collect(Collectors.toMap(ItemTransactionRequest::getItemCode, item -> item));
        Map<String, ItemSuggestResponse> items=  itemService.find(context, codeMapping.keySet()).collect(Collectors.toMap(ItemSuggestResponse::getCode,item->item));
        if(items.keySet().size()!=codeMapping.keySet().size()){
             codeMapping.keySet().removeAll(items.keySet());
             throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty,codeMapping);
        }
    }

    @Transactional
    public void createBatch(RequestContext context, List<ItemTransactionRequest> requests) {
        validBatch(context, requests);
        // Validate InvHeader exists for all requests
        Long invHeaderId = requests.get(0).getInvHeader();
        invHeaderService.findById(context, invHeaderId);
        // Use JdbcTemplate batch insert for better performance
        insertBatchWithJdbcTemplate(context, requests);
    }

    private void insertBatchWithJdbcTemplate(RequestContext context, List<ItemTransactionRequest> requests) {
        String sql = "INSERT INTO item_transaction (" +
                "id, company_id, inv_header, item_id, item_code, from_site, from_warehouse, " +
                "to_site, to_warehouse, quantity, unit, unit_cost, total_amount, state, " +
                "create_by, update_by, create_date, modified_date, status) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        // Prepare batch parameters
        List<Object[]> batchArgs = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            ItemTransactionRequest request = requests.get(i);
            Object[] args = {
                    SnowflakeId.getInstance().nextId(),   // id
                    context.getCompanyId(),               // company_id
                    request.getInvHeader(),               // inv_header
                    request.getItemId(),                  // item_id
                    request.getItemCode(),                // item_code
                    request.getFromSite(),                // from_site
                    request.getFromWarehouse(),           // from_warehouse
                    request.getToSite(),                  // to_site
                    request.getToWarehouse(),             // to_warehouse
                    request.getQuantity(),                // quantity
                    request.getUnit(),                    // unit
                    request.getUnitCost(),                // unit_cost
                    request.getTotalAmount(),             // total_amount
                    request.getState(),                   // state
                    context.getRequester(),               // create_by
                    context.getRequester(),               // update_by
                    context.getRequestTime(),             // create_date
                    context.getRequestTime(),             // modified_date
                    ApplicationConstants.ENTITY_ACTIVE   // status
            };
            batchArgs.add(args);
        }
        jdbcTemplate.batchUpdate(sql, batchArgs);
    }

    @Transactional
    public ItemTransaction create(RequestContext context, ItemTransactionRequest request) {
        valid(context, request);
        // Validate InvHeader exists
        invHeaderService.findById(context, request.getInvHeader());
        // Validate Item exists
        itemService.findById(context, request.getItemId());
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
    public List<ItemTransactionResponse> findByInvHeader(RequestContext context, Long invHeader) {
        return repo.getByHeader(context.getCompanyId(), invHeader);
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
