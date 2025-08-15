package com.xdp.inv.repository;

import com.xdp.inv.model.CodeGenerator;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CodeGeneratorRepo extends BaseRepo<CodeGenerator, Long> {
    Optional<CodeGenerator> findByCompanyIdAndEntityAndType(Long companyId, String entity, String type);
    
    Page<CodeGenerator> findByCompanyIdAndEntityContainingAndTypeContaining(
            Long companyId,
            String entity,
            String type,
            Pageable pageable
    );
}
