#!/bin/bash
export JAVA_HOME=$(/usr/libexec/java_home)
echo "Compiling test sources..."
mvn test-compile -q
echo "Running License Generator..."
mvn exec:java -q -Dexec.classpathScope=test -Dexec.mainClass="com.saitech.pos.util.LicenseGeneratorUtil"
