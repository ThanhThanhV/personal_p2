package com.xdp.inv.service;

import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.Involve;
import com.xdp.inv.repository.InvolveRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.SiteDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @deprecated Service Involve legacy chờ gỡ sau chuyển danh mục sang MD.
 * Web/Mobile InvAudit không còn lưu Involve; class này giữ adapter danh mục cũ trong thời gian chuyển đổi.
 */
@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
public class InvolveService {

    private final InvolveRepo involveRepo;

    @Transactional
    public void replaceSiteMembers(RequestContext context, Long siteId, Map<String, List<String>> members) {
        if (members == null) return;
        Set<Involve> current = involveRepo.findByEntityAndEntityId("Site", siteId).stream()
                .filter(row -> context.getCompanyId().equals(row.getCompanyId())).collect(Collectors.toSet());
        SiteDTO dto = SiteDTO.builder().id(siteId).involves(members).build();
        Map<String, Involve> expected = Involve.of(context, "Site", siteId, dto).stream()
                .collect(Collectors.toMap(Involve::getHashKey, Function.identity()));
        Map<String, Involve> previous = current.stream().collect(Collectors.toMap(Involve::getHashKey, Function.identity()));
        involveRepo.deleteAll(current.stream().filter(row -> !expected.containsKey(row.getHashKey())).toList());
        involveRepo.saveAll(expected.values().stream().filter(row -> !previous.containsKey(row.getHashKey())).toList());
    }

    public void createInvolve(RequestContext context, String entity, Long entityId, Map<String, Map<String, Map<String, Object>>> involves) {
        if (involves != null && !involves.isEmpty()) {
            List<Involve> involveList = Involve.of(context, entity, entityId, involves);
            involveRepo.saveAll(involveList);
        }
    }

    public Map<String, Map<String, Map<String, Object>>> createInvolveMobile(
            RequestContext context,
            String entity,
            Long entityId,
            Map<String, Map<String, Map<String, Object>>> involves) {
        if (involves == null || involves.isEmpty()) {
            return involves;
        }

        List<Involve> involveList = Involve.of(
                context,
                entity,
                entityId,
                involves
        );

        involveRepo.saveAll(involveList);

        return involves;
    }

    @Transactional
    @Deprecated(forRemoval = true)
    public void updateInvolves(RequestContext context, String entity, SiteDTO request) {
        //check involves
        if (request != null && request.getInvolves() != null && !request.getInvolves().isEmpty()) {
            Set<Involve> exitsInvolves = involveRepo.findByEntityAndEntityId(entity, request.getId());
            List<Involve> newInvolves = Involve.of(context, entity, request.getId(), request);
            Map<String, Involve> existInvolveMapper = exitsInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            Map<String, Involve> newInvolveMapper = newInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            compareInvolves(existInvolveMapper, newInvolveMapper);
        }
    }

    public void updateInvolve(RequestContext context, String entity, Long entityId, Map<String, Map<String, Map<String, Object>>> involves) {
        if (involves != null && !involves.isEmpty()) {
            Set<Involve> exitsInvolves = involveRepo.findByEntityAndEntityId(entity, entityId);
            List<Involve> newInvolves = Involve.of(context, entity, entityId, involves);
            Map<String, Involve> existInvolveMapper = exitsInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            Map<String, Involve> newInvolveMapper = newInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            compareInvolves(existInvolveMapper, newInvolveMapper);
        }
    }

    public Map<String, Map<String, Map<String, Object>>> updateInvolveMobile(
            RequestContext context,
            String entity,
            Long entityId,
            Map<String, Map<String, Map<String, Object>>> involves
    ) {
        if (involves != null && !involves.isEmpty()) {
            Set<Involve> exitsInvolves = involveRepo.findByEntityAndEntityId(entity, entityId);

            List<Involve> newInvolves = Involve.of(context, entity, entityId, involves);

            Map<String, Involve> existInvolveMapper = exitsInvolves.stream()
                            .collect(Collectors.toMap(
                                    Involve::getHashKey,
                                    involve -> involve
                            ));

            Map<String, Involve> newInvolveMapper = newInvolves.stream()
                            .collect(Collectors.toMap(
                                    Involve::getHashKey,
                                    involve -> involve
                            ));

            compareInvolves(existInvolveMapper, newInvolveMapper);
        }

        return involves;
    }

    @Transactional(readOnly = true)
    public Set<Involve> findById(RequestContext context, String entity, Long id) {
        return involveRepo.findByEntityAndEntityId(entity, id);
    }


    private void compareInvolves(Map<String, Involve> exitInvolves, Map<String, Involve> newInvolves) {
        // new involves
        Map<String, Involve> added = new HashMap<>(newInvolves);
        added.keySet().removeAll(exitInvolves.keySet());
        log.info("Added Involves: {}", added);
        // remove involves
        Map<String, Involve> removed = new HashMap<>(exitInvolves);
        removed.keySet().removeAll(newInvolves.keySet());
        log.info("Removed Involves: {}", removed);
        // update involves
        Map<String, Involve> updated = newInvolves.entrySet().stream()
                .filter(entry -> exitInvolves.containsKey(entry.getKey()))
                .filter(entry -> !entry.getValue().equals(exitInvolves.get(entry.getKey())))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        log.info("Updated Involves: {}", updated);
        if (!removed.isEmpty()) {
            Map<String, Map<String, List<String>>> collect = removed.values().stream()
                    .collect(Collectors.groupingBy(Involve::getInvolveType,
                            Collectors.groupingBy(Involve::getRole,
                                    Collectors.mapping(Involve::getInvolveId, Collectors.toList())))
                    );
            involveRepo.deleteAll(removed.values());
        }
        if (!added.isEmpty()) {
            Map<String, Map<String, List<String>>> collect = added.values().stream()
                    .collect(Collectors.groupingBy(Involve::getInvolveType,
                            Collectors.groupingBy(Involve::getRole,
                                    Collectors.mapping(Involve::getInvolveId, Collectors.toList())))
                    );
            involveRepo.saveAll(added.values());
        }
    }


    @Transactional
    @Deprecated(forRemoval = true)
    public void saveAll(List<Involve> involve) {
        involveRepo.saveAll(involve);
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public List<Involve> findSiteRolesByUid(Set<Long> siteIds, RequestContext context) {
        if (siteIds == null || siteIds.isEmpty()) return new ArrayList<>();
        return involveRepo.findSiteRolesByUid(siteIds, context.getRequester(), context.getCompanyId());
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Set<Long> findAllowedSiteIdsByUid(RequestContext context) {
        return involveRepo.findAllowedSiteIdsByUid(context.getCompanyId(), context.getRequester());
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Set<String> findMemberUidsBySiteIds(Set<Long> siteIds) {
        if (siteIds == null || siteIds.isEmpty()) return new HashSet<>();
        return involveRepo.findMemberUidsBySiteIds(siteIds);
    }

    @Transactional(readOnly = true)
    @Deprecated(forRemoval = true)
    public Set<String> getAllowedSiteCodes(RequestContext context) {
        return involveRepo.findAllowedSiteCodes(context.getCompanyId(), context.getRequester());
    }

}
