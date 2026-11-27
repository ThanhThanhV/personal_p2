package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.repository.CoElementRepo;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.InvAccountDTO;
import com.xdp.scm_inv.sdk.dto.erp.ManagementAccountDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class CoElementService {
    private final CoElementRepo repo;
    private final MdInventoryCatalog mdCatalog;
    private final InvAccountingRepo invAccountingRepo;
    private final MasterDataService masterDataService;

    @Transactional(readOnly = true)
    public List<InvAccountDTO> getByHeaderId(RequestContext context, Long headerId) {

        try (Stream<AccountResponse> stream = mdCatalog.readCatalogRows(context, invAccountingRepo.getInvAccountByHeader(context.getCompanyId(), headerId)).stream()) {
            List<InvAccountDTO> accounts = stream.map(e -> JsonObject.mapFrom(e).mapTo(InvAccountDTO.class)).toList();
            if (accounts.isEmpty()) {
                return Collections.emptyList();
            }
            Map<Long, InvAccountDTO> accountMap = accounts.stream().collect(Collectors.toMap(InvAccountDTO::getId, dto -> dto));
            Map<String, ManagementAccountDTO> managementAccounts = masterDataService.getManagementAccounting(context);
            List<Long> invAccountIds = accounts.stream().map(InvAccountDTO::getId).toList();
            List<CoElement> coElements = repo.findByCompanyIdAndInvAccountIdIn(context.getCompanyId(), invAccountIds);
            Map<Long, List<CoElement>> elementMap = coElements.stream().collect(Collectors.groupingBy(CoElement::getInvAccountId));

            List<InvAccountDTO> result = new ArrayList<>();
            Set<Long> addedIds = new HashSet<>();

            if (!managementAccounts.isEmpty()) {
                for (String accountCode : managementAccounts.keySet()) {
                    accounts.stream().filter(a -> CompareUtil.compare(a.getAccounting(), accountCode)).forEach(dto -> {
                                applyElements(dto, elementMap.get(dto.getId()));
                                result.add(dto);
                                addedIds.add(dto.getId());
                            });
                }
            }

            elementMap.forEach((invAccountId, elements) -> {
                if (addedIds.contains(invAccountId)) {
                    return;
                }
                InvAccountDTO dto = accountMap.get(invAccountId);
                if (dto != null) {
                    applyElements(dto, elements);
                    result.add(dto);
                }
            });

            return result;
        }
    }

    private void applyElements(InvAccountDTO dto, List<CoElement> elements) {
        if (elements == null || elements.isEmpty()) {
            return;
        }
        Map<Long, Long> elementMap = elements.stream().collect(Collectors.toMap(CoElement::getSegmentId, CoElement::getSegmentValueId));
        dto.setElements(elementMap);
    }

    @Transactional
    public void create(RequestContext context, List<InvAccountDTO> request) {
        if (request == null || request.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        Map<Long, Map<Long, Long>> req = new HashMap<>();
        for (InvAccountDTO dto : request) {
            req.put(dto.getId(), dto.getElements());
        }

        Set<Long> deleteIds = new HashSet<>();
        List<CoElement> elementsToSave = new ArrayList<>();
        Set<Long> invAccountIds = req.keySet();

        List<InvAccounting> invAccountingS = invAccountingRepo.findByCompanyIdAndIdInAndStatus(context.getCompanyId(), new ArrayList<>(invAccountIds), Constants.ENTITY_ACTIVE);
        List<InvAccounting> saveInvAccounting = new ArrayList<>();
        for (InvAccountDTO invAccountDTO : request) {
            InvAccounting invAccounting = invAccountingS.stream().filter(e -> e.getId().equals(invAccountDTO.getId())).findFirst().orElse(null);
            if (invAccounting == null) {
                continue;
            }
            invAccounting.setSecondaryCostElementId(invAccountDTO.getSecondaryCostElementId());
            saveInvAccounting.add(invAccounting);
        }
        if (!saveInvAccounting.isEmpty()) {
            invAccountingRepo.saveAll(saveInvAccounting);
        }
        List<CoElement> existingElements = repo.findByCompanyIdAndInvAccountIdIn(context.getCompanyId(), new ArrayList<>(invAccountIds));

        Map<Long, Map<Long, CoElement>> existingMap = existingElements.stream().collect(Collectors.groupingBy(
                CoElement::getInvAccountId,
                Collectors.toMap(CoElement::getSegmentId, e -> e)
        ));

        for (Map.Entry<Long, Map<Long, Long>> entry : req.entrySet()) {
            Long invAccountId = entry.getKey();
            Map<Long, Long> segmentMap = entry.getValue();

            Map<Long, CoElement> existingBySegment = existingMap.getOrDefault(invAccountId, Collections.emptyMap());
            if (segmentMap == null || segmentMap.isEmpty()) {
                existingBySegment.values().forEach(e -> deleteIds.add(e.getId()));
                continue;
            }

            for (Map.Entry<Long, Long> segmentEntry : segmentMap.entrySet()) {
                Long segmentId = segmentEntry.getKey();
                Long segmentValueId = segmentEntry.getValue();

                CoElement existing = existingBySegment.get(segmentId);

                if (existing == null) {
                    elementsToSave.add(CoElement.of(context, invAccountId, segmentId, segmentValueId));
                    continue;
                }

                if (!Objects.equals(existing.getSegmentValueId(), segmentValueId)) {
                    existing.update(context, segmentValueId);
                    elementsToSave.add(existing);
                }
            }

            for (CoElement existing : existingBySegment.values()) {
                if (!segmentMap.containsKey(existing.getSegmentId())) {
                    deleteIds.add(existing.getId());
                }
            }
        }

        if (!deleteIds.isEmpty()) {
            repo.deleteByIdIn(new ArrayList<>(deleteIds));
        }

        if (!elementsToSave.isEmpty()) {
            repo.saveAll(elementsToSave);
        }
    }

    @Transactional(readOnly = true)
    public List<CoElement> getByInvAccountIds(RequestContext context, List<Long> invAccountIds) {
        return repo.findByCompanyIdAndInvAccountIdIn(context.getCompanyId(), invAccountIds);
    }
}
