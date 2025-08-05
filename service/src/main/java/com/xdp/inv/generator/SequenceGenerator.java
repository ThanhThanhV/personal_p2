package com.xdp.inv.generator;

public class SequenceGenerator implements TaskCodeGenerator {
    private String prefix;
    private Integer sequence;

    public SequenceGenerator(String prefix, Integer sequence) {
        // Initialize the sequence to a random number between 0 and 9999
        this.prefix = prefix;
        this.sequence = sequence;
    }


    @Override
    public String getPrefix() {
        return prefix;
    }

    /**
     * Generates a unique task code.
     *
     * @return the generated task code
     * <p>
     * This method increments the sequence number and formats it with leading zeros.
     * The code format is "{prefix}-{sequence}".
     * <p>
     * Example: If the prefix is "TASK" and the sequence is 5, the generated code will be "TASK-0005".
     * </p>
     */
    @Override
    public String generateCode() {
        sequence++;
        return String.format("%s-%04d", getPrefix(), sequence);
    }

}
