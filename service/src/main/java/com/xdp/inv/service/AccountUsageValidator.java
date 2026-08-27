package com.xdp.inv.service;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Kiem tra tai khoan duoc phep dinh khoan theo danh sach tai khoan cap la cua MD. */
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountUsageValidator {

    private final ExecuteErpMdService executeErpMdService;

    public void validateDTOs(RequestContext context, Collection<InvAccountingDTO> accounts, String source) {
        validateCodes(context, extractCodes(accounts, InvAccountingDTO::getAccounting), source);
    }

    public void validateEntities(RequestContext context, Collection<InvAccounting> accounts, String source) {
        validateCodes(context, extractCodes(accounts, InvAccounting::getAccounting), source);
    }

    public void validateResponses(RequestContext context, Collection<AccountResponse> accounts, String source) {
        validateCodes(context, extractCodes(accounts, AccountResponse::getAccounting), source);
    }

    public void validateCodes(RequestContext context, Collection<String> accountCodes, String source) {
        Set<String> requestedCodes = normalizeCodes(accountCodes);
        if (requestedCodes.isEmpty()) {
            log.info("[LEAF_ACCOUNT][SKIP] companyId={} source={} reason=no-account-code",
                    context.getCompanyId(), source);
            return;
        }

        Set<String> invalidCodes = findInvalidCodes(requestedCodes, loadPostableAccountCodes(context, source));
        if (!invalidCodes.isEmpty()) {
            log.warn("[LEAF_ACCOUNT][REJECT] companyId={} requester={} source={} invalidAccounts={} requestedAccounts={}",
                    context.getCompanyId(), context.getRequester(), source, invalidCodes, requestedCodes);
            throw new BusinessException(buildInvalidMessage(invalidCodes));
        }

        log.info("[LEAF_ACCOUNT][ACCEPT] companyId={} requester={} source={} accountCount={} accounts={}",
                context.getCompanyId(), context.getRequester(), source, requestedCodes.size(), requestedCodes);
    }

    public Set<String> loadPostableAccountCodes(RequestContext context, String source) {
        try {
            List<AccountRefDTO> leafAccounts = executeErpMdService.getActiveLeafAccounts(context);
            if (leafAccounts == null) {
                log.error("[LEAF_ACCOUNT][MD_INVALID_RESPONSE] companyId={} requester={} source={} response=null",
                        context.getCompanyId(), context.getRequester(), source);
                throw new BusinessException("MD leaf-account API returned null data");
            }
            Set<String> allowedCodes = extractCodes(leafAccounts, AccountRefDTO::getAccountCode);
            log.info("[LEAF_ACCOUNT][SNAPSHOT] companyId={} requester={} source={} accountCount={}",
                    context.getCompanyId(), context.getRequester(), source, allowedCodes.size());
            return Set.copyOf(allowedCodes);
        } catch (BusinessException exception) {
            log.error("[LEAF_ACCOUNT][SNAPSHOT_FAILED] companyId={} requester={} source={} error={}",
                    context.getCompanyId(), context.getRequester(), source, exception.getMessage(), exception);
            throw exception;
        } catch (Exception exception) {
            log.error("[LEAF_ACCOUNT][SNAPSHOT_FAILED] companyId={} requester={} source={} error={}",
                    context.getCompanyId(), context.getRequester(), source, exception.getMessage(), exception);
            throw new BusinessException("Cannot load posting accounts from MD", exception);
        }
    }

    public Set<String> findInvalidCodes(Collection<String> accountCodes, Set<String> postableAccountCodes) {
        Set<String> invalidCodes = new LinkedHashSet<>(normalizeCodes(accountCodes));
        invalidCodes.removeAll(postableAccountCodes == null ? Set.of() : postableAccountCodes);
        return invalidCodes;
    }

    public void validateCodes(
            RequestContext context, Collection<String> accountCodes,
            Set<String> postableAccountCodes, String source
    ) {
        Set<String> requestedCodes = normalizeCodes(accountCodes);
        Set<String> invalidCodes = findInvalidCodes(requestedCodes, postableAccountCodes);
        if (!invalidCodes.isEmpty()) {
            log.warn("[LEAF_ACCOUNT][REJECT] companyId={} requester={} source={} invalidAccounts={} requestedAccounts={}",
                    context.getCompanyId(), context.getRequester(), source, invalidCodes, requestedCodes);
            throw new BusinessException(buildInvalidMessage(invalidCodes));
        }
        log.info("[LEAF_ACCOUNT][ACCEPT] companyId={} requester={} source={} accountCount={} accounts={}",
                context.getCompanyId(), context.getRequester(), source, requestedCodes.size(), requestedCodes);
    }

    public String buildInvalidMessage(Collection<String> invalidCodes) {
        return MessageContext.getMessage(
                ApplicationConstants.ValidationCode.inv_accounting_account_not_postable.getMsg(),
                new Object[]{String.join(", ", normalizeCodes(invalidCodes))}
        );
    }

    public Set<String> findInvalidCodes(RequestContext context, Collection<String> accountCodes, String source) {
        Set<String> requestedCodes = normalizeCodes(accountCodes);
        if (requestedCodes.isEmpty()) {
            return Set.of();
        }
        return findInvalidCodes(requestedCodes, loadPostableAccountCodes(context, source));
    }

    private <T> Set<String> extractCodes(Collection<T> values, Function<T, String> extractor) {
        if (ObjectUtils.isEmpty(values)) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        values.stream()
                .filter(Objects::nonNull)
                .map(extractor)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .forEach(result::add);
        return result;
    }

    private Set<String> normalizeCodes(Collection<String> accountCodes) {
        return extractCodes(accountCodes, Function.identity());
    }
}
