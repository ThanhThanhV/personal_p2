package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.CodeGenerator;

import java.util.List;
import java.util.Map;

public interface AutoCodeGenerator<T> {

    String getPattern();

    String getEntity();

    String generateSingleCode(RequestContext context, Map<String, Object> params);

    void generateCode(RequestContext context, List<T> items, Map<String, Object> params);

    CodeGenerator getCodeGenerator();

    void setCodeGenerator(CodeGenerator codeGenerator);

    String getDefaultPattern();

    void setCurrentSeq(Long currentSeq);

    void createCodeGenerator(RequestContext context, String entity, AutoCodeGenerator<T> generator);

}
