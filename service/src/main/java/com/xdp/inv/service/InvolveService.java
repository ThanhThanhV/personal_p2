package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.InvAuditInvolveResponse;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.Involve;
import com.xdp.inv.repository.InvolveRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class InvolveService {

    private final InvolveRepo involveRepo;


    public void createInvolve(RequestContext context,Long entityId,Map<String, Map<String,Map<String,Object>>> involves ){
        if (involves != null && !involves.isEmpty()) {
            List<Involve> involveList = Involve.of(context, entityId, involves);
            involveRepo.saveAll(involveList);
        }
    }


    public void updateInvolve(RequestContext context, Long entityId,Map<String, Map<String,Map<String,Object>>> involves ){
        if (involves != null && !involves.isEmpty()) {
            Set<Involve> exitsInvolves = involveRepo.findByEntityId(entityId);
            List<Involve> newInvolves = Involve.of(context, entityId, involves);
            Map<String, Involve> existInvolveMapper = exitsInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            Map<String, Involve> newInvolveMapper = newInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            compareInvolves(existInvolveMapper, newInvolveMapper);
        }
    }


    @Transactional(readOnly = true)
    public Set<Involve> findById(RequestContext context, Long id) {
        return involveRepo.findByEntityId(id);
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

}
