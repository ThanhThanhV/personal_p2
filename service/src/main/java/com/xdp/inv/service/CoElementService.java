package com.xdp.inv.service;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.repository.CoElementRepo;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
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
    private final InvAccountingRepo invAccountingRepo;
    private final MasterDataService masterDataService;

    @Transactional(readOnly = true)
    public List<InvAccountDTO> getByHeaderId(RequestContext context, Long headerId) {
        Stream<AccountResponse> accountResponses = invAccountingRepo.getInvAccountByHeader(context.getCompanyId(), headerId);
        List<AccountResponse> collect = accountResponses.toList();
        if (collect.isEmpty()) {
            return new ArrayList<>();
        }
        List<InvAccountDTO> data = collect.stream().map(e -> JsonObject.mapFrom(e).mapTo(InvAccountDTO.class)).toList();
        List<InvAccountDTO> result = new ArrayList<>();
        Map<String, ManagementAccountDTO> managementAccountDTOs = masterDataService.getManagementAccounting(context);
        List<Long> invAccountIds = data.stream().map(InvAccountDTO::getId).toList();
        List<CoElement> elementExists = repo.findByCompanyIdAndInvAccountIdIn(context.getCompanyId(), invAccountIds);
        if (managementAccountDTOs.isEmpty()) {
            if (elementExists.isEmpty()) {
                return new ArrayList<>();
            } else {
                Set<Long> createdIds = elementExists.stream().map(CoElement::getInvAccountId).collect(Collectors.toSet());
                for (Long createdId : createdIds) {
                    InvAccountDTO dto = data.stream().filter(item -> item.getId().equals(createdId)).findFirst().orElse(null);
                    if (dto != null) {
                        List<CoElement> coElements = elementExists.stream().filter(item -> item.getInvAccountId().equals(createdId)).toList();
                        if (!coElements.isEmpty()) {
                            Map<Long, Long> mapElement = coElements.stream().collect(Collectors.toMap(CoElement::getSegmentId, CoElement::getSegmentValueId));
                            dto.setElements(mapElement);
                            result.add(dto);
                        }

                    }
                }
            }
        } else {
            Set<String> accountCodes = managementAccountDTOs.keySet();
            for (String accountCode : accountCodes) {
                List<InvAccountDTO> invAccountDTOS = data.stream().filter(e -> CompareUtil.compare(e.getAccounting(), accountCode)).toList();
                ManagementAccountDTO managementAccountDTO = managementAccountDTOs.get(accountCode);
                for (InvAccountDTO invAccountDTO : invAccountDTOS) {
                    if (!elementExists.isEmpty()) {
                        List<CoElement> coElements = elementExists.stream().filter(item -> item.getInvAccountId().equals(invAccountDTO.getId())).toList();
                        if (!coElements.isEmpty()) {
                            Map<Long, Long> mapElement = coElements.stream().collect(Collectors.toMap(CoElement::getSegmentId, CoElement::getSegmentValueId));
                            invAccountDTO.setElements(mapElement);
                        }
                    }
                    invAccountDTO.setAccountName(managementAccountDTO.getAccountName());
                    result.add(invAccountDTO);
                }

            }
        }
        return result;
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
}
