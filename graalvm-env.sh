#!/bin/bash
# GraalVM Environment Setup
export JAVA_HOME="/home/ducta/.graalvm/graalvm-community-openjdk-21.0.1+12.1"
export PATH="/home/ducta/.graalvm/graalvm-community-openjdk-21.0.1+12.1/bin:$PATH"

echo "GraalVM environment loaded:"
echo "  JAVA_HOME: $JAVA_HOME"
echo "  Java version: $(java -version 2>&1 | head -n 1)"
