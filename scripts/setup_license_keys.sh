#!/bin/bash

# ArogyaPOS License Key Generator - macOS/Linux
# Generates RSA key pair for license signing

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

echo "=========================================="
echo "  ArogyaPOS - License Key Generator"
echo "=========================================="
echo ""

# Check Maven
if ! command -v mvn &> /dev/null; then
    echo "❌ ERROR: Maven not found. Install Maven or add to PATH"
    exit 1
fi

# Check Java
if ! command -v java &> /dev/null; then
    echo "❌ ERROR: Java not found. Install Java 17+"
    exit 1
fi

# Build if needed
if [ ! -d "$PROJECT_ROOT/target/test-classes" ]; then
    echo "📦 Building project..."
    cd "$PROJECT_ROOT"
    mvn clean compile test-compile -q
    echo "✅ Build complete"
    echo ""
fi

# Generate keys
echo "🔐 Generating RSA 2048-bit key pair..."
echo ""
cd "$PROJECT_ROOT"
java -cp target/test-classes:target/classes com.saitech.pos.util.LicenseKeyGeneratorTool

echo "✅ Key generation complete!"
echo ""
echo "📝 Usage:"
echo "  export AROGYAPOS_LICENSE_PRIVATE_KEY=\"<paste-private-key-above>\""
echo "  java -cp target/test-classes:target/classes com.saitech.pos.util.LicenseGeneratorUtil"
echo ""
echo "📖 For detailed guide, see: PRODUCTION_DEPLOYMENT_GUIDE.md"
echo ""

