package com.xdp.inv.handler.cancel_document;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
public abstract class AbstractDocumentHandler implements DocumentHandler {

    @Autowired
    protected InvHeaderRepo invHeaderRepo;

    @Autowired
    protected InvTransactionRepo invTransactionRepo;

    @Autowired
    protected InvAccountingRepo invAccountingRepo;

    @Autowired
    protected LotTransactionRepo lotTransactionRepo;

    @Autowired
    protected LotMasterRepo lotMasterRepo;

    @Autowired
    protected ItemClient itemClient;

    protected InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    protected InvTransactionService getInvTransactionService() {
        return StaticContextAccessor.getBean(InvTransactionService.class);
    }

    protected InvAccountingService getInvAccountingService() {
        return StaticContextAccessor.getBean(InvAccountingService.class);
    }

    protected ItemExchangeService getItemExchangeService() {
        return StaticContextAccessor.getBean(ItemExchangeService.class);
    }

    @Override
    @Transactional(readOnly = true)
    public void checkValidate(RequestContext context, InvHeader header) {
        Long id = Optional.ofNullable(header.getId()).orElse(0L);

        List<InvTransactionDTO> transactionDTOs =
                getInvTransactionService().getListDTOByHeaderIds(context, Set.of(id));

        if (ObjectUtils.isEmpty(transactionDTOs)) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_not_found_transaction
            );
        }

        BasicInfoResponse resp = buildBasicInfoResponse(context, transactionDTOs);

        int count = 1;
        for (InvTransactionDTO transactionDTO : transactionDTOs) {
            transactionDTO.setHeaderCode(header.getCode());
            validateRow(context, count, transactionDTO, resp);
            count++;
        }
    }

    @Override
    @Transactional
    public void create(RequestContext context, List<InvHeaderDTO> headerDTOs) {
        Set<Long> headerIds = headerDTOs.stream().map(InvHeaderDTO::getId).collect(Collectors.toSet());
        List<InvTransactionDTO> transactions = getInvTransactionService().getListDTOByHeaderIds(context, headerIds);

        if (ObjectUtils.isEmpty(transactions)) {
            throw new BusinessException(
                    ValidationCode.inv_header_validate_not_found_transaction
            );
        }

        BasicInfoResponse resp = buildBasicInfoResponse(context, transactions);

        DocumentResult result = processBuildCancel(context, headerDTOs, resp);

        saveAll(result);
    }

    protected void validateIds(Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            throw new BusinessException(ValidationCode.request_required);
        }
    }

    protected abstract void validateRow(
            RequestContext context,
            int count,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    );

    @Transactional(readOnly = true)
    protected List<InvHeaderDTO> loadHeaders(
            RequestContext context,
            Set<Long> ids
    ) {
        return invHeaderRepo.getByIds(context.getCompanyId(), ids).toList();
    }

    protected abstract DocumentResult processBuildCancel(
            RequestContext context,
            List<InvHeaderDTO> headerDTOs,
            BasicInfoResponse resp
    );

    protected void buildAccounting(
            RequestContext context,
            InvTransactionDTO transactionDTO,
            InvTransaction newTransaction,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        List<AccountResponse> accounts = resp.getAccountGroupMap().get(transactionDTO.getId());

        if (ObjectUtils.isEmpty(accounts)) {
            return;
        }

        for (AccountResponse account : accounts) {
            InvAccounting accounting = InvAccounting.ofDocumentCancel(context, account);
            accounting.setInvTransactionId(newTransaction.getId());
            result.getAccountings().add(accounting);
        }
    }

    private BasicInfoResponse buildBasicInfoResponse(
            RequestContext context,
            Collection<InvTransactionDTO> transactions
    ) {
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> transactionIds = new HashSet<>();

        transactions.forEach(transaction -> {
            transactionIds.add(transaction.getId());
            Optional.ofNullable(transaction.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(transaction.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(transaction.getWarehouseId()).ifPresent(warehouseIds::add);
        });

        // Thong tin Lo
        Map<Long, LotMasterDTO> lotMasterMap =
                lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), Set.of(-1L),
                        itemIds, siteIds, warehouseIds,
                        ApplicationConstants.ENTITY_ACTIVE
                ).collect(Collectors.toMap(LotMasterDTO::getId, Function.identity()));

        // Thong tin Hang hoa
        Map<Long, ItemDTO> itemMap = itemClient.getMapByIds(context, itemIds);

        // Thong tin giao dich
        Map<Long, List<InvTransactionDTO>> transactionByHeader =
                transactions.stream().collect(Collectors.groupingBy(InvTransactionDTO::getInvHeaderId));

        // Thong tin tai khoan
        Map<Long, List<AccountResponse>> accountGroupMap = getInvAccountingService()
                .getAccountByTransactionIds(context, transactionIds)
                .collect(Collectors.groupingBy(AccountResponse::getInvTransactionId));

        return BasicInfoResponse.builder()
                .transactionByHeader(transactionByHeader)
                .accountGroupMap(accountGroupMap)
                .lotMasterMap(lotMasterMap)
                .itemMap(itemMap)
                .build();
    }

    protected void saveAll(DocumentResult result) {
        if (ObjectUtils.isEmpty(result)) {
            throw new BusinessException(ValidationCode.not_found_data_save);
        }

        invHeaderRepo.saveAll(result.getHeaders());
        invTransactionRepo.saveAll(result.getTransactions());

        if (ObjectUtils.isNotEmpty(result.getAccountings())) {
            invAccountingRepo.saveAll(result.getAccountings());
        }

        if (ObjectUtils.isNotEmpty(result.getLotTransactions())) {
            lotTransactionRepo.saveAll(result.getLotTransactions());
        }
    }

}