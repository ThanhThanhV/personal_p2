package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AccountType;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RegisterReflectionForBinding(AccountResponse.class)
@RequiredArgsConstructor
@Slf4j
public class InvAccountingService {

    final InvAccountingRepo invAccountingRepo;
    private final MdInventoryCatalog mdCatalog;
    final InvTransactionRepo invTransactionRepo;

    // final InvHeaderService invHeaderService;

    // final ExecuteErpMdService executeErpMdService;
    // final TransactionTypeSharedService transactionTypeSharedService;
    final AccountUsageValidator accountUsageValidator;

    /**
     * Tạo mới InvAccounting
     */
    @Transactional
    public InvAccounting create(RequestContext context, Long invTransactionId, InvAccountingDTO dto) {
        validate(dto);
        InvTransaction invTransaction = validateInvTransaction(context, invTransactionId);
        dto.setInvTransactionId(invTransaction.getId());
        accountUsageValidator.validateDTOs(context, List.of(dto), "InvAccountingService.create");
        InvAccounting invAccounting = InvAccounting.of(context, dto);
        return invAccountingRepo.save(invAccounting);
    }


    /**
     * Tạo nhiều InvAccounting cùng lúc
     */
    @Transactional
    public List<InvAccounting> createOrUpdateBatch(RequestContext context, InvTransaction invTransaction, List<InvAccountingDTO> DTOs) {
        accountUsageValidator.validateDTOs(context, DTOs, "InvAccountingService.createOrUpdateBatch");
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
        accountUsageValidator.validateDTOs(context, DTOs, "InvAccountingService.createBatch");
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
        accountUsageValidator.validateDTOs(context, List.of(dto), "InvAccountingService.update");
        invAccounting.update(context, dto);
        return invAccountingRepo.save(invAccounting);
    }

    public boolean processInvAccounting(
            RequestContext context,
            InvHeader invHeader,
            InvTransactionDTO invTransactionDTO,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        return processInvAccounting(context, invHeader.getTransaction(), invTransactionDTO, refResponse,
                showError, infoMessages);
    }

    public boolean processInvAccounting(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            InvTransactionDTO invTransactionDTO,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        return processInvAccounting(context, invHeaderDTO.getTransaction(), invTransactionDTO, refResponse,
                showError, infoMessages);
    }

