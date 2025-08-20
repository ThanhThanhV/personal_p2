package com.xdp.inv.repository;

import com.xdp.inv.model.CodeGenerator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Fixed CodeGenerator repository with clear query methods
 * Eliminates confusion in field usage
 */
@Repository
public interface CodeGeneratorRepo extends JpaRepository<CodeGenerator, Long> {
    
    // =============== Clear Query Methods ===============
    
    /**
     * Find BASE generator for entity
     */
    @Query("SELECT g FROM CodeGenerator g WHERE g.companyId = :companyId " +
           "AND g.entity = :entity AND g.generatorType = 'BASE' AND g.status = 1")
    Optional<CodeGenerator> findBaseGenerator(@Param("companyId") Long companyId, 
                                                  @Param("entity") String entity);
    
    /**
     * Find DYNAMIC generator for specific key
     */
    @Query("SELECT g FROM CodeGenerator g WHERE g.companyId = :companyId " +
           "AND g.entity = :entity AND g.generatorType = 'DYNAMIC' " +
           "AND g.dynamicKey = :dynamicKey AND g.status = 1")
    Optional<CodeGenerator> findDynamicGenerator(@Param("companyId") Long companyId,
                                                     @Param("entity") String entity,
                                                     @Param("dynamicKey") String dynamicKey);
    
    /**
     * Find all generators for entity
     */
    @Query("SELECT g FROM CodeGenerator g WHERE g.companyId = :companyId " +
           "AND g.entity = :entity AND g.status = 1 ORDER BY g.generatorType, g.dynamicKey")
    List<CodeGenerator> findAllByEntity(@Param("companyId") Long companyId,
                                           @Param("entity") String entity);

    // =============== Paginated Queries ===============
    
    /**
     * Find all generators for company with pagination
     */
    @Query("SELECT g FROM CodeGenerator g WHERE g.companyId = :companyId " +
           "AND g.status = 1 ORDER BY g.entity, g.generatorType, g.dynamicKey")
    Page<CodeGenerator> findAllByCompany(@Param("companyId") Long companyId, 
                                            Pageable pageable);
    
    /**
     * Search generators by entity name
     */
    @Query("SELECT g FROM CodeGenerator g WHERE g.companyId = :companyId " +
           "AND g.entity LIKE :entityPattern AND g.status = 1 " +
           "ORDER BY g.entity, g.generatorType, g.dynamicKey")
    Page<CodeGenerator> searchByEntity(@Param("companyId") Long companyId,
                                          @Param("entityPattern") String entityPattern,
                                          Pageable pageable);
    
    // =============== Bulk Operations ===============
    
    /**
     * Update sequence for generator
     */
    @Modifying
    @Query("UPDATE CodeGenerator g SET g.currentSeq = :sequence, " +
           "g.modifiedDate = CURRENT_TIMESTAMP WHERE g.id = :id")
    int updateSequence(@Param("id") Long id, @Param("sequence") Long sequence);
    
    /**
     * Reset sequences for entity (maintenance operation)
     */
    @Modifying
    @Query("UPDATE CodeGenerator g SET g.currentSeq = g.initSeq, " +
           "g.lastResetDate = CURRENT_TIMESTAMP, g.modifiedDate = CURRENT_TIMESTAMP " +
           "WHERE g.companyId = :companyId AND g.entity = :entity AND g.status = 1")
    int resetSequencesForEntity(@Param("companyId") Long companyId, 
                               @Param("entity") String entity);
    

    /**
     * Check if BASE generator exists for entity
     */
    @Query("SELECT CASE WHEN COUNT(g) > 0 THEN true ELSE false END FROM CodeGenerator g " +
           "WHERE g.companyId = :companyId AND g.entity = :entity AND g.generatorType = 'BASE' AND g.status = 1")
    boolean existsBaseGenerator(@Param("companyId") Long companyId, 
                               @Param("entity") String entity);
    
    /**
     * Check if DYNAMIC generator exists for key
     */
    @Query("SELECT CASE WHEN COUNT(g) > 0 THEN true ELSE false END FROM CodeGenerator g " +
           "WHERE g.companyId = :companyId AND g.entity = :entity AND g.generatorType = 'DYNAMIC' " +
           "AND g.dynamicKey = :dynamicKey AND g.status = 1")
    boolean existsDynamicGenerator(@Param("companyId") Long companyId,
                                  @Param("entity") String entity,
                                  @Param("dynamicKey") String dynamicKey);

    // =============== Migration Support (Backward Compatibility) ===============
    
    /**
     * Find old generators by legacy fields (for migration)
     * @deprecated Use findByTypeAndKey instead
     */
    @Deprecated
    @Query("SELECT g FROM CodeGenerator g WHERE g.companyId = :companyId " +
           "AND g.entity = :entity AND g.status = 1")
    List<CodeGenerator> findLegacyGenerators(@Param("companyId") Long companyId,
                                                @Param("entity") String entity);
    

}
