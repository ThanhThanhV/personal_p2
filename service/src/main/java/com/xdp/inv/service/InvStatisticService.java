package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvStatisticRequest;
import com.xdp.inv.dto.response.InvStatisticInvolveResponse;
import com.xdp.inv.dto.response.InvStatisticResponse;
import com.xdp.inv.dto.search.InvStatisticSearch;
import com.xdp.inv.model.InvStatistic;
import com.xdp.inv.model.Involve;
import com.xdp.inv.repository.InvStatisticRepo;
import com.xdp.inv.repository.InvolveRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
public class InvStatisticService {

    private final InvStatisticRepo invStatisticRepo;
    private final InvolveRepo involveRepo;

    /**
     * Tạo mới InvStatistic
     */
    @Transactional
    public InvStatistic create(RequestContext context, InvStatisticRequest request) {
        log.info("Tạo mới InvStatistic với code: {}", request.getCode());
        // Kiểm tra code đã tồn tại chưa
        if (invStatisticRepo.existsByCodeAndCompanyId(request.getCode(), context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
        }
        // Validate dữ liệu
        validateRequest(request);
        InvStatistic invStatistic = InvStatistic.of(context, request);
        invStatistic = invStatisticRepo.save(invStatistic);
        if (request.getInvolves() != null && !request.getInvolves().isEmpty()) {
            involveRepo.saveAll(Involve.of(context, invStatistic, request.getInvolves()));
        }
        return invStatistic;
    }

    /**
     * Cập nhật InvStatistic
     */
    @Transactional
    public InvStatistic update(RequestContext context, Long id, InvStatisticRequest request) {
        log.info("Cập nhật InvStatistic với id: {}", id);
        InvStatistic existing = findByIdEntity(context, id);
        if (existing.getCode().equals(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_not_update);
        }
        // Validate dữ liệu
        validateRequest(request);
        existing.updateFromRequest(context, request);
        existing = invStatisticRepo.save(existing);
        if (request.getInvolves() != null && !request.getInvolves().isEmpty()) {
            Set<Involve> exitsInvolves = involveRepo.findByEntityId(existing.getId());
            List<Involve> newInvolves = Involve.of(context, existing, request.getInvolves());
            Map<String, Involve> existInvolveMapper = exitsInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            Map<String, Involve> newInvolveMapper = newInvolves.stream().collect(Collectors.toMap(Involve::getHashKey, involve -> involve));
            compareInvolves(existInvolveMapper, newInvolveMapper);
        }
        return existing;
    }


    private void compareInvolves
            (Map<String, Involve> exitInvolves, Map<String, Involve> newInvolves) {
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
            Map<String, Map<String, List<String>>> collect =removed.values().stream()
                            .collect(Collectors.groupingBy(Involve::getInvolveType,
                                    Collectors.groupingBy(Involve::getRole,
                                            Collectors.mapping(Involve::getInvolveId, Collectors.toList())))
                            );
            involveRepo.deleteAll(removed.values());
        }
        if (!added.isEmpty()) {
            Map<String, Map<String, List<String>>> collect =added.values().stream()
                            .collect(Collectors.groupingBy(Involve::getInvolveType,
                                    Collectors.groupingBy(Involve::getRole,
                                            Collectors.mapping(Involve::getInvolveId, Collectors.toList())))
                            );
            involveRepo.saveAll(added.values());
        }
    }

    /**
     * Tìm InvStatistic theo ID
     */
    @Transactional(readOnly = true)
    public InvStatisticInvolveResponse findById(RequestContext context, Long id) {
        log.info("Tìm InvStatistic với id: {}", id);
        InvStatistic invStatistic = invStatisticRepo.findByIdAndCompanyId(id, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        Set<Involve> involves = involveRepo.findByEntityId(invStatistic.getId());
        return InvStatisticInvolveResponse.of(invStatistic, Involve.toMap(involves));
    }

    /**
     * Tìm kiếm InvStatistic với phân trang
     */
    @Transactional(readOnly = true)
    public Page<InvStatisticResponse> search(RequestContext context, InvStatisticSearch search, Pageable pageable) {
        log.info("Tìm kiếm InvStatistic với điều kiện: {}", search);

        return invStatisticRepo.search(
                context.getCompanyId(),
                search.getCode(), search.getPeriod(),
                search.getFromDate(), search.getToDate(),
                search.getStatus(), pageable
        );
    }

    /**
     * Tìm InvStatistic entity theo ID (dùng nội bộ)
     */
    private InvStatistic findByIdEntity(RequestContext context, Long id) {
        InvStatistic invStatistic = invStatisticRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.lot_not_found));

        if (!invStatistic.getCompanyId().equals(context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        return invStatistic;
    }

    /**
     * Validate request data
     */
    private void validateRequest(InvStatisticRequest request) {
        if (request.getCode() == null || request.getCode().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_required);
        }

        if (request.getName() == null || request.getName().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_name_required);
        }

        if (request.getFromDate() != null && request.getToDate() != null &&
                request.getFromDate().after(request.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
    }

}