    public boolean processInvAccounting(
            RequestContext context,
            String transaction,
            InvTransactionDTO invTransactionDTO,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Xac dinh loai tai khoan (credit/debit) cho phieu kho GR, GI, ADJ
        boolean isCreditAccount = false;
        ApplicationConstants.TransactionType transType = ApplicationConstants.TransactionType.fromValue(transaction);
        if (transType != null) {
            switch (transType) {
                case GR, ADJ_IN -> isCreditAccount = true;
            }
        }

        String credit = invTransactionDTO.getCredit();
        String debit = invTransactionDTO.getDebit();
        Long transactionId = invTransactionDTO.getId();

        // Chi bao loi khi giao dich khong co ca hai tai khoan. Neu da co tai
        // khoan chinh theo loai giao dich, tai khoan doi ung se duoc lay tu item.
        if (ObjectUtils.isEmpty(credit) && ObjectUtils.isEmpty(debit)) {
            String field = isCreditAccount ? "credit" : "debit";
            ApplicationConstants.ValidationCode validationCode = isCreditAccount
                    ? ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit
                    : ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit;
            ValidateUtils.handleInfoMessages(showError, infoMessages, invTransactionDTO.getCheckId(), field,
                    validationCode);
            return false;
        }

        String type = isCreditAccount ? AccountType.CREDIT.name() : AccountType.DEBIT.name();
        String typeOpposite = isCreditAccount ? AccountType.DEBIT.name() : AccountType.CREDIT.name();
        String account = isCreditAccount ? credit : debit;
        String description = String.format("Auto create accounting for transaction: %s, type: %s", transactionId, type);
        String descriptionOpposite = String.format("Auto create accounting for transaction: %s, type: %s", transactionId, typeOpposite);

        // Ban ghi doi ung
        ItemDTO itemDTO = ValidateUtils.resolveByCodeThenId(
                invTransactionDTO.getItemCode(), invTransactionDTO.getItemId(),
                refResponse.getItemDTOMap(), refResponse.getItemDTOByIdMap());
        String itemAccountId = getItemAccountByType(itemDTO, ApplicationConstants.ItemAccountType.ACCOUNT);

        if (ObjectUtils.isEmpty(itemAccountId)) {
            String field = isCreditAccount ? "debit" : "credit";
            ApplicationConstants.ValidationCode validationCode = isCreditAccount
                    ? ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit
                    : ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit;
            ValidateUtils.handleInfoMessages(showError, infoMessages, invTransactionDTO.getCheckId(), field,
                    validationCode);
            return false;
        }

        // Xet nguoc lai vao invTransactionDTO
        if (isCreditAccount) {
            invTransactionDTO.setDebit(itemAccountId);
        } else {
            invTransactionDTO.setCredit(itemAccountId);
        }

        if (ObjectUtils.isEmpty(invTransactionDTO.getDebit())) {
            ValidateUtils.handleInfoMessages(showError, infoMessages, invTransactionDTO.getCheckId(), "debit",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit);
            return false;
        }
        if (ObjectUtils.isEmpty(invTransactionDTO.getCredit())) {
            ValidateUtils.handleInfoMessages(showError, infoMessages, invTransactionDTO.getCheckId(), "credit",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit);
            return false;
        }

        Set<String> invalidAccounts = accountUsageValidator.findInvalidCodes(
                Arrays.asList(invTransactionDTO.getDebit(), invTransactionDTO.getCredit()),
                refResponse.getPostableAccountCodes());
        if (!invalidAccounts.isEmpty()) {
            ValidateUtils.handleInfoMessageText(
                    showError, infoMessages, invTransactionDTO.getCheckId(), "accounting",
                    accountUsageValidator.buildInvalidMessage(invalidAccounts));
            return false;
        }
        refResponse.getDeleteTransactionIds().add(transactionId);
        refResponse.getInvAccountingDTOs().add(
                InvAccountingDTO.create(context, invTransactionDTO, type, account, description));
        refResponse.getInvAccountingDTOs().add(
                InvAccountingDTO.create(context, invTransactionDTO, typeOpposite, itemAccountId, descriptionOpposite));
        return true;
    }

    /**
     * Hạch toán Nợ/Có duy nhất cho giao dịch Điều chuyển (TRN):
     * - Nợ (Debit): Lấy từ Nhóm hàng hóa (goods-group trong Category -> category.account_id via item.goods_group_id)
     * - Có (Credit): Lấy từ phần Cấu hình giao dịch (TransCoaDTO / credit) như GR, GI, ADJ
     */
    public boolean processTransferAccounting(
            RequestContext context,
            LotTransactionDTO sourceRow,
            LotTransactionDTO targetRow,
            ItemDTO sourceItem,
            ItemDTO targetItem,
            RefTransactionResponse refResponse
    ) {
        return processTransferAccounting(context, sourceRow, targetRow, sourceItem, targetItem, refResponse, true, new HashMap<>(), Optional.ofNullable(sourceRow.getCheckId()).orElse(sourceRow.getId()));
    }

