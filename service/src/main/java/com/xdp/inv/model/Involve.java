package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.BaseEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import jakarta.persistence.*;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.*;

@Entity
@Data
@RequiredArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(allowSetters = true, value = {"companyId", "entityId"})
@Table(indexes = {
        @Index(name = "involve_idx", columnList = "companyId, entityId"),
        @Index(name = "involve_type_idx", columnList = "companyId, involveType"),
        @Index(name = "involve_role_idx", columnList = "companyId, role"),
        @Index(name = "involve_involve_id_idx", columnList = "companyId, involveId"),
        @Index(name = "involve_entity_type_idx", columnList = "companyId, entityCode, involveType"),
        @Index(name = "involve_entity_role_idx", columnList = "companyId, entityCode, role"),
})
@SuperBuilder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class Involve extends BaseEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    Long companyId;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant createDate;

    //user, org, company
    @Builder.Default
    private String involveType = "user";
    //id of involve type
    private String involveId;
    //follower, direct, manager
    private String role;
    private Long entityId;
    private String entityCode;

    private String entity;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    private Map<String, Object> info;


    /**
     * request structure: {role_code: [userId 1, userId 2]}
     * example: {"follower":["user01","user02"],"manager":["user3"]}
     */
    public static List<Involve> of(RequestContext context, String entity, Long entityId, String entityCode, SiteDTO site) {
        List<Involve> involves = new ArrayList<>();
        if (site != null && site.getInvolves() != null && !site.getInvolves().isEmpty()) {
            Map<String, List<String>> request = site.getInvolves();
            request.forEach((role, roleInvolves) -> {
                roleInvolves.forEach(involve -> {
                    involves.add(
                            Involve.builder()
                                    .id(SnowflakeId.getInstance().nextId())
                                    .createDate(Instant.now())
                                    .companyId(context.getCompanyId())
                                    .entity(entity)
                                    .entityId(entityId)
                                    .entityCode(entityCode)
                                    .role(role)
                                    .entity(entity)
                                    .involveId(involve)
                                    .build()
                    );
                });
            });

        }
        return involves;
    }

    /**
     * request structure: {role_code: [userId 1, userId 2]}
     * example: {"follower":["user01","user02"],"manager":["user3"]}
     */
    public static List<Involve> of(RequestContext context, String entity, Long entityId, String entityCode, Map<String, Map<String, Map<String, Object>>> request) {
        List<Involve> involves = new ArrayList<>();
        request.forEach((role, users) -> {
            involves.addAll(of(context, entity, entityId, entityCode, role, users));
        });
        return involves;
    }

    public static List<Involve> of(RequestContext context, String entity, Long entityId, String entityCode, String role, Map<String, Map<String, Object>> users) {
        List<Involve> involves = new ArrayList<>();
        users.forEach((user, info) -> {
            involves.add(Involve.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .createDate(context.getRequestTime())
                    .entity(entity)
                    .companyId(context.getCompanyId())
                    .entityId(entityId)
                    .entityCode(entityCode)
                    .role(role)
                    .info(info)
                    .involveId(user)
                    .build());
        });
        return involves;
    }

    public static Map<String, Map<String, Object>> toMap(Set<Involve> involves) {
        Map<String, Map<String, Object>> result = new HashMap<>();
        involves.forEach(involve -> {
            Map<String, Object> involveRole = result.getOrDefault(involve.getRole(), new HashMap<>());
            involveRole.put(involve.getInvolveId(), involve.getInfo());
            result.put(involve.getRole(), involveRole);
        });
        return result;
    }

    @JsonIgnore
    public String getHashKey() {
        StringBuilder buffer = new StringBuilder();
        buffer.append(getCompanyId()).append("#");
        buffer.append(getEntityId()).append("#");
        buffer.append(getEntityCode()).append("#");
        buffer.append(getInvolveType()).append("#");
        buffer.append(getInvolveId()).append("#");
        buffer.append(getRole());
        return buffer.toString();
    }
}
