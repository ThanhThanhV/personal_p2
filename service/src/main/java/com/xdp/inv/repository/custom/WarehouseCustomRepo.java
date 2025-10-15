package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.search.WareHouseSearch;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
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
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    public List<WarehouseDTO> getListBy(RequestContext context, WareHouseSearch search) {
        try {
            String sql = ("""
                      WITH RECURSIVE WarehouseTree AS 
                          (SELECT x.id,
                              x.company_id,
                              x.parent_id,
                              x.code,
                              x.name,
                              x.type,
                              NULL::text AS parent_code,
                              NULL::text AS parent_name_x,
                              x.site_id,
                              x.is_leaf,
                              x.policy,
                              x.description,
                              x.create_date,
                              x.modified_date,
                              x.status,
                              x.update_by,
                              x.create_by,
                              x.version,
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
                             AND (x.site_id = :siteId)
                           UNION ALL
                           SELECT xx.id,
                                  xx.company_id,
                                  xx.parent_id,
                                  xx.code,
                                  xx.name,
                                  xx.type,
                                  ct.code AS parent_code,
                                  ct.name AS parent_name_x,
                                  xx.site_id,
                                  xx.is_leaf,
                                  xx.policy,
                                  xx.description,
                                  xx.create_date,
                                  xx.modified_date,
                                  xx.status,
                                  xx.update_by,
                                  xx.create_by,
                                  xx.version,
                                  ct.level + 1
                           FROM {db_schema}.warehouse xx
                                    INNER JOIN WarehouseTree ct ON ct.id = xx.parent_id
                           WHERE ct.level < 10
                             AND (xx.status = :status OR :status = -1))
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
            parameters.addValue("siteId", search.getSiteId());
            parameters.addValue("id", search.getId());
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
        dto.setParentId(rs.getLong("parent_id"));
        dto.setCode(rs.getString("code"));
        dto.setName(rs.getString("name"));
        dto.setType(rs.getString("type"));
        dto.setParentCode(rs.getString("parent_code"));
        dto.setParentName(rs.getString("parent_name"));
        dto.setSiteId(rs.getLong("site_id"));
        dto.setIsLeaf(rs.getBoolean("is_leaf"));
        dto.setPolicy(rs.getString("policy"));
        dto.setDescription(rs.getString("description"));
        dto.setCreateDate(rs.getDate("create_date"));
        dto.setModifiedDate(rs.getDate("modified_date"));
        dto.setStatus(rs.getInt("status"));
        dto.setUpdateBy(rs.getString("update_by"));
        dto.setCreateBy(rs.getString("create_by"));
        dto.setVersion(rs.getLong("version"));

        return dto;
    }

}
