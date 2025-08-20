package com.xdp.inv.generator;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.CodeGenerator;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.utils.ApplicationConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Component
public abstract class AbstractCodeGenerator<T> implements AutoCodeGenerator<T> {
    protected CodeGenerator codeGenerator;
    protected AtomicLong currentSeq;

    @Autowired
    CodeGeneratorService codeGeneratorService;

    @Override
    public void setCodeGenerator(CodeGenerator codeGenerator) {
        this.codeGenerator = codeGenerator;
    }

    @Override
    public CodeGenerator getCodeGenerator() {
        return codeGenerator;
    }

    @Override
    public void setCurrentSeq(Long seq) {
        currentSeq = new AtomicLong(seq);
    }

    protected String parseCodePattern(Long sequence, Map<String, Object> params) {
        LocalDateTime now = LocalDateTime.now();
        String code = getPattern().toUpperCase()
                .replace("{YYYY}", String.format("%04d", now.getYear()))
                .replace("{YY}", String.format("%02d", now.getYear() % 100))
                .replace("{MM}", String.format("%02d", now.getMonthValue()))
                .replace("{DD}", String.format("%02d", now.getDayOfMonth()));
        int count = String.valueOf(getCodeGenerator().getMaxSeq()).length();
        String formatString = String.format("%%0%dd", count);
        String seqStr = String.format(formatString, sequence);
        code = code.replace("{SEQ}", seqStr);
        if (params != null) {
            for (Map.Entry<String, Object> entry : params.entrySet()) {
                if (entry.getValue() != null) {
                    code = code.replace("{" + entry.getKey().toUpperCase() + "}", entry.getValue().toString());
                }
            }
        }
        setCurrentSeq(sequence);
        updateSeq(sequence);
        return code;
    }

    abstract Long getSeq();

    public void createCodeGenerator(RequestContext requestContext, String entity, AutoCodeGenerator generator) {
        CodeGenerator codeGenerator = codeGeneratorService.getOrCreateByPattern(requestContext, entity, generator.getDefaultPattern(), ApplicationConstants.SequencePolicy.per_object.name());
        generator.setCodeGenerator(codeGenerator);
        generator.setCurrentSeq(codeGenerator.getSeq());
    }

    public void updateSeq(Long currentSeq) {
        codeGeneratorService.updateSeq(codeGenerator, currentSeq);
    }

}
