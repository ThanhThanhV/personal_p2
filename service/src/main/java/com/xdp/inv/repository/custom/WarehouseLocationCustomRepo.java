package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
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
public class WarehouseLocationCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    public List<WarehouseLocationDTO> getListBy(RequestContext context, Long warehouseId, String keyword, Set<String> types, Integer status) {
        try {
            String sql = ("""
                      WITH RECURSIVE LocationTree AS
                          (SELECT x.id,
                              x.status,
                              x.company_id,
                              x.warehouse_id,
                              x.warehouse_code,
                              x.parent_id,
                              x.code,
                              x.name,
                              x.type,
                              x.description,
                              x.path_code,
                              x.path_name,
                              NULL::text AS parent_code,
                              NULL::text AS parent_name_x,
                              x.modified_date,
                              1          AS level
                           FROM {db_schema}.warehouse_location x
                           WHERE x.company_id = :cid
                             AND x.warehouse_id = :warehouseId
                             AND (
                               LOWER(CONCAT(COALESCE(x.code, ''), COALESCE(x.name, ''))) LIKE
                               CONCAT('%%', LOWER(:keyword), '%%')
                                   OR :keyword = '#'
                               )
                             AND (x.status = :status OR :status = -1)
                             AND ('#' IN (:types) OR x.type IN (:types))
                           UNION ALL
                           SELECT xx.id,
                                  xx.status,
                                  xx.company_id,
                                  xx.warehouse_id,
                                  xx.warehouse_code,
                                  xx.parent_id,
                                  xx.code,
                                  xx.name,
                                  xx.type,
                                  xx.description,
                                  xx.path_code,
                                  xx.path_name,
                                  ct.code AS parent_code,
                                  ct.name AS parent_name_x,
                                  xx.modified_date,
                                  ct.level + 1
                           FROM {db_schema}.warehouse_location xx
                                    INNER JOIN LocationTree ct ON ct.id = xx.parent_id
                           WHERE ct.level < 10
                             AND (xx.status = :status OR :status = -1)
                             AND ('#' IN (:types) OR xx.type IN (:types))
                           )  
                      SELECT DISTINCT ON (ct.id) ct.*,
                                                 CASE
                                                     WHEN ct.parent_code IS NOT NULL THEN CONCAT(ct.parent_code, ' - ', ct.parent_name_x)
                                                     ELSE NULL END AS parent_name
                      FROM LocationTree ct
                      ORDER BY ct.id, ct.level DESC
                    """);

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("warehouseId", warehouseId);
            parameters.addValue("keyword", keyword);
            parameters.addValue("types", types);
            parameters.addValue("status", status);

            return jdbcTemplate.query(sql, parameters, (rs, rowNum) -> fromResultSet(rs));
        } catch (Exception e) {
            log.error("---> WarehouseLocationCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    public static WarehouseLocationDTO fromResultSet(ResultSet rs) throws SQLException {
        WarehouseLocationDTO dto = new WarehouseLocationDTO();

        dto.setId(rs.getLong("id"));
        dto.setCompanyId(rs.getLong("company_id"));
        dto.setStatus(rs.getInt("status"));

        dto.setWarehouseId(rs.getLong("warehouse_id"));
        dto.setWarehouseCode(rs.getString("warehouse_code"));
        dto.setParentId(rs.getLong("parent_id"));

        dto.setCode(rs.getString("code"));
        dto.setName(rs.getString("name"));
        dto.setType(rs.getString("type"));
        dto.setDescription(rs.getString("description"));

        dto.setPathCode(rs.getString("path_code"));
        dto.setPathName(rs.getString("path_name"));

        dto.setParentCode(rs.getString("parent_code"));
        dto.setParentName(rs.getString("parent_name"));

        dto.setModifiedDate(toInstant(rs, "modified_date"));

        return dto;
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp != null ? timestamp.toInstant() : null;
    }
}