    public boolean processTransferAccounting(
            RequestContext context,
            LotTransactionDTO sourceRow,
            LotTransactionDTO targetRow,
            ItemDTO sourceItem,
            ItemDTO targetItem,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Long checkId
    ) {
        // Lấy Tài khoản Kho (Debit) từ Nhóm hàng hóa
        String itemAccountId = getItemAccountByType(sourceItem, ApplicationConstants.ItemAccountType.ACCOUNT);
        if (ObjectUtils.isEmpty(itemAccountId)) {
            itemAccountId = getItemAccountByType(targetItem, ApplicationConstants.ItemAccountType.ACCOUNT);
        }

        // Lấy Tài khoản Có (Credit) từ cấu hình hoặc field credit
        String configCreditAccount = ObjectUtils.isNotEmpty(sourceRow.getCredit())
                ? sourceRow.getCredit()
                : targetRow.getCredit();

        if (ObjectUtils.isEmpty(configCreditAccount)) {
            configCreditAccount = itemAccountId; // Fallback nếu chưa truyền cấu hình đối ứng
        }

        boolean hasError = false;
        if (ObjectUtils.isEmpty(itemAccountId)) {
            ValidateUtils.handleInfoMessages(showError, infoMessages, checkId, "debit",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit);
            hasError = true;
        }
        if (ObjectUtils.isEmpty(configCreditAccount)) {
            ValidateUtils.handleInfoMessages(showError, infoMessages, checkId, "credit",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit);
            hasError = true;
        }

        if (hasError) {
            return false;
        }

        sourceRow.setDebit(itemAccountId);
        sourceRow.setCredit(configCreditAccount);
        targetRow.setDebit(itemAccountId);
        targetRow.setCredit(configCreditAccount);

        String refCode = ObjectUtils.isNotEmpty(sourceRow.getRefCode()) ? sourceRow.getRefCode() : String.valueOf(sourceRow.getId());
        String descDebit = String.format("Hạch toán Nợ TK Kho (%s) cho giao dịch điều chuyển %s", itemAccountId, refCode);
        String descCredit = String.format("Hạch toán Có TK Cấu hình (%s) cho giao dịch điều chuyển %s", configCreditAccount, refCode);

        refResponse.getInvAccountingDTOs().add(
                InvAccountingDTO.create(context, targetRow, AccountType.DEBIT.name(), itemAccountId, descDebit)
        );
        refResponse.getInvAccountingDTOs().add(
                InvAccountingDTO.create(context, sourceRow, AccountType.CREDIT.name(), configCreditAccount, descCredit)
        );
        return true;
    }

    public boolean processTransferAccounting(
            RequestContext context,
            LotTransactionDTO sourceRow,
            LotTransactionDTO targetRow,
            ItemDTO sourceItem,
            ItemDTO targetItem,
            RefTransactionResponse refResponse,
            ImportErrors errors
    ) {
        Long checkId = Optional.ofNullable(sourceRow.getCheckId()).orElse(sourceRow.getId());

        String itemAccountId = getItemAccountByType(sourceItem, ApplicationConstants.ItemAccountType.ACCOUNT);
        if (ObjectUtils.isEmpty(itemAccountId)) {
            itemAccountId = getItemAccountByType(targetItem, ApplicationConstants.ItemAccountType.ACCOUNT);
        }

        String configCreditAccount = ObjectUtils.isNotEmpty(sourceRow.getCredit())
                ? sourceRow.getCredit()
                : targetRow.getCredit();

        if (ObjectUtils.isEmpty(configCreditAccount)) {
            configCreditAccount = itemAccountId;
        }

        boolean hasError = false;
        if (ObjectUtils.isEmpty(itemAccountId)) {
            errors.addTransaction(
                    checkId,
                    "debit",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit
            );
            hasError = true;
        }
        if (ObjectUtils.isEmpty(configCreditAccount)) {
            errors.addTransaction(
                    checkId,
                    "credit",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit
            );
            hasError = true;
        }

        if (hasError) {
            return false;
        }

        sourceRow.setDebit(itemAccountId);
        sourceRow.setCredit(configCreditAccount);
        targetRow.setDebit(itemAccountId);
        targetRow.setCredit(configCreditAccount);

        String refCode = ObjectUtils.isNotEmpty(sourceRow.getRefCode()) ? sourceRow.getRefCode() : String.valueOf(sourceRow.getId());
        String descDebit = String.format("Hạch toán Nợ TK Kho (%s) cho giao dịch điều chuyển %s", itemAccountId, refCode);
        String descCredit = String.format("Hạch toán Có TK Cấu hình (%s) cho giao dịch điều chuyển %s", configCreditAccount, refCode);

        refResponse.getInvAccountingDTOs().add(
                InvAccountingDTO.create(context, targetRow, AccountType.DEBIT.name(), itemAccountId, descDebit)
        );
        refResponse.getInvAccountingDTOs().add(
                InvAccountingDTO.create(context, sourceRow, AccountType.CREDIT.name(), configCreditAccount, descCredit)
        );
        return true;
    }

