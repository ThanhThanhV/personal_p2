package com.xdp.inv.generator;

public interface TaskCodeGenerator {
    /**
     * Generates a unique task code.
     *
     * @return the generated task code
     */
    String getPrefix();
    String generateCode();
}
