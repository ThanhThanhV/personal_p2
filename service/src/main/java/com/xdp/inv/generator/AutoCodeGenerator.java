package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.CodeGenerator;

import java.util.Map;

public interface AutoCodeGenerator {

    String getPattern();

    String getEntity();

    String generateCode(RequestContext context, Map<String,Object> params);

    CodeGenerator getCodeGenerator();

    void setCodeGenerator(CodeGenerator codeGenerator);

    String getDefaultPattern();

    void setCurrentSeq(Long currentSeq);

    void createCodeGenerator(RequestContext context,Class<?> entiyClass,AutoCodeGenerator generator);

}