    public void buildInvAccounting(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transactionDTO,
            ItemDTO itemDTO,
            TransCoaDTO transCoaDTO,
            List<InvAccountingDTO> invAccountingDTOs
    ) {
        if (transCoaDTO == null) return;

        // Set thông tin item
        if (ObjectUtils.isNotEmpty(itemDTO)) {
            transactionDTO.setItemCode(itemDTO.getCode());
            transactionDTO.setItemName(itemDTO.getName());
        }

        // Xac dinh chieu hach toan: GR, ADJ-IN => CREDIT; con lai DEBIT
        boolean isCredit = switch (ApplicationConstants.TransactionType.fromValue(headerDTO.getTransaction())) {
            case GR, ADJ_IN -> true;
            default -> false;
        };

        String typeMain = isCredit ? AccountType.CREDIT.name() : AccountType.DEBIT.name();
        String typeOpposite = isCredit ? AccountType.DEBIT.name() : AccountType.CREDIT.name();

        transactionDTO.setCoaId(transCoaDTO.getCoaId());
        transactionDTO.setSobId(transCoaDTO.getSetOfBooksId());

        // Tim kiem accountRef theo type (1 = DEBIT, 2 = CREDIT)
        int refType = isCredit ? AccountType.CREDIT.getValue() : AccountType.DEBIT.getValue();

        String accountId = transCoaDTO.getItems()
                .stream()
                .filter(i -> Objects.equals(i.getAccountRefType(), refType))
                .map(AccountRefDTO::getAccountCode)
                .findFirst()
                .orElse("");

        Long transactionId = transactionDTO.getId();
        String descMain = "Auto create accounting by GR for transaction: " + transactionId + ", type: " + typeMain;
        String descOpp = "Auto create accounting by GR for transaction: " + transactionId + ", type: " + typeOpposite;

        // Ghi so chinh
        InvAccountingDTO accountingMainDTO = InvAccountingDTO.create(
                context, transactionDTO, typeMain, accountId, descMain);

        // Ghi so doi ung
        String itemAccountId = getItemAccountByType(itemDTO, ApplicationConstants.ItemAccountType.ACCOUNT);

        if (ObjectUtils.isEmpty(itemAccountId)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account);
        }

