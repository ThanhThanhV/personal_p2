package com.xdp.inv.repository;

import com.xdp.inv.model.CodeGenerator;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CodeGeneratorRepo extends BaseRepo<CodeGenerator, Long> {
    Optional<CodeGenerator> findByCompanyIdAndEntityAndType(Long companyId, String entity, String type);
    
    List<CodeGenerator> findByCompanyIdAndEntity(Long companyId, String entity);


    Optional<CodeGenerator> findByCompanyIdAndEntityAndTypeAndCode(Long companyId, String entity, String type,String code);


    @Query("select g from CodeGenerator g where g.companyId= :companyId and g.entity= :entity and g.type= :type and g.code='base' ")
    Page<CodeGenerator> findByCompanyIdAndEntityContainingAndTypeContaining(
            @Param("companyId") Long companyId,
            @Param("entity") String entity,
            @Param("type") String type,
            Pageable pageable
    );

    @Modifying
    @Query("update CodeGenerator c set c.seq= :seq where c.id = :id and c.companyId= :companyId")
    void updateSeq(@Param("companyId") Long companyId,
                          @Param("id")Long id,
                          @Param("seq") Long seq);
}
