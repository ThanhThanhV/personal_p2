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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Date;
import java.util.ArrayList;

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
        
        for (ItemTransactionRequest request : requests) {
            valid(context, request);
        }
    }
    
    @Transactional
    public List<ItemTransaction> createBatch(RequestContext context, List<ItemTransactionRequest> requests) {
        validBatch(context, requests);
        
        // Validate InvHeader exists for all requests
        Long invHeaderId = requests.get(0).getInvHeader();
        invHeaderService.findById(context, invHeaderId);
        
        // Validate all items exist
        for (ItemTransactionRequest request : requests) {
            itemService.findById(context, request.getItemId());
        }
        
        // Use JdbcTemplate batch insert for better performance
        return insertBatchWithJdbcTemplate(context, requests);
    }
    
    private List<ItemTransaction> insertBatchWithJdbcTemplate(RequestContext context, List<ItemTransactionRequest> requests) {
        String sql = "INSERT INTO item_transaction (" +
                "id, company_id, inv_header, item_id, item_code, from_site, from_warehouse, " +
                "to_site, to_warehouse, quantity, unit, unit_cost, total_amount, state, " +
                "create_by, update_by, create_date, modified_date, status) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        
        // Generate IDs for batch insert
        List<Long> ids = generateIds(requests.size());
        
        // Prepare batch parameters
        List<Object[]> batchArgs = new ArrayList<>();
        Date now = context.getRequestTime();
        
        for (int i = 0; i < requests.size(); i++) {
            ItemTransactionRequest request = requests.get(i);
            Object[] args = {
                ids.get(i),                           // id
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
                now,                                 // create_date
                now,                                 // modified_date
                ApplicationConstants.ENTITY_ACTIVE   // status
            };
            batchArgs.add(args);
        }
        
        // Execute batch insert
        int[] results = jdbcTemplate.batchUpdate(sql, batchArgs);
        
        // Build and return ItemTransaction objects
        List<ItemTransaction> transactions = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            ItemTransactionRequest request = requests.get(i);
            ItemTransaction transaction = ItemTransaction.builder()
                    .id(ids.get(i))
                    .companyId(context.getCompanyId())
                    .invHeader(request.getInvHeader())
                    .itemId(request.getItemId())
                    .itemCode(request.getItemCode())
                    .fromSite(request.getFromSite())
                    .fromWarehouse(request.getFromWarehouse())
                    .toSite(request.getToSite())
                    .toWarehouse(request.getToWarehouse())
                    .quantity(request.getQuantity())
                    .unit(request.getUnit())
                    .unitCost(request.getUnitCost())
                    .totalAmount(request.getTotalAmount())
                    .state(request.getState())
                    .createBy(context.getRequester())
                    .updateBy(context.getRequester())
                    .createDate(now)
                    .modifiedDate(now)
                    .status(ApplicationConstants.ENTITY_ACTIVE)
                    .build();
            transactions.add(transaction);
        }
        
        return transactions;
    }
    
    private List<Long> generateIds(int count) {
        // Generate unique IDs for batch insert
        // You can implement your own ID generation strategy here
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            // Simple ID generation - in production, use proper ID generator
            ids.add(System.currentTimeMillis() + i);
        }
        return ids;
    }
    
    // Alternative method using repository batch save (if you prefer JPA approach)
    @Transactional
    public List<ItemTransaction> createBatchWithRepository(RequestContext context, List<ItemTransactionRequest> requests) {
        validBatch(context, requests);
        
        // Validate InvHeader exists for all requests
        Long invHeaderId = requests.get(0).getInvHeader();
        invHeaderService.findById(context, invHeaderId);
        
        // Validate all items exist
        for (ItemTransactionRequest request : requests) {
            itemService.findById(context, request.getItemId());
        }
        
        // Convert to entities and save
        List<ItemTransaction> entities = new ArrayList<>();
        for (ItemTransactionRequest request : requests) {
            entities.add(ItemTransaction.of(context, request));
        }
        
        return repo.saveAll(entities);
    }
    
    // Batch update method
    @Transactional
    public List<ItemTransaction> updateBatch(RequestContext context, List<ItemTransactionRequest> requests) {
        validBatch(context, requests);
        
        List<ItemTransaction> updatedTransactions = new ArrayList<>();
        
        for (ItemTransactionRequest request : requests) {
            if (request.getId() != null) {
                ItemTransaction existing = findById(context, request.getId());
                existing.updateFrom(context, request);
                updatedTransactions.add(existing);
            }
        }
        
        return repo.saveAll(updatedTransactions);
    }
    
    // Batch status change method
    @Transactional
    public List<ItemTransaction> changeStatusBatch(RequestContext context, List<Long> ids, Integer status) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty);
        }
        
        List<ItemTransaction> transactions = new ArrayList<>();
        for (Long id : ids) {
            ItemTransaction transaction = findById(context, id);
            transaction.changeStatus(context, status);
            transactions.add(transaction);
        }
        
        return repo.saveAll(transactions);
    }
    
    // Batch delete method (soft delete)
    @Transactional
    public void deleteBatch(RequestContext context, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty);
        }
        
        for (Long id : ids) {
            disable(context, id);
        }
    }
    
    // Enhanced batch insert with detailed validation and error handling
    @Transactional
    public BatchInsertResult createBatchEnhanced(RequestContext context, List<ItemTransactionRequest> requests) {
        BatchInsertResult result = new BatchInsertResult();
        
        try {
            // Validate batch
            validBatch(context, requests);
            
            // Pre-validate all entities exist
            validateBatchEntities(context, requests);
            
            // Use JdbcTemplate batch insert
            List<ItemTransaction> insertedTransactions = insertBatchWithJdbcTemplate(context, requests);
            
            result.setSuccess(true);
            result.setInsertedCount(insertedTransactions.size());
            result.setTransactions(insertedTransactions);
            result.setMessage("Successfully inserted " + insertedTransactions.size() + " item transactions");
            
        } catch (BusinessException e) {
            result.setSuccess(false);
            result.setErrorCode(e.getCode());
            result.setMessage("Validation error: " + e.getMessage());
            throw e;
        } catch (Exception e) {
            result.setSuccess(false);
            result.setMessage("Unexpected error during batch insert: " + e.getMessage());
            throw new BusinessException("BATCH_INSERT_ERROR", "Batch insert failed", e.getMessage());
        }
        
        return result;
    }
    
    private void validateBatchEntities(RequestContext context, List<ItemTransactionRequest> requests) {
        // Validate InvHeader exists for all requests
        Long invHeaderId = requests.get(0).getInvHeader();
        invHeaderService.findById(context, invHeaderId);
        
        // Validate all items exist
        for (ItemTransactionRequest request : requests) {
            itemService.findById(context, request.getItemId());
        }
    }
    
    // Inner class for batch insert result
    public static class BatchInsertResult {
        private boolean success;
        private int insertedCount;
        private List<ItemTransaction> transactions;
        private String message;
        private String errorCode;
        
        // Getters and setters
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        
        public int getInsertedCount() { return insertedCount; }
        public void setInsertedCount(int insertedCount) { this.insertedCount = insertedCount; }
        
        public List<ItemTransaction> getTransactions() { return transactions; }
        public void setTransactions(List<ItemTransaction> transactions) { this.transactions = transactions; }
        
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        
        public String getErrorCode() { return errorCode; }
        public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    }
    
    // Batch insert with transaction rollback on error
    @Transactional(rollbackFor = Exception.class)
    public BatchInsertResult createBatchWithRollback(RequestContext context, List<ItemTransactionRequest> requests) {
        BatchInsertResult result = new BatchInsertResult();
        
        try {
            // Validate batch
            validBatch(context, requests);
            
            // Pre-validate all entities exist
            validateBatchEntities(context, requests);
            
            // Use JdbcTemplate batch insert
            List<ItemTransaction> insertedTransactions = insertBatchWithJdbcTemplate(context, requests);
            
            result.setSuccess(true);
            result.setInsertedCount(insertedTransactions.size());
            result.setTransactions(insertedTransactions);
            result.setMessage("Successfully inserted " + insertedTransactions.size() + " item transactions");
            
        } catch (Exception e) {
            result.setSuccess(false);
            result.setMessage("Batch insert failed: " + e.getMessage());
            
            // Transaction will be rolled back automatically
            throw new BusinessException("BATCH_INSERT_ROLLBACK", "Batch insert failed and rolled back", e.getMessage());
        }
        
        return result;
    }
    
    // Batch insert with custom batch size for large datasets
    @Transactional
    public BatchInsertResult createBatchWithCustomSize(RequestContext context, List<ItemTransactionRequest> requests, int batchSize) {
        BatchInsertResult result = new BatchInsertResult();
        
        if (batchSize <= 0) {
            batchSize = 100; // Default batch size
        }
        
        try {
            // Validate batch
            validBatch(context, requests);
            
            // Pre-validate all entities exist
            validateBatchEntities(context, requests);
            
            List<ItemTransaction> allInsertedTransactions = new ArrayList<>();
            
            // Process in batches
            for (int i = 0; i < requests.size(); i += batchSize) {
                int endIndex = Math.min(i + batchSize, requests.size());
                List<ItemTransactionRequest> batch = requests.subList(i, endIndex);
                
                List<ItemTransaction> batchResult = insertBatchWithJdbcTemplate(context, batch);
                allInsertedTransactions.addAll(batchResult);
            }
            
            result.setSuccess(true);
            result.setInsertedCount(allInsertedTransactions.size());
            result.setTransactions(allInsertedTransactions);
            result.setMessage("Successfully inserted " + allInsertedTransactions.size() + " item transactions in batches of " + batchSize);
            
        } catch (Exception e) {
            result.setSuccess(false);
            result.setMessage("Batch insert failed: " + e.getMessage());
            throw new BusinessException("BATCH_INSERT_CUSTOM_SIZE_ERROR", "Batch insert with custom size failed", e.getMessage());
        }
        
        return result;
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
