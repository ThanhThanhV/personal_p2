package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class CodeGeneratorFactory {
    private final Map<String, AutoCodeGenerator<?>> generatorMap;


    @Autowired
    public CodeGeneratorFactory(List<AutoCodeGenerator> generators) {
        this.generatorMap = generators.stream().collect(Collectors.toMap(AutoCodeGenerator::getEntity, g -> g));
    }

    public AutoCodeGenerator getGenerator(RequestContext requestContext, String entity) {
        AutoCodeGenerator generator = generatorMap.get(entity);
        if (generator == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
        if (generator.getCodeGenerator() == null) {
            generator.createCodeGenerator(requestContext, entity, generator);
        }
        return generator;
    }

    public String getCode(RequestContext requestContext, String entity, Map<String, Object> params) {
        AutoCodeGenerator<?> generator = getGenerator(requestContext, entity);
        return generator.generateSingleCode(requestContext, params);
    }

    public void getCode(RequestContext requestContext, String entity,List<?> items, Map<String, Object> params) {
        AutoCodeGenerator generator = getGenerator(requestContext, entity);
        generator.generateCode(requestContext,items, params);
    }


}
