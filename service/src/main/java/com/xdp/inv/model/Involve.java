package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.BaseEntity;
import jakarta.persistence.*;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.*;

@Entity
@Data
@RequiredArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(allowSetters = true, value = {"id", "taskId"})
@Table(indexes = {
        @Index(name = "involve_task_company_idx", columnList = "companyId,taskId,involveId"),
        @Index(name = "involve_task_inv_idx", columnList = "taskId,involveType,role,involveId", unique = true),
        @Index(name = "involve_task_role_idx", columnList = "companyId,role")
})
@SuperBuilder
public class Involve extends BaseEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private Long companyId;
    private Long taskId;
    private Date createDate;
    //user, org, company
    @Builder.Default
    private String involveType = "user";
    //id of involve type
    private String involveId;
    //follower, direct, manager
    private String role;

    /**
     * request structure: {role_code: [userId 1, userId 2]}
     * example: {"follower":["user01","user02"],"manager":["user3"]}
     */
    public static List<Involve> of(Long companyId, Long taskId, Map<String, Set<String>> request) {
        List<Involve> involves = new ArrayList<>();
        request.forEach((role, roleInvolves) -> {
            roleInvolves.forEach(involve -> {
                involves.add(Involve.builder().createDate(new Date()).companyId(companyId).taskId(taskId).role(role).involveId(involve).build());
            });
        });
        return involves;
    }


    public static Map<String, Set<String>> toMap(List<Involve> involves) {
        Map<String, Set<String>> result = new HashMap<>();
        involves.forEach(involve -> {
            Set<String> involveRole = result.getOrDefault(involve.getRole(), Set.of());
            involveRole.add(involve.getInvolveId());
            result.put(involve.getRole(), involveRole);
        });
        return result;
    }

    @JsonIgnore
    public String getHashKey() {
        StringBuilder buffer = new StringBuilder();
        buffer.append(getCompanyId()).append("#");
        buffer.append(getTaskId()).append("#");
        buffer.append(getInvolveType()).append("#");
        buffer.append(getInvolveId()).append("#");
        buffer.append(getRole());
        return buffer.toString();
    }
}
