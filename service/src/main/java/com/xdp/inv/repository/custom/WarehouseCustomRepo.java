package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    public List<WarehouseDTO> getListBy(RequestContext context, WarehouseSearch search) {
        try {
            Set<Long> siteIds = search.resolveSiteIds();

            String sql = ("""
                      WITH RECURSIVE WarehouseTree AS
                          (SELECT x.id,
                              x.status,
                              x.company_id,
                              x.parent_id,
                              x.code,
                              x.name,
                              x.type,
                              x.path_code,
                              x.path_name,
                              NULL::text AS parent_code,
                              NULL::text AS parent_name_x,
                              x.site_id,
                              x.modified_date,
                              1          AS level
                           FROM {db_schema}.warehouse x
                           WHERE x.company_id = :cid
                             AND (
                               LOWER(CONCAT(COALESCE(x.code, ''), COALESCE(x.name, ''))) LIKE
                               CONCAT('%%', LOWER(:keyword), '%%')
                                   OR :keyword = '#'
                               )
                             AND (x.status = :status OR :status = -1)
                             AND (x.id = :id OR '-1' = :id)
                             AND ('#' IN (:types) OR x.type IN (:types))
                             AND (-1 IN (:siteIds) OR x.site_id IN (:siteIds))
                           UNION ALL
                           SELECT xx.id,
                                  xx.status,
                                  xx.company_id,
                                  xx.parent_id,
                                  xx.code,
                                  xx.name,
                                  xx.type,
                                  xx.path_code,
                                  xx.path_name,
                                  ct.code AS parent_code,
                                  ct.name AS parent_name_x,
                                  xx.site_id,
                                  xx.modified_date,
                                  ct.level + 1
                           FROM {db_schema}.warehouse xx
                                    INNER JOIN WarehouseTree ct ON ct.id = xx.parent_id
                           WHERE ct.level < 10
                             AND (xx.status = :status OR :status = -1)
                             AND ('#' IN (:types) OR xx.type IN (:types))
                           )  
                      SELECT DISTINCT ON (ct.id) ct.*,
                                                 CASE
                                                     WHEN ct.parent_code IS NOT NULL THEN CONCAT(ct.parent_code, ' - ', ct.parent_name_x)
                                                     ELSE NULL END AS parent_name
                      FROM WarehouseTree ct
                      ORDER BY ct.id, ct.level DESC
                    """);

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("siteIds", siteIds);
            parameters.addValue("id", search.getId());
            parameters.addValue("types", search.getTypes());
            parameters.addValue("status", search.getStatus());

            return jdbcTemplate.query(sql, parameters, (rs, rowNum) -> fromResultSet(rs));
        } catch (Exception e) {
            log.error("---> WarehouseCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    public static WarehouseDTO fromResultSet(ResultSet rs) throws SQLException {
        WarehouseDTO dto = new WarehouseDTO();

        dto.setId(rs.getLong("id"));
        dto.setCompanyId(rs.getLong("company_id"));
        dto.setStatus(rs.getInt("status"));

        dto.setParentId(rs.getLong("parent_id"));

        dto.setCode(rs.getString("code"));
        dto.setName(rs.getString("name"));
        dto.setType(rs.getString("type"));

        dto.setPathCode(rs.getString("path_code"));
        dto.setPathName(rs.getString("path_name"));

        dto.setParentCode(rs.getString("parent_code"));
        dto.setParentName(rs.getString("parent_name"));

        dto.setSiteId(rs.getLong("site_id"));

        dto.setModifiedDate(toInstant(rs, "modified_date"));

        /*
        dto.setIsLeaf(rs.getBoolean("is_leaf"));
        dto.setPolicy(rs.getString("policy"));
        dto.setDescription(rs.getString("description"));

        dto.setCreateDate(toInstant(rs, "create_date"));
        dto.setModifiedDate(toInstant(rs, "modified_date"));

        dto.setUpdateBy(rs.getString("update_by"));
        dto.setCreateBy(rs.getString("create_by"));

        dto.setVersion(rs.getLong("version"));
        */

        return dto;
    }

    private static Instant toInstant(
            ResultSet rs,
            String column
    ) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);

        return timestamp != null
                ? timestamp.toInstant()
                : null;
    }

}
