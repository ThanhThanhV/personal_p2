package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.dto.request.WorkflowRequest;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.WorkflowConfig;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.strategy.CalculationStrategyFactory;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.MapUtils;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.workflow.sdk.service.WorkflowService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class InvHeaderService {

    @Autowired
    private InvHeaderRepo repo;
    @Autowired
    private InvTransactionRepo invTransactionRepo;
    @Autowired
    private LotTransactionRepo lotTransactionRepo;
    @Autowired
    private WorkflowConfigService workflowConfigService;
    @Autowired
    private WorkflowService<InvHeader> workflowService;
    @Autowired
    private CodeGeneratorService codeGeneratorService;
    @Autowired
    private SupportService supportService;

    private CalculationStrategyFactory getCalculationStrategyFactory() {
        return StaticContextAccessor.getBean(CalculationStrategyFactory.class);
    }

    private InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    private LotTransactionService getLotTransactionService() {
        return StaticContextAccessor.getBean(LotTransactionService.class);
    }

    private InvTransactionService getItemTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    public LotService getLotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isNotEmpty(request.getCode())) {
            List<InvHeader> existingHeaders = repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode());
            if (!existingHeaders.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
            }
        }
    }

    @Transactional
    public InvHeader create(RequestContext context, InvHeaderRequest request) {
        validate(request, null, false);
        String code = generateCode(context, request);
        request.setCode(code);
        checkExists(context, request);

        InvHeader invHeader = InvHeader.of(context, request);

        // Thuc hien xu lu them du lieu tu PO vao Giao dich
        if (Objects.equals(invHeader.getTransCode(), "GR-PO") && ObjectUtils.isNotEmpty(invHeader.getRefCode())) {
            getInvTransactionService().createList(context, invHeader);
        }

        // Xu ly tao cac danh sach transaction neu co
        if (ObjectUtils.isNotEmpty(request.getTransactionRequests())) {
            getInvTransactionService().createList(context, invHeader, request.getTransactionRequests());
        }

        // Xu ly tao cac danh sach lot transaction neu co
        if (ObjectUtils.isNotEmpty(request.getLotTransactionDTOs())) {
            getLotTransactionService().processSaveByAdjust(context, invHeader, request.getLotTransactionDTOs());
        }

        invHeader = repo.save(invHeader);

        return invHeader;
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, InvHeaderRequest request) {
        try {
            return supportService.generateCode(
                    context,
                    ApplicationConstants.EntityType.inv_header,
                    Map.of("TRANSCODE", request.getTransCode())
            );
            // return codeGeneratorService.generateCode(context, "Header", null, Map.of("transCode", request.getTransCode()));
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getTransCode(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }

    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderRequest request) {
        InvHeader invHeader = findById(context, id);
        validate(request, invHeader, true);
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
    public Page<InvHeader> search(RequestContext context, InvHeaderSearch search, Pageable pageable) {
        // Validate search parameters
        InvHeaderSearch.setDefaultData(search);
        return repo.search(
                context.getCompanyId(), search.getKeyword(),
                search.getTransaction(), search.getTranTypes(),
                search.getFromDocumentDate(), search.getToDocumentDate(),
                search.isCheckFromDate(), search.isCheckToDate(), search.getStatuses(),
                pageable
        );
    }

    @Transactional
    public InvHeader onStart(RequestContext context, Long id) {
        InvHeader invHeader = findById(context, id);
        validate(invHeader);

        if (!CompareUtil.compare(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_init);
        }

        // Kiem tra Nhap, Xuat
        if (Objects.equals(invHeader.getTransaction(), ApplicationConstants.TransactionType.GR.name())
                || Objects.equals(invHeader.getTransaction(), ApplicationConstants.TransactionType.GI.name())) {
            invTransactionRepo
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), invHeader.getId())
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_transaction));
        }
        // Kiem tra Dieu chinh, Dieu chuyen
        if (Objects.equals(invHeader.getTransaction(), ApplicationConstants.TransactionType.ADJ.name())
                || Objects.equals(invHeader.getTransaction(), ApplicationConstants.TransactionType.TRANSFER.name())) {
            lotTransactionRepo
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), invHeader.getId())
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_transaction));
        }

        String entity = Pattern.compile("(?=\\p{Upper})").splitAsStream(InvHeader.class.getSimpleName()).map(String::toLowerCase).collect(Collectors.joining("_"));
        WorkflowConfig workflowConfig = workflowConfigService.findByEntityAndType(context, entity, invHeader.getTransCode());
        if (StringUtils.isEmpty(workflowConfig.getWorkflowCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_config_workflow);
        }
        workflowService.startRequest(invHeader, context.getCompanyId(), context.getRequester(), entity, invHeader.getTransCode(), workflowConfig.getWorkflowCode(), invHeader.getCode(), context.getLocale());
        invHeader.setStatus(ApplicationConstants.STATUS_PENDING);
        invHeader.setModifiedDate(new Date());
        return repo.save(invHeader);
    }

    @Transactional
    public InvHeader cancelRequest(RequestContext context, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        InvHeader rootEntity = repo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, rootId));

        Set<Integer> validStatus = Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING);
        if (validStatus.contains(rootEntity.getStatus())) {
            // Huy nghiep vu: Nhap, Xuat, Dieu chuyen, Dieu chinh
            getCalculationStrategyFactory().cancel(context, rootEntity.getTransaction(), rootEntity.getStatus(), rootEntity, true);
        }

        if (Objects.equals(rootEntity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            rootEntity.setStatus(ApplicationConstants.STATUS_CANCELLED);
            repo.save(rootEntity);
            return rootEntity;
        }

        InvHeader result = workflowService.cancelRequest(rootEntity, context.getCompanyId(), context.getRequester());
        result.setStatus(ApplicationConstants.STATUS_CANCELLED);
        repo.save(result);

        return result;
    }

    @Transactional
    public void finishRequest(RequestContext context, Map<String, Object> payload, Integer status) {
        Long id = MapUtils.getLong(payload, "rootId", 0L);
        if (CompareUtil.compare(id, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        InvHeader invHeader = findById(context, id);
        Integer prevStatus = invHeader.getStatus();
        if (!CompareUtil.compare(invHeader.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_not_pending);
        }
        invHeader.setStatus(status);
        invHeader.setModifiedDate(new Date());

        // Xu ly Phe duyet du lieu
        if (status.equals(ApplicationConstants.STATUS_APPROVED)) {
            log.info("---> InvHeaderService.finishRequest() ---> Process Calculation for InvHeader: {}, Type: {}", invHeader.getCode(), invHeader.getTransaction());
            // Tao ra Lot Master
            // InvHeaderRecord invHeaderRecord = getLotService().createLotsFromInvHeader(context, invHeader);

            // Xu ly cac Giao dich: GI, GR (Lien quan den ItemWarehouse, ItemSite)
            // Xu ly cac Giao dich: Dieu chinh, Dieu chuyen (Lien quan den LotTransaction, LotMaster, LotHistory)
            getCalculationStrategyFactory().calculate(context, invHeader.getTransaction(), prevStatus, invHeader, true);
        }
        // Luu du lieu
        // invHeader.setStatus(prevStatus);
        repo.save(invHeader);
    }

    protected Stream<InvHeader> getHeaderByCodes(RequestContext context, Set<String> codes) {
        return repo.getByCodes(context.getCompanyId(), codes);
    }

    @Transactional
    public Map<String, Object> importHeaders(RequestContext context, boolean update, List<InvHeaderBatch> headers) {
        Map<String, Object> errors = new ConcurrentHashMap<>();
        Map<Long, Object> error = valid(context, headers);
        if (error != null && !error.isEmpty()) {
            errors.put("errors", error);
            return errors;
        }
        List<InvTransaction> itemTransactions = new ArrayList<>();
        List<InvHeader> invHeaders = new ArrayList<>();
        Map<String, InvHeaderBatch> codeMapping = headers.stream().filter(item -> item.getCode() != null).collect(Collectors.toMap(InvHeaderBatch::getCode, item -> item));
        if (update) {
            List<InvHeader> exits = new ArrayList<>();
            getHeaderByCodes(context, codeMapping.keySet()).forEach(item -> {
                InvHeaderBatch invHeaderBatch = codeMapping.get(item.getCode());
                item.updateFrom(context, invHeaderBatch.toHeaderRequest());
                exits.add(item);
                headers.remove(invHeaderBatch);
            });
            repo.saveAll(exits);
        }
        headers.forEach(header -> {
            InvHeader invHeader = createHeader(context, header.toHeaderRequest());
            invHeaders.add(invHeader);
            itemTransactions.addAll(getItemTransactionService().createBatch(context, invHeader, update, header.getGoods()));
        });
        repo.saveAll(invHeaders);
        getItemTransactionService().saveAll(itemTransactions);
        return null;
    }

    public InvHeader createHeader(RequestContext context, InvHeaderRequest request) {
        if (request.getCode() == null) {
            String code = generateCode(context, request);
            request.setCode(code);
        }
        return InvHeader.of(context, request);
    }

    public Map<Long, Object> valid(RequestContext context, List<InvHeaderBatch> headers) {
        Map<Long, Object> error = new ConcurrentHashMap<>();
        headers.forEach(header -> {
            InvHeaderRequest request = header.toHeaderRequest();
            Map<String, Object> headerError = validate(context, request);
            if (headerError != null && !headerError.isEmpty()) {
                error.put(request.getId(), headerError);
            }
            Map<Long, Object> transError = getItemTransactionService().validBatch(context, header.getGoods());
            if (transError != null && !transError.isEmpty()) {
                error.putAll(transError);
            }
        });
        return error;
    }


    public Map<String, Object> validate(RequestContext context, InvHeaderRequest request) {
        Map<String, Object> errors = new ConcurrentHashMap<>();
        if (request.getCurrency() == null) {
            errors.put("currency", MessageContext.getMessage(ApplicationConstants.ValidationCode.inv_header_currency_required.getMsg()));
        }
        if (request.getTransCode() == null) {
            errors.put("transCode", MessageContext.getMessage(ApplicationConstants.ValidationCode.inv_header_currency_required.getMsg()));
        }
        if (request.getPeriod() == null) {
            errors.put("period", MessageContext.getMessage(ApplicationConstants.ValidationCode.period_required.getMsg()));
        }
        if (request.getTotalAmount() == null) {
            errors.put("totalAmount", MessageContext.getMessage(ApplicationConstants.ValidationCode.period_required.getMsg()));
        }
        return errors;
    }

    public List<InvHeaderBatch> export(RequestContext context, InvHeaderSearch search) {
        InvHeaderSearch.setDefaultData(search);
        List<InvHeader> invHeaders;
        Set<Long> ids = search.getIds();
        if (search.getIds() != null && !search.getIds().isEmpty()) {
            invHeaders = repo.findByCompanyIdAndIdIn(context.getCompanyId(), search.getIds()).toList();
        } else {
            invHeaders = repo.search(
                    context.getCompanyId(), search.getKeyword(),
                    search.getTransaction(), search.getTranTypes(),
                    search.getFromDocumentDate(), search.getToDocumentDate(),
                    search.isCheckFromDate(), search.isCheckToDate(), search.getStatuses()
            );
            if (invHeaders != null && !invHeaders.isEmpty()) {
                ids = new HashSet<Long>(invHeaders.stream().map(InvHeader::getId).toList());
            }
        }
        Map<Long, List<ItemTransactionResponse>> items = getItemTransactionService().getByHeaders(context, ids);
        return InvHeaderBatch.of(invHeaders, items);
    }

    private void validate(InvHeaderRequest request, InvHeader invHeader, boolean isUpdate) {
        validateRequired(request.getTransCode(), request.getTransDate(), request.getDocumentDate(), request.getCurrency(), request.getPeriod());

        if (isUpdate) {
            if (!Objects.equals(request.getCode(), invHeader.getCode())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_change_code);
            }
            if (!Objects.equals(request.getTransCode(), invHeader.getTransCode())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_change_trans_code);
            }
        }
    }

    private void validate(InvHeader invHeader) {
        validateRequired(invHeader.getTransCode(), invHeader.getTransDate(), invHeader.getDocumentDate(), invHeader.getCurrency(), invHeader.getPeriod());
    }

    private void validateRequired(Object transCode, Object transDate, Object documentDate, Object currency, Object period) {
        if (ObjectUtils.isEmpty(transCode)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_trans_code);
        }
        if (ObjectUtils.isEmpty(transDate)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_trans_date);
        }
        if (ObjectUtils.isEmpty(documentDate)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_document_date);
        }
        if (ObjectUtils.isEmpty(currency)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_currency);
        }
        if (ObjectUtils.isEmpty(period)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_period);
        }
    }

}
