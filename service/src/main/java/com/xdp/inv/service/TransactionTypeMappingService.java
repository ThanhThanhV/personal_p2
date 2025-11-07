package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.TransactionTypeMapping;
import com.xdp.inv.repository.TransactionTypeMappingRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class TransactionTypeMappingService {

    final TransactionTypeMappingRepo transactionTypeMappingRepo;

    public void create(RequestContext context, InvHeader invHeader) {
        if (ObjectUtils.isEmpty(invHeader.getTransType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_trans_code);
        }
        String type = invHeader.getTransType().contains("-") ? invHeader.getTransType().split("-", 2)[0] : invHeader.getTransType();
        String code = StringUtils.defaultIfBlank(invHeader.getCode(), "UNKNOWN_CODE");
        String refType = StringUtils.defaultIfBlank(invHeader.getTransCode(), "UNKNOWN_REF");
        TransactionTypeMapping mapping = TransactionTypeMapping.of(context, code, refType, type);
        transactionTypeMappingRepo.save(mapping);
    }

}
