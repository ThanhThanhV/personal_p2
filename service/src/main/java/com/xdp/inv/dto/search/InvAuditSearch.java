package com.xdp.inv.dto.search;

import lombok.*;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Collections;
import java.util.Date;
import java.util.Optional;
import java.util.Set;

/**
 * Search DTO cho InvStatistic
 */
@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvAuditSearch {

    // ===== Default constants =====
    static final String DEFAULT_STRING = "#";
    static final Long DEFAULT_LONG = -1L;
    static final Integer DEFAULT_INT = -1;
    static final Set<String> DEFAULT_STRING_SET = Set.of(DEFAULT_STRING);
    static final Set<Long> DEFAULT_LONG_SET = Set.of(DEFAULT_LONG);
    static final Set<Integer> DEFAULT_INT_SET = Set.of(DEFAULT_INT);

    @Builder.Default
    private Long siteId = DEFAULT_LONG;

    @Builder.Default
    private Long warehouseId = DEFAULT_LONG;

    @Builder.Default
    private String code = DEFAULT_STRING;

    @Builder.Default
    private String period = DEFAULT_STRING;

    private Date fromDate;

    private Date toDate;

    @Builder.Default
    private Integer status = DEFAULT_INT;

    // 0: Viec toi yeu cau, 1: Viec toi phai lam, 2: Viec toi da hoan thanh
    @Builder.Default
    Integer statusWork = DEFAULT_INT;

    @Builder.Default
    Set<Integer> taskStatuses = DEFAULT_INT_SET;

    @Builder.Default
    Set<String> creators = DEFAULT_STRING_SET;

    public void setTaskStatuses(Set<Integer> taskStatuses) {
        this.taskStatuses = ObjectUtils.isEmpty(taskStatuses) ? DEFAULT_INT_SET : taskStatuses;
    }

    public void setCreators(Set<String> creators) {
        this.creators = ObjectUtils.isEmpty(creators) ? DEFAULT_STRING_SET : creators;
    }

    public void setStatusWork(Integer statusWork) {
        this.statusWork = ObjectUtils.isEmpty(statusWork) ? DEFAULT_INT : statusWork;
        this.taskStatuses = Optional.ofNullable(statusWork)
                .map(this::mapTaskStatus)
                .orElseGet(() ->
                        ObjectUtils.isNotEmpty(taskStatuses) ? taskStatuses : DEFAULT_INT_SET
                );
    }

    private Set<Integer> mapTaskStatus(Integer statusWork) {
        return switch (statusWork) {
            case 1 -> Set.of(0);
            case 2 -> Set.of(1, 3);
            case -1 -> Collections.emptySet();
            default -> Collections.emptySet();
        };
    }

    public Long getSiteId() {
        if (siteId == null) {
            siteId = -11L;
        }
        return siteId;
    }

    public Long getWarehouseId() {
        if (warehouseId == null) {
            warehouseId = -11L;
        }
        return warehouseId;
    }

    public String getCode() {
        if (code == null || code.isEmpty()) {
            return "#";
        }
        return code.toUpperCase();
    }

    public String getPeriod() {
        if (period == null || period.isEmpty()) {
            return "#";
        }
        return period.toUpperCase();
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

}
