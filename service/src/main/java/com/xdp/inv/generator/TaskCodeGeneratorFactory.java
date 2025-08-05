package com.xdp.inv.generator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class TaskCodeGeneratorFactory {
    private final Map<String, TaskCodeGenerator> generatorMap;

    @Autowired
    public TaskCodeGeneratorFactory(List<TaskCodeGenerator> generators) {
        this.generatorMap = generators.stream()
            .collect(Collectors.toMap(TaskCodeGenerator::getPrefix, g -> g));
    }

    public TaskCodeGenerator getGenerator(String prefix) {
        TaskCodeGenerator generator = generatorMap.get(prefix);
        if (generator == null) throw new IllegalArgumentException("No generator for prefix: " + prefix);
        return generator;
    }
}
