package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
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
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public class WarehouseLocationCustomRepo {

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    public List<WarehouseLocationDTO> getListBy(RequestContext context, String warehouseCode, BasicSearch search) {
        try {
            String sql = ("""
                      WITH RECURSIVE LocationTree AS
                           (SELECT x.id,
                                x.status,
                                x.company_id,
                                x.warehouse_id,
                                w.code AS warehouse_code,
                                x.parent_id,
                                parent.code AS parent_code,
                                x.code,
                                x.name,
                                x.type,
                                x.description,
                                x.path_code,
                                x.path_name,
                                parent.name AS parent_name_x,
                                x.modified_date,
                                1          AS level
                             FROM {db_schema}.warehouse_location x
                             JOIN {db_schema}.warehouse w ON w.company_id = :cid AND w.id = x.warehouse_id
                             LEFT JOIN {db_schema}.warehouse_location parent ON parent.id = x.parent_id
                             WHERE x.company_id = :cid
                               AND w.code = :warehouseCode
                               AND (
                                 LOWER(CONCAT(COALESCE(x.code, ''), COALESCE(x.name, ''))) LIKE
                                 CONCAT('%%', LOWER(:keyword), '%%')
                                     OR :keyword = '#'
                                 )
                               AND (x.status = :status OR :status = -1)
                               AND ('#' IN (:types) OR x.type IN (:types))
                               AND (
                                 :isPermission = false
                                 OR x.create_by = :uid
                                 OR EXISTS (
                                     SELECT 1
                                     FROM {db_schema}.involve inv
                                     JOIN {db_schema}.site s ON s.id = inv.entity_id
                                     WHERE inv.company_id = :cid
                                       AND inv.entity = 'Site'
                                       AND inv.involve_id = :uid
                                       AND s.company_id = :cid
                                       AND inv.entity_id = w.site_id
                                       AND (
                                           inv.role = 'admin'
                                           OR (
                                               inv.role = 'member'
                                               AND (
                                                   s.permission = 'READ_GROUP'
                                                   OR (s.permission = 'READ_ONLY' AND x.create_by = :uid)
                                               )
                                           )
                                       )
                                 )
                               )
                             UNION ALL
                             SELECT xx.id,
                                    xx.status,
                                    xx.company_id,
                                    xx.warehouse_id,
                                    ct.warehouse_code,
                                    xx.parent_id,
                                    ct.code AS parent_code,
                                    xx.code,
                                    xx.name,
                                    xx.type,
                                    xx.description,
                                    xx.path_code,
                                    xx.path_name,
                                    ct.name AS parent_name_x,
                                    xx.modified_date,
                                    ct.level + 1
                             FROM {db_schema}.warehouse_location xx
                                      INNER JOIN LocationTree ct ON ct.id = xx.parent_id
                             WHERE ct.level < 10
                               AND xx.warehouse_id = ct.warehouse_id
                               AND (xx.status = :status OR :status = -1)
                               AND ('#' IN (:types) OR xx.type IN (:types))
                             )
                      SELECT DISTINCT ON (ct.id) ct.*,
                                                 CASE
                                                     WHEN ct.parent_code IS NOT NULL AND ct.parent_name_x IS NOT NULL THEN CONCAT(ct.parent_code, ' - ', ct.parent_name_x)
                                                     ELSE NULL END AS parent_name
                      FROM LocationTree ct
                      ORDER BY ct.id, ct.level DESC
                    """);

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("uid", context.getRequester());
            parameters.addValue("isPermission", search.isPermission());
            parameters.addValue("warehouseCode", warehouseCode);
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("types", search.getTypes());
            parameters.addValue("status", search.getStatus());

            return jdbcTemplate.query(sql, parameters, (rs, rowNum) -> fromResultSet(rs));
        } catch (Exception e) {
            log.error("---> WarehouseLocationCustomRepo.getListBy() ---> Error when query data: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    public List<WarehouseLocationDTO> searchTree(RequestContext context, BasicSearch search) {
        try {
            boolean hasKeyword = org.apache.commons.lang3.StringUtils.isNotEmpty(search.getKeyword()) && !search.getKeyword().equals("#");
            String sql;

            if (hasKeyword) {
                sql = """
                      WITH RECURSIVE LocationAncestors AS (
                          SELECT x.id, x.status, x.company_id, x.warehouse_id, w.code AS warehouse_code, x.parent_id, parent.code AS parent_code, x.code, x.name, x.type, x.description, x.path_code, x.path_name, x.modified_date
                          FROM {db_schema}.warehouse_location x
                          JOIN {db_schema}.warehouse w ON w.company_id = :cid AND w.id = x.warehouse_id
                          LEFT JOIN {db_schema}.warehouse_location parent ON parent.id = x.parent_id
                          WHERE x.company_id = :cid
                            AND (LOWER(x.code) LIKE CONCAT('%', LOWER(:keyword), '%') OR LOWER(x.name) LIKE CONCAT('%', LOWER(:keyword), '%'))
                            AND (x.status = :status OR :status = -1)
                            AND ('#' IN (:types) OR x.type IN (:types))
                            AND ('#' IN (:warehouseCodes) OR w.code IN (:warehouseCodes))
                            AND (
                              :isPermission = FALSE
                              OR x.create_by = :uid
                              OR EXISTS (
                                  SELECT 1
                                  FROM {db_schema}.involve inv
                                  JOIN {db_schema}.site s ON s.id = inv.entity_id
                                  WHERE inv.company_id = :cid
                                    AND inv.entity = 'Site'
                                    AND inv.involve_id = :uid
                                    AND s.company_id = :cid
                                    AND inv.entity_id = w.site_id
                                    AND (
                                        inv.role = 'admin'
                                        OR (
                                            inv.role = 'member'
                                            AND (
                                                s.permission = 'READ_GROUP'
                                                OR (s.permission = 'READ_ONLY' AND x.create_by = :uid)
                                            )
                                        )
                                    )
                              )
                            )
                          
                          UNION
                          
                          SELECT xx.id, xx.status, xx.company_id, xx.warehouse_id, la.warehouse_code, xx.parent_id, parent.code AS parent_code, xx.code, xx.name, xx.type, xx.description, xx.path_code, xx.path_name, xx.modified_date
                          FROM {db_schema}.warehouse_location xx
                          INNER JOIN LocationAncestors la ON la.parent_id = xx.id
                          LEFT JOIN {db_schema}.warehouse_location parent ON parent.id = xx.parent_id
                          WHERE xx.company_id = :cid
                            AND xx.warehouse_id = la.warehouse_id
                      )
                      SELECT DISTINCT ON (ct.id) ct.id, ct.status, ct.company_id, ct.warehouse_id, ct.warehouse_code, ct.parent_id, ct.parent_code, ct.code, ct.name, ct.type, ct.description, ct.path_code, ct.path_name, ct.modified_date, NULL AS parent_name
                      FROM LocationAncestors ct
                      """;
            } else {
                sql = """
                      WITH RECURSIVE LocationTree AS (
                          SELECT * FROM (
                              SELECT x.id, x.status, x.company_id, x.warehouse_id, w.code AS warehouse_code, x.parent_id, NULL::varchar AS parent_code, x.code, x.name, x.type, x.description, x.path_code, x.path_name, x.modified_date, 1 AS level
                              FROM {db_schema}.warehouse_location x
                              JOIN {db_schema}.warehouse w ON w.company_id = :cid AND w.id = x.warehouse_id
                              WHERE x.company_id = :cid
                                AND (x.parent_id IS NULL OR x.parent_id = 0)
                                AND (x.status = :status OR :status = -1)
                                AND ('#' IN (:types) OR x.type IN (:types))
                                AND ('#' IN (:warehouseCodes) OR w.code IN (:warehouseCodes))
                                AND (
                                  :isPermission = false
                                  OR x.create_by = :uid
                                  OR EXISTS (
                                      SELECT 1
                                      FROM {db_schema}.involve inv
                                      JOIN {db_schema}.site s ON s.id = inv.entity_id
                                      WHERE inv.company_id = :cid
                                        AND inv.entity = 'Site'
                                        AND inv.involve_id = :uid
                                        AND s.company_id = :cid
                                        AND inv.entity_id = w.site_id
                                        AND (
                                            inv.role = 'admin'
                                            OR (
                                                inv.role = 'member'
                                                AND (
                                                    s.permission = 'READ_GROUP'
                                                    OR (s.permission = 'READ_ONLY' AND x.create_by = :uid)
                                                )
                                            )
                                        )
                                  )
                                )
                              ORDER BY x.id ASC
                              LIMIT 200
                          ) sub
                          
                          UNION ALL
                          
                          SELECT xx.id, xx.status, xx.company_id, xx.warehouse_id, lt.warehouse_code, xx.parent_id, lt.code AS parent_code, xx.code, xx.name, xx.type, xx.description, xx.path_code, xx.path_name, xx.modified_date, lt.level + 1
                          FROM {db_schema}.warehouse_location xx
                          INNER JOIN LocationTree lt ON lt.id = xx.parent_id
                          WHERE xx.company_id = :cid
                            AND lt.level < 10
                            AND xx.warehouse_id = lt.warehouse_id
                            AND (xx.status = :status OR :status = -1)
                            AND ('#' IN (:types) OR xx.type IN (:types))
                      )
                      SELECT DISTINCT ON (ct.id) ct.id, ct.status, ct.company_id, ct.warehouse_id, ct.warehouse_code, ct.parent_id, ct.parent_code, ct.code, ct.name, ct.type, ct.description, ct.path_code, ct.path_name, ct.modified_date, NULL AS parent_name
                      FROM LocationTree ct
                      """;
            }

            sql = sql.replace("{db_schema}", dbSchema);

            MapSqlParameterSource parameters = new MapSqlParameterSource();
            parameters.addValue("cid", context.getCompanyId());
            parameters.addValue("uid", context.getRequester());
            parameters.addValue("isPermission", search.isPermission());
            parameters.addValue("keyword", search.getKeyword());
            parameters.addValue("types", search.getTypes());
            parameters.addValue("status", search.getStatus());
            parameters.addValue("warehouseCodes", search.getWarehouseCodes());

            return jdbcTemplate.query(sql, parameters, (rs, rowNum) -> fromResultSet(rs));
        } catch (Exception e) {
            log.error("-----> WarehouseLocationCustomRepo.searchTree() ---> Error: ", e);
            throw new BusinessException(ApplicationConstants.ValidationCode.data_error_when_query, e.getMessage());
        }
    }

    public static WarehouseLocationDTO fromResultSet(ResultSet rs) throws SQLException {
        WarehouseLocationDTO dto = new WarehouseLocationDTO();

        dto.setId(rs.getLong("id"));
        dto.setCompanyId(rs.getLong("company_id"));
        dto.setStatus(rs.getInt("status"));

        dto.setWarehouseCode(rs.getString("warehouse_code"));
        dto.setWarehouseId(rs.getLong("warehouse_id"));

        dto.setCode(rs.getString("code"));
        dto.setName(rs.getString("name"));
        dto.setType(rs.getString("type"));
        dto.setDescription(rs.getString("description"));

        dto.setPathCode(rs.getString("path_code"));
        dto.setPathName(rs.getString("path_name"));

        dto.setParentCode(rs.getString("parent_code"));
        dto.setParentId(rs.getObject("parent_id", Long.class));
        dto.setParentName(rs.getString("parent_name"));

        dto.setModifiedDate(toInstant(rs, "modified_date"));

        return dto;
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp != null ? timestamp.toInstant() : null;
    }
}
