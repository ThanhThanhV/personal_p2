package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.dto.request.ItemTransactionRequest;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.WorkflowConfig;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.MapUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.workflow.sdk.service.WorkflowService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@Slf4j
public class InvHeaderService {
    @Autowired
    private InvHeaderRepo repo;
    @Autowired
    private WorkflowConfigService workflowConfigService;
    @Autowired
    private WorkflowService<InvHeader> workflowService;

    @Autowired
    private CodeGeneratorService codeGeneratorService;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isNotEmpty(request.getCode())) {
            List<InvHeader> existingHeaders = repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode());
            if (!existingHeaders.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
            }
        }
    }

    private void valid(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_required);
        }

    }

    @Transactional
    public InvHeader create(RequestContext context, InvHeaderRequest request) {
        valid(context, request);
        String code = generateCode(context, request);
        request.setCode(code);
        checkExists(context, request);
        return repo.save(InvHeader.of(context, request));
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, InvHeaderRequest request) {
        try {
            return codeGeneratorService.generateCode(context, "Header", null, Map.of("transType", request.getTransType()));
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getTransType(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }


    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderRequest request) {
        InvHeader invHeader = findById(context, id);
        valid(context, request);
        invHeader.updateFrom(context, request);
        return repo.save(invHeader);
    }

    @Transactional
    public InvHeader disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public InvHeader changeStatus(RequestContext context, Long id, Integer status) {
        InvHeader invHeader = findById(context, id);
        invHeader.changeStatus(context, status);
        return invHeader;
    }

    @Transactional
    public InvHeader enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public InvHeader findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
    }


    @Transactional(readOnly = true)
    public Page<InvHeader> search(RequestContext context, InvHeaderSearch searchRequest, Pageable pageable) {
        // Validate search parameters
        if (searchRequest == null) {
            searchRequest = InvHeaderSearch.builder().build();
        }
        return repo.search(context.getCompanyId(), searchRequest.getKeyword(),
                searchRequest.getTranType(), searchRequest.getTranDate(), searchRequest.getInvoiceDate(), searchRequest.getStatus(), pageable);
    }

    @Transactional
    public InvHeader onStart(RequestContext context, Long id) {
        InvHeader invHeader = findById(context, id);
        if (!CompareUtil.compare(invHeader.getStatus(), ApplicationConstants.INIT)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_init);
        }
        String entity = Pattern.compile("(?=\\p{Upper})").splitAsStream(InvHeader.class.getSimpleName()).map(String::toLowerCase).collect(Collectors.joining("_"));
        WorkflowConfig workflowConfig = workflowConfigService.findByEntityAndType(context, entity, invHeader.getTransType());
        if (StringUtils.isEmpty(workflowConfig.getWorkflowCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_workflow);
        }
        workflowService.startRequest(invHeader, context.getCompanyId(), context.getRequester(), entity, invHeader.getTransType(), workflowConfig.getWorkflowCode(), invHeader.getCode(), context.getLocale());
        invHeader.setStatus(ApplicationConstants.PENDING);
        invHeader.setModifiedDate(new Date());
        return repo.save(invHeader);
    }

    @Transactional
    public void finishRequest(RequestContext context, Map<String, Object> payload, Integer status) {
        Long id = MapUtils.getLong(payload, "rootId", 0L);
        if (CompareUtil.compare(id, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        InvHeader invHeader = findById(context, id);
        if (!CompareUtil.compare(invHeader.getStatus(), ApplicationConstants.PENDING)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_pending);
        }
        invHeader.setStatus(status);
        invHeader.setModifiedDate(new Date());
        repo.save(invHeader);
    }

    @Transactional
    public Map<String, Object> importHeaders(RequestContext context, boolean update, boolean autoCode, List<InvHeaderBatch> headers) {
        Map<String,Object> errors=new ConcurrentHashMap<>();
        Map<Long,Object> error=new ConcurrentHashMap<>();
        headers.forEach(header -> {
            InvHeader invHeader = create(context, header.toHeaderRequest());
            error.putAll(getItemTransactionService().createBatch(context, invHeader, header.getGoods()));
        });
        if(!error.isEmpty()){
            errors.put("errors",error);
            return errors;
        }
        return null;
    }

    public List<InvHeaderBatch> export(RequestContext context, List<Long> invHeaderIds) {
        List<InvHeaderBatch> results = new ArrayList<>();
        
        if (invHeaderIds == null || invHeaderIds.isEmpty()) {
            return results;
        }
        
        // Lấy danh sách InvHeader theo IDs
        List<InvHeader> invHeaders = repo.findByCompanyIdAndIdIn(context.getCompanyId(), invHeaderIds);
        
        for (InvHeader invHeader : invHeaders) {
            // Tạo InvHeaderBatch từ InvHeader
            InvHeaderBatch headerBatch = InvHeaderBatch.builder()
                    .id(invHeader.getId())
                    .code(invHeader.getCode())
                    .transType(invHeader.getTransType())
                    .type(invHeader.getType())
                    .period(invHeader.getPeriod())
                    .transDate(invHeader.getTransDate())
                    .currency(invHeader.getCurrency())
                    .exchangeRate(invHeader.getExchangeRate())
                    .exchangeEffectDate(invHeader.getExchangeEffectDate())
                    .invoiceNo(invHeader.getInvoiceNo())
                    .invoiceDate(invHeader.getInvoiceDate())
                    .documentNo(invHeader.getDocumentNo())
                    .totalAmount(invHeader.getTotalAmount())
                    .description(invHeader.getDescription())
                    .build();
            
            // Lấy danh sách ItemTransaction tương ứng với InvHeader
            List<ItemTransactionResponse> itemTransactions = getItemTransactionService()
                    .findByInvHeader(context, invHeader.getId());
            
            // Chuyển đổi ItemTransactionResponse thành ItemTransactionRequest
            List<ItemTransactionRequest> goods = itemTransactions.stream()
                    .map(this::convertToItemTransactionRequest)
                    .collect(Collectors.toList());
            
            headerBatch.setGoods(goods);
            results.add(headerBatch);
        }
        
        return results;
    }
    
    /**
     * Chuyển đổi ItemTransactionResponse thành ItemTransactionRequest
     */
    private ItemTransactionRequest convertToItemTransactionRequest(ItemTransactionResponse response) {
        return ItemTransactionRequest.builder()
                .id(response.getId())
                .itemId(response.getItemId())
                .itemCode(response.getItemCode())
                .fromSite(response.getFromSite())
                .fromWarehouse(response.getFromWarehouse())
                .toSite(response.getToSite())
                .toWarehouse(response.getToWarehouse())
                .quantity(response.getQuantity())
                .unit(response.getUnit())
                .unitCost(response.getUnitCost())
                .totalAmount(response.getTotalAmount())
                .state(response.getState())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    private ItemTransactionService getItemTransactionService() {
        return StaticContextAccessor.getBean(ItemTransactionService.class);
    }

}