        InvAccountingDTO accountingOppositeDTO = InvAccountingDTO.create(
                context, transactionDTO, typeOpposite, itemAccountId, descOpp);
        // Chỉ thêm cả cặp sau khi đủ tài khoản; đồng bộ GR không được lưu một vế Nợ/Có.
        applyDebitCredit(typeMain, transactionDTO, accountingMainDTO, accountingOppositeDTO);
        // Hach toan TK no cho item KM
        processDiscountItemAccount(context, itemDTO, accountingOppositeDTO, isCredit, transactionDTO);
        invAccountingDTOs.add(accountingMainDTO);
        invAccountingDTOs.add(accountingOppositeDTO);
    }

    public void buildInvAccounting(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transactionDTO,
            ItemDTO itemDTO,
            TransCoaDTO transCoaDTO,
            List<InvAccountingDTO> invAccountingDTOs,
            ImportErrors errors,
            Set<String> postableAccountCodes
    ) {
        if (transCoaDTO == null) return;

        // Set thông tin item
        if (ObjectUtils.isNotEmpty(itemDTO)) {
            transactionDTO.setItemCode(itemDTO.getCode());
            transactionDTO.setItemName(itemDTO.getName());
        }

        // Xac dinh chieu hach toan: GR, ADJ-IN => CREDIT; con lai DEBIT
        boolean isCredit = switch (ApplicationConstants.TransactionType.fromValue(headerDTO.getTransaction())) {
            case GR, ADJ_IN -> true;
            default -> false;
        };

        String typeMain = isCredit ? AccountType.CREDIT.name() : AccountType.DEBIT.name();
        String typeOpposite = isCredit ? AccountType.DEBIT.name() : AccountType.CREDIT.name();

        transactionDTO.setCoaId(transCoaDTO.getCoaId());
        transactionDTO.setSobId(transCoaDTO.getSetOfBooksId());

        // Tim kiem accountRef theo type (1 = DEBIT, 2 = CREDIT)
        int refType = isCredit ? AccountType.CREDIT.getValue() : AccountType.DEBIT.getValue();

        String accountId = refType == AccountType.CREDIT.getValue() ? transactionDTO.getCredit() : transactionDTO.getDebit();

        if (ObjectUtils.isEmpty(accountId)) {
            if (isCredit) {
                errors.addTransaction(
                        transactionDTO.getCheckId(),
                        "credit",
                        ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit
                );
            } else {
                errors.addTransaction(
                        transactionDTO.getCheckId(),
                        "debit",
                        ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit
                );
            }
            return;
        }

        // Lay danh sach tai khoan
        List<AccountRefDTO> accountRefDTOs = transCoaDTO.getItems()
                .stream()
                .filter(i -> Objects.equals(i.getAccountRefType(), refType)
                        && Objects.equals(i.getAccountCode(), accountId))
                .toList();

        if (ObjectUtils.isEmpty(accountRefDTOs)) {
            errors.addTransaction(
                    transactionDTO.getCheckId(),
                    isCredit ? "credit" : "debit",
                    ApplicationConstants.ValidationCode.inv_transaction_validate_not_found_account_id_detail,
                    accountId,
                    isCredit ? "Có" : "Nợ"
            );
            return;
        }

        Long transactionId = transactionDTO.getId();
        String descMain = "Auto create accounting by GR for transaction: " + transactionId + ", type: " + typeMain;
        String descOpp = "Auto create accounting by GR for transaction: " + transactionId + ", type: " + typeOpposite;

        // Ghi so chinh
        InvAccountingDTO accountingMainDTO = InvAccountingDTO.create(
                context, transactionDTO, typeMain, accountId, descMain);

        // Ghi so doi ung
        String itemAccountId = getItemAccountByType(itemDTO, ApplicationConstants.ItemAccountType.ACCOUNT);

        if (ObjectUtils.isEmpty(itemAccountId)) {
            errors.addTransaction(
                    transactionDTO.getCheckId(),
                    "itemId",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account,
                    headerDTO.getTransCode()
            );
            return;
        }

        InvAccountingDTO accountingOppositeDTO = InvAccountingDTO.create(
                context, transactionDTO, typeOpposite, itemAccountId, descOpp);

        applyDebitCredit(typeMain, transactionDTO, accountingMainDTO, accountingOppositeDTO, errors);
        Set<String> invalidAccounts = accountUsageValidator.findInvalidCodes(
                Arrays.asList(transactionDTO.getDebit(), transactionDTO.getCredit()),
                postableAccountCodes);
        if (!invalidAccounts.isEmpty()) {
            errors.addTransaction(
                    transactionDTO.getCheckId(), "accounting",
                    ApplicationConstants.ValidationCode.inv_accounting_account_not_postable,
                    String.join(", ", invalidAccounts));
            return;
        }
        invAccountingDTOs.add(accountingMainDTO);
        invAccountingDTOs.add(accountingOppositeDTO);
    }

    public void validateTransactionPostingAccounts(
            RequestContext context,
            InvTransactionDTO transactionDTO,
            Set<String> postableAccountCodes,
            String source
    ) {
        accountUsageValidator.validateCodes(
                context,
                Arrays.asList(transactionDTO.getDebit(), transactionDTO.getCredit()),
                postableAccountCodes,
                source
        );
    }

    public void buildInvAccounting(
            RequestContext context,
            HeaderRequest request,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transactionDTO,
            ItemDTO itemDTO,
            TransCoaDTO transCoaDTO,
            List<InvAccountingDTO> results,
            boolean isThrow
    ) {
        if (transCoaDTO == null) return;

        enrichItemInfo(transactionDTO, itemDTO);

        boolean isCredit = isCreditTransaction(headerDTO, transactionDTO);
        String typeMain = isCredit ? AccountType.CREDIT.name() : AccountType.DEBIT.name();
        String typeOpp = isCredit ? AccountType.DEBIT.name() : AccountType.CREDIT.name();

        transactionDTO.setCoaId(transCoaDTO.getCoaId());
        transactionDTO.setSobId(transCoaDTO.getSetOfBooksId());

        Long transactionId = transactionDTO.getId();

        // Lay thong tin AccountID
        String accountId = getAccountFromCoa(transCoaDTO, isCredit);
        String itemAccountId = getItemAccountByType(itemDTO, ApplicationConstants.ItemAccountType.ACCOUNT);
        String cogsAccountId = getItemAccountByType(itemDTO, ApplicationConstants.ItemAccountType.COGS);

        log.info("AccountID: {}, ItemAccountID: {}, CogsAccountID: {}, transactionId: {}",
                accountId, itemAccountId, cogsAccountId, transactionId);

        // Validate
        if (isInvalid(accountId, typeMain, request, headerDTO, isThrow)) return;
        if (isInvalid(itemAccountId, typeOpp, request, headerDTO, isThrow)) return;
        if (isInvalid(cogsAccountId, typeOpp, request, headerDTO, isThrow)) return;

        String descMain = buildDescription(transactionId, typeMain);
        String descOpp = buildDescription(transactionId, typeOpp);

        // Build Account
        InvAccountingDTO mainDTO = InvAccountingDTO.create(
                context, transactionDTO, typeMain, accountId, descMain
        );

        InvAccountingDTO oppositeDTO = InvAccountingDTO.create(
                context, transactionDTO, typeOpp, itemAccountId, descOpp
        );

        // Build Account COGS
        InvAccountingDTO mainCogs = InvAccountingDTO.createCogs(
                context, transactionDTO, typeMain, accountId, descMain, headerDTO.getTransaction()
        );

        InvAccountingDTO oppositeCogs = InvAccountingDTO.createCogs(
                context, transactionDTO, typeOpp, cogsAccountId, descOpp, headerDTO.getTransaction()
        );

        // Add result
        results.add(mainDTO);
        results.add(oppositeDTO);
        results.add(mainCogs);
        results.add(oppositeCogs);

        applyDebitCredit(request, headerDTO, transactionDTO, mainDTO, oppositeDTO, isCredit, isThrow);
    }

    private boolean isInvalid(String accountId, String type,
                              HeaderRequest request,
                              InvHeaderDTO headerDTO,
                              boolean isThrow) {
        if (ObjectUtils.isEmpty(accountId)) {
            ValidateUtils.handleErrorByKey(
                    request.getErrors(),
                    headerDTO.getCode(),
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account,
                    isThrow,
                    String.format("%s%s", type, accountId)
            );
            return true;
        }
        return false;
    }

    private void enrichItemInfo(InvTransactionDTO transactionDTO, ItemDTO itemDTO) {
        if (ObjectUtils.isEmpty(itemDTO)) return;

        transactionDTO.setItemCode(itemDTO.getCode());
        transactionDTO.setItemName(itemDTO.getName());
    }

    private boolean isCreditTransaction(InvHeaderDTO headerDTO, InvTransactionDTO transactionDTO) {
        ApplicationConstants.TransactionType transType = ApplicationConstants.TransactionType.fromValue(headerDTO.getTransaction());
        if (transType == ApplicationConstants.TransactionType.TRN) {
            return Objects.equals(ApplicationConstants.TransferType.TARGET.getValue(),
                    Optional.ofNullable(transactionDTO.getRefType()).orElse("").toLowerCase());
        }
        return switch (transType) {
            case GR, ADJ_IN -> true;
            default -> false;
        };
    }

    private String getAccountFromCoa(TransCoaDTO transCoaDTO, boolean isCredit) {
        int refType = isCredit
                ? AccountType.CREDIT.getValue()
                : AccountType.DEBIT.getValue();

        return transCoaDTO.getItems()
                .stream()
                .filter(i -> Objects.equals(i.getAccountRefType(), refType))
                .map(AccountRefDTO::getAccountCode)
                .findFirst()
                .orElse(StringUtils.EMPTY);
    }

    private String getItemAccountByType(ItemDTO itemDTO, ApplicationConstants.ItemAccountType type) {
        if (ObjectUtils.isEmpty(itemDTO) || type == null) {
            return null;
        }

        return switch (type) {
            case ACCOUNT -> defaultIfBlank(itemDTO.getAccountId());
            case REVENUE -> defaultIfBlank(itemDTO.getRevenueAccount());
            case COGS -> defaultIfBlank(itemDTO.getCogsAccount());
        };
    }

    private String defaultIfBlank(String value) {
        return ObjectUtils.isEmpty(value) ? null : value;
    }

    private String buildDescription(Long transactionId, String type) {
        return "Auto create accounting for transaction: " + transactionId + ", type: " + type;
    }

    private void applyDebitCredit(
            String typeMain,
            InvTransactionDTO transactionDTO,
            InvAccountingDTO mainDTO,
            InvAccountingDTO oppositeDTO
    ) {
        // Set Debit/Credit ve transaction
        if (typeMain.equals(AccountType.DEBIT.name())) {
            transactionDTO.setDebit(mainDTO.getAccounting());
            transactionDTO.setCredit(oppositeDTO.getAccounting());
        } else {
            transactionDTO.setCredit(mainDTO.getAccounting());
            transactionDTO.setDebit(oppositeDTO.getAccounting());
        }

        if (ObjectUtils.isEmpty(transactionDTO.getDebit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit);
        }
        if (ObjectUtils.isEmpty(transactionDTO.getCredit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit);
        }
    }

    private void applyDebitCredit(
            String typeMain,
            InvTransactionDTO transactionDTO,
            InvAccountingDTO mainDTO,
            InvAccountingDTO oppositeDTO,
            ImportErrors errors
    ) {
        // Set Debit/Credit ve transaction
        if (typeMain.equals(AccountType.DEBIT.name())) {
            transactionDTO.setDebit(mainDTO.getAccounting());
            transactionDTO.setCredit(oppositeDTO.getAccounting());
        } else {
            transactionDTO.setCredit(mainDTO.getAccounting());
            transactionDTO.setDebit(oppositeDTO.getAccounting());
        }

        if (ObjectUtils.isEmpty(transactionDTO.getDebit())) {
            errors.addTransaction(
                    transactionDTO.getCheckId(),
                    "accountId",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit
            );
            return;
        }
        if (ObjectUtils.isEmpty(transactionDTO.getCredit())) {
            errors.addTransaction(
                    transactionDTO.getCheckId(),
                    "accountId",
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit
            );
        }
    }

    private void applyDebitCredit(
            HeaderRequest request,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transactionDTO,
            InvAccountingDTO mainDTO,
            InvAccountingDTO oppositeDTO,
            boolean isCredit,
            boolean isThrow
    ) {
        if (isCredit) {
            transactionDTO.setCredit(mainDTO.getAccounting());
            transactionDTO.setDebit(oppositeDTO.getAccounting());
        } else {
            transactionDTO.setDebit(mainDTO.getAccounting());
            transactionDTO.setCredit(oppositeDTO.getAccounting());
        }

        if (ObjectUtils.isEmpty(transactionDTO.getDebit())) {
            ValidateUtils.handleErrorByKey(
                    request.getErrors(),
                    headerDTO.getCode(),
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_debit,
                    isThrow
            );
        }
        if (ObjectUtils.isEmpty(transactionDTO.getCredit())) {
            ValidateUtils.handleErrorByKey(
                    request.getErrors(),
                    headerDTO.getCode(),
                    ApplicationConstants.ValidationCode.inv_accounting_validate_not_found_account_credit,
                    isThrow
            );
        }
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

    @Transactional(readOnly = true)
    public Map<Long, List<InvAccountingDTO>> getDTOMapByTransactionIds(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }
        try (Stream<InvAccounting> stream = invAccountingRepo.getInvAccounting(
                context.getCompanyId(), transactionIds)) {
            return stream
                    .map(this::toDTO)
                    .collect(Collectors.groupingBy(InvAccountingDTO::getInvTransactionId));
        }
    }

    private InvAccountingDTO toDTO(InvAccounting accounting) {
        return InvAccountingDTO.builder()
                .id(accounting.getId())
                .invTransactionId(accounting.getInvTransactionId())
                .lotTransactionId(accounting.getLotTransactionId())
                .accounting(accounting.getAccounting())
                .segmentId(accounting.getSegmentId())
                .type(accounting.getType())
                .refType(accounting.getRefType())
                .amount(accounting.getAmount())
                .coaId(accounting.getCoaId())
                .sobId(accounting.getSobId())
                .description(accounting.getDescription())
                .secondaryCostElementId(accounting.getSecondaryCostElementId())
                .companyId(accounting.getCompanyId())
                .createDate(accounting.getCreateDate())
                .createBy(accounting.getCreateBy())
                .modifiedDate(accounting.getModifiedDate())
                .updateBy(accounting.getUpdateBy())
                .version(accounting.getVersion())
                .status(accounting.getStatus())
                .build();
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

    @Transactional(readOnly = true)
    public Stream<AccountResponse> getInvAccountByHeader(RequestContext context, InvHeader invHeader) {
        return mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountByHeader(context.getCompanyId(), invHeader.getId())).stream();
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getInvAccountByHeader(RequestContext context, Long headerId) {
        try (Stream<AccountResponse> stream = mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountByHeader(context.getCompanyId(), headerId)).stream()) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getInvAccountBy(RequestContext context, Long headerId, String refType) {
        refType = Optional.ofNullable(refType).orElse("#");
        try (Stream<AccountResponse> stream = mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountBy(context.getCompanyId(), headerId, refType)).stream()) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Stream<AccountResponse> getAccountByTransactionIds(RequestContext context, Set<Long> transactionIds) {
        return mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountByTransactionIds(context.getCompanyId(), transactionIds)).stream();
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

    @Transactional(readOnly = true)
    public List<InvAccounting> getByIds(RequestContext context, List<Long> invAccountIds) {
        return invAccountingRepo.findByCompanyIdAndIdInAndStatus(context.getCompanyId(), invAccountIds, Constants.ENTITY_ACTIVE);
    }

    private void processDiscountItemAccount(RequestContext context,
                                            ItemDTO item,
                                            InvAccountingDTO accountingOppositeDTO,
                                            Boolean isCredit,
                                            InvTransactionDTO transactionDTO){

        log.info("Process discount item accounting");
        // TK Nợ lấy từ TK triết khấu từ MD nhóm hàng hóa
        if (isCredit && Boolean.TRUE.equals(transactionDTO.getIsDiscountItem())){
            Map<Long, CategoryDetailsDTO> groups = mdCatalog.categoriesByIds(context, Set.of(item.getGoodsGroupId()));
            log.info("Process discount item accounting groups {}", groups.size());
            CategoryDetailsDTO group = groups.get(item.getGoodsGroupId());

            if (group != null){
                CategoryInfoDTO info = group.getInfo();
                if (info != null && info.getPurchaseDiscountAccount() != null){
                    accountingOppositeDTO.setAccounting(info.getPurchaseDiscountAccount());
                }
            }
        }
    }



}
