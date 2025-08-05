#!/bin/bash

# TaskCenter Native Image Build Script

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# GraalVM Configuration
GRAALVM_VERSION="21.0.1"
GRAALVM_BUILD="21"
GRAALVM_DIR="$HOME/.graalvm"
GRAALVM_HOME=""

# Function to find GraalVM installation
find_graalvm_home() {
    # Try different possible directory names
    local possible_dirs=(
        "$GRAALVM_DIR/graalvm-community-openjdk-${GRAALVM_VERSION}"
        "$GRAALVM_DIR/graalvm-community-openjdk-${GRAALVM_VERSION}+12.1"
        "$GRAALVM_DIR/graalvm-community-openjdk-21.0.1+12.1"
        "$GRAALVM_DIR/graalvm-community-openjdk-21"
    )
    
    for dir in "${possible_dirs[@]}"; do
        if [ -d "$dir" ] && [ -f "$dir/bin/java" ]; then
            echo "$dir"
            return 0
        fi
    done
    
    # Try to find any GraalVM directory
    local found_dir=$(find "$GRAALVM_DIR" -maxdepth 1 -type d -name "graalvm-community-openjdk-*" 2>/dev/null | head -n 1)
    if [ -n "$found_dir" ] && [ -f "$found_dir/bin/java" ]; then
        echo "$found_dir"
        return 0
    fi
    
    return 1
}

# Set GRAALVM_HOME
if [ -d "$GRAALVM_DIR" ]; then
    GRAALVM_HOME=$(find_graalvm_home)
    if [ -z "$GRAALVM_HOME" ]; then
        GRAALVM_HOME="$GRAALVM_DIR/graalvm-community-openjdk-${GRAALVM_VERSION}"
    fi
else
    GRAALVM_HOME="$GRAALVM_DIR/graalvm-community-openjdk-${GRAALVM_VERSION}"
fi

# Function to print colored output
print_status() {
    echo -e "${GREEN}[INFO]${NC} $1"
}

print_warning() {
    echo -e "${YELLOW}[WARNING]${NC} $1"
}

print_error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

print_header() {
    echo -e "${BLUE}=== $1 ===${NC}"
}

# Function to detect OS
detect_os() {
    case "$(uname -s)" in
        Linux*)     echo "linux";;
        Darwin*)    echo "macos";;
        CYGWIN*|MINGW*|MSYS*) echo "windows";;
        *)          echo "unknown";;
    esac
}

# Function to detect architecture
detect_arch() {
    case "$(uname -m)" in
        x86_64|amd64) echo "x64";;
        aarch64|arm64) echo "aarch64";;
        *) echo "x64";;  # Default to x64
    esac
}

# Function to download and install GraalVM
install_graalvm() {
    print_header "Installing GraalVM"
    
    local os=$(detect_os)
    local arch=$(detect_arch)
    
    if [ "$os" = "unknown" ]; then
        print_error "Unsupported operating system"
        exit 1
    fi
    
    # Construct download URL
    local graalvm_file=""
    case "$os" in
        "linux")
            graalvm_file="graalvm-community-jdk-${GRAALVM_VERSION}_linux-${arch}_bin.tar.gz"
            ;;
        "macos")
            graalvm_file="graalvm-community-jdk-${GRAALVM_VERSION}_macos-${arch}_bin.tar.gz"
            ;;
        "windows")
            graalvm_file="graalvm-community-jdk-${GRAALVM_VERSION}_windows-${arch}_bin.zip"
            ;;
    esac
    
    local download_url="https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-${GRAALVM_VERSION}/${graalvm_file}"
    
    print_status "Detected OS: $os, Architecture: $arch"
    print_status "Downloading GraalVM from: $download_url"
    
    # Create GraalVM directory
    mkdir -p "$GRAALVM_DIR"
    
    # Download GraalVM
    local temp_file="/tmp/$graalvm_file"
    if command -v wget &> /dev/null; then
        wget -O "$temp_file" "$download_url"
    elif command -v curl &> /dev/null; then
        curl -L -o "$temp_file" "$download_url"
    else
        print_error "Neither wget nor curl found. Please install one of them."
        exit 1
    fi
    
    # Extract GraalVM
    print_status "Extracting GraalVM..."
    cd "$GRAALVM_DIR"
    
    if [[ "$graalvm_file" == *.tar.gz ]]; then
        tar -xzf "$temp_file"
    elif [[ "$graalvm_file" == *.zip ]]; then
        unzip -q "$temp_file"
    fi
    
    # Clean up
    rm "$temp_file"
    
    # Update GRAALVM_HOME to actual extracted directory
    GRAALVM_HOME=$(find_graalvm_home)
    if [ -z "$GRAALVM_HOME" ]; then
        print_error "Failed to find extracted GraalVM directory"
        exit 1
    fi
    
    # Set permissions
    chmod +x "$GRAALVM_HOME/bin/"*
    
    print_status "GraalVM installed successfully at: $GRAALVM_HOME"
}

# Function to setup GraalVM environment
setup_graalvm_env() {
    print_header "Setting up GraalVM Environment"
    
    # Export environment variables
    export JAVA_HOME="$GRAALVM_HOME"
    export PATH="$GRAALVM_HOME/bin:$PATH"
    
    # Add to current shell session
    print_status "Updated JAVA_HOME: $JAVA_HOME"
    print_status "Updated PATH to include GraalVM"
    
    # Create or update environment script
    local env_file="$PWD/graalvm-env.sh"
    cat > "$env_file" << EOF
#!/bin/bash
# GraalVM Environment Setup
export JAVA_HOME="$GRAALVM_HOME"
export PATH="$GRAALVM_HOME/bin:\$PATH"

echo "GraalVM environment loaded:"
echo "  JAVA_HOME: \$JAVA_HOME"
echo "  Java version: \$(java -version 2>&1 | head -n 1)"
EOF
    
    chmod +x "$env_file"
    print_status "Environment script created: $env_file"
    print_status "To load GraalVM in new shell sessions, run: source $env_file"
}

# Function to install native-image
install_native_image() {
    print_header "Installing Native Image Component"
    
    if command -v gu &> /dev/null; then
        print_status "Installing native-image component..."
        gu install native-image
        
        if [ $? -eq 0 ]; then
            print_status "Native image component installed successfully!"
        else
            print_error "Failed to install native-image component"
            exit 1
        fi
    else
        print_error "GraalVM Updater (gu) not found"
        exit 1
    fi
}

# Function to check if GraalVM is properly installed
check_graalvm() {
    if [ -d "$GRAALVM_HOME" ] && [ -f "$GRAALVM_HOME/bin/java" ]; then
        return 0
    else
        return 1
    fi
}

# Function to check if native-image is available
check_native_image() {
    if command -v native-image &> /dev/null; then
        return 0
    else
        return 1
    fi
}

# Function to check prerequisites
check_prerequisites() {
    print_header "Checking Prerequisites"
    
    # Check if GraalVM is installed
    if ! check_graalvm; then
        print_warning "GraalVM not found at expected location: $GRAALVM_HOME"
        print_status "Attempting to install GraalVM..."
        install_graalvm
        setup_graalvm_env
    else
        print_status "GraalVM found at: $GRAALVM_HOME"
        setup_graalvm_env
    fi
    
    # Check Java version
    java_version=$(java -version 2>&1 | head -n 1)
    print_status "Java version: $java_version"
    
    # Verify it's GraalVM
    if java -version 2>&1 | grep -q "GraalVM"; then
        print_status "✓ Using GraalVM"
    else
        print_warning "Current Java is not GraalVM. Using: $java_version"
        print_status "Switching to GraalVM..."
        setup_graalvm_env
    fi
    
    # Check if native-image is installed
    if ! check_native_image; then
        print_warning "Native Image component not found"
        print_status "Installing native-image component..."
        install_native_image
    else
        native_image_version=$(native-image --version 2>&1 | head -n 1)
        print_status "✓ Native Image version: $native_image_version"
    fi
    
    # Check Docker
    if ! command -v docker &> /dev/null; then
        print_error "Docker not found. Please install Docker."
        exit 1
    else
        print_status "✓ Docker found"
    fi
    
    # Check Gradle
    if [ ! -f "./gradlew" ]; then
        print_error "Gradle wrapper not found. Make sure you're in the project root directory."
        exit 1
    else
        print_status "✓ Gradle wrapper found"
    fi
    
    print_status "✓ Prerequisites check passed!"
}

# Function to show current environment
show_environment() {
    print_header "Current Environment"
    
    print_status "JAVA_HOME: ${JAVA_HOME:-'Not set'}"
    print_status "Java version: $(java -version 2>&1 | head -n 1 | cut -d'"' -f2)"
    
    if command -v native-image &> /dev/null; then
        print_status "Native Image: Available"
        print_status "Native Image version: $(native-image --version 2>&1 | head -n 1)"
    else
        print_warning "Native Image: Not available"
    fi
    
    if command -v docker &> /dev/null; then
        print_status "Docker: Available ($(docker --version | cut -d' ' -f3 | sed 's/,//'))"
    else
        print_warning "Docker: Not available"
    fi
}

# Function to generate native image configurations
generate_configs() {
    print_header "Generating Native Image Configurations"
    
    print_status "Running application with tracing agent..."
    print_warning "This will start the application. Please exercise all features and then stop it."
    print_warning "Press Enter when ready to continue..."
    read
    
    ./gradlew :service:runWithAgent
    
    print_status "Native image configurations generated in service/src/main/resources/META-INF/native-image/"
}

# Function to build native image locally
build_local() {
    print_header "Building Native Image Locally"
    
    # Ensure GraalVM environment is set
    setup_graalvm_env
    
    # Clean previous builds
    print_status "Cleaning previous builds..."
    ./gradlew clean
    
    # Build native image
    print_status "Building native image... This may take several minutes."
    print_status "Memory usage will be high (up to 8GB). Please ensure sufficient RAM."
    
    # Set Gradle JVM args to use GraalVM
    export GRADLE_OPTS="-Xmx8g -XX:MaxMetaspaceSize=1g"
    
    ./gradlew :service:nativeCompile \
        --no-daemon \
        --no-build-cache
    
    if [ $? -eq 0 ]; then
        print_status "✓ Native image built successfully!"
        print_status "Location: service/build/native/nativeCompile/taskcenter-service-native"
        
        # Show file size
        if [ -f "service/build/native/nativeCompile/taskcenter-service-native" ]; then
            native_size=$(du -h service/build/native/nativeCompile/taskcenter-service-native | cut -f1)
            print_status "Native image size: $native_size"
            
            # Test the binary
            print_status "Testing native binary..."
            if service/build/native/nativeCompile/taskcenter-service-native --help &>/dev/null; then
                print_status "✓ Native binary is executable"
            else
                print_warning "Native binary test failed, but this might be normal"
            fi
        fi
    else
        print_error "Native image build failed!"
        print_status "Try running with debug info:"
        print_status "./gradlew :service:nativeCompile --info"
        exit 1
    fi
}

# Function to build Docker image
build_docker() {
    print_header "Building Docker Native Image"
    
    print_status "Building Docker image with native binary..."
    docker build -f Dockerfile.native -t taskcenter-service-native:latest .
    
    if [ $? -eq 0 ]; then
        print_status "✓ Docker image built successfully!"
        
        # Show image size
        image_size=$(docker images taskcenter-service-native:latest --format "table {{.Size}}" | tail -n 1)
        print_status "Docker image size: $image_size"
        
        # Show image info
        docker images taskcenter-service-native:latest
    else
        print_error "Docker image build failed!"
        exit 1
    fi
}

# Function to run native image locally
run_local() {
    echo "=== Running Native Image Locally ==="
    
    local native_executable="service/build/native/nativeCompile/taskcenter-service-native"
    
    if [[ ! -f "$native_executable" ]]; then
        echo "[ERROR] Native executable not found. Please build it first using: ./build-native.sh build-local"
        exit 1
    fi
    
    if [[ ! -x "$native_executable" ]]; then
        echo "[INFO] Making native executable runnable..."
        chmod +x "$native_executable"
    fi
    
    echo "[INFO] Starting native executable: $native_executable"
    echo "[INFO] Environment: SPRING_PROFILES_ACTIVE=native"
    echo "[INFO] Press Ctrl+C to stop"
    echo ""
    
    # Set environment variables for OpenTelemetry
    export SPRING_PROFILES_ACTIVE=native
    export OTEL_EXPORTER_JAEGER_ENDPOINT=http://localhost:16686/api/traces
    export OTEL_EXPORTER_PROMETHEUS_HOST=localhost
    export OTEL_EXPORTER_PROMETHEUS_PORT=9090
    export OTEL_RESOURCE_ATTRIBUTES="service.name=taskcenter-service-native"
    
    # Run the native executable
    "$native_executable"
}

# Function to run with Docker Compose
run_docker_compose() {
    print_header "Running with Docker Compose (Full Stack)"
    
    print_status "Starting full stack with native image..."
    docker-compose -f docker-compose.native.yml up -d
    
    print_status "Services starting up..."
    print_status "TaskCenter Native: http://localhost:8080"
    print_status "Grafana: http://localhost:3000 (admin/admin123)"
    print_status "Prometheus: http://localhost:9090"
    print_status "Jaeger: http://localhost:16686"
    print_status "PostgreSQL: localhost:5432"
    print_status "Redis: localhost:6379"
    print_status "Kafka: localhost:9092"
    
    print_status "Checking service status in 30 seconds..."
    sleep 30
    docker-compose -f docker-compose.native.yml ps
}

# Function to stop Docker Compose
stop_docker_compose() {
    print_header "Stopping Docker Compose Stack"
    docker-compose -f docker-compose.native.yml down
    print_status "Stack stopped"
}

# Function to show performance comparison
performance_test() {
    print_header "Performance Test"
    
    if [ ! -f "service/build/native/nativeCompile/taskcenter-service-native" ]; then
        print_error "Native image not found. Please build it first."
        exit 1
    fi
    
    setup_graalvm_env
    
    print_status "Testing startup time and memory usage..."
    
    # Test native startup
    print_status "Testing native image startup..."
    start_time=$(date +%s%N)
    timeout 30s service/build/native/nativeCompile/taskcenter-service-native --spring.profiles.active=native &
    native_pid=$!
    
    # Wait for application to start
    sleep 10
    end_time=$(date +%s%N)
    startup_time=$(( (end_time - start_time) / 1000000 ))
    
    # Get memory usage
    if ps -p $native_pid > /dev/null; then
        memory_usage=$(ps -o rss= -p $native_pid)
        memory_mb=$(( memory_usage / 1024 ))
        print_status "✓ Native startup time: ${startup_time}ms"
        print_status "✓ Native memory usage: ${memory_mb}MB"
        kill $native_pid
    else
        print_warning "Could not measure native performance"
    fi
}

# Function to clean up
cleanup() {
    print_header "Cleanup"
    
    print_status "Cleaning build artifacts..."
    ./gradlew clean
    
    print_status "Removing Docker images..."
    docker rmi taskcenter-service-native:latest 2>/dev/null || true
    
    print_status "Cleanup completed"
}

# Function to show help
show_help() {
    echo "TaskCenter Native Image Build Script"
    echo ""
    echo "Usage: $0 [COMMAND]"
    echo ""
    echo "Commands:"
    echo "  check              Check and install prerequisites (GraalVM, native-image)"
    echo "  env                Show current environment information"
    echo "  install-graalvm    Install GraalVM and native-image"
    echo "  generate-configs   Generate native image configurations using tracing agent"
    echo "  build-local        Build native image locally"
    echo "  build-docker       Build Docker image with native binary"
    echo "  run-local          Run native image locally"
    echo "  run-compose        Run full stack with Docker Compose"
    echo "  stop-compose       Stop Docker Compose stack"
    echo "  performance        Run performance test"
    echo "  cleanup            Clean build artifacts and Docker images"
    echo "  all                Run complete build process (check -> build-local -> build-docker)"
    echo "  help               Show this help message"
    echo ""
    echo "Examples:"
    echo "  $0 check                    # Check and install prerequisites"
    echo "  $0 install-graalvm         # Force install GraalVM"
    echo "  $0 env                     # Show environment info"
    echo "  $0 generate-configs        # Generate configurations"
    echo "  $0 build-local            # Build native image"
    echo "  $0 run-compose            # Run full stack"
    echo ""
    echo "Environment:"
    echo "  GraalVM will be installed to: $GRAALVM_HOME"
    echo "  Environment script: ./graalvm-env.sh"
}

# Main script logic
case "$1" in
    check)
        check_prerequisites
        ;;
    env)
        show_environment
        ;;
    install-graalvm)
        install_graalvm
        setup_graalvm_env
        install_native_image
        ;;
    generate-configs)
        check_prerequisites
        generate_configs
        ;;
    build-local)
        check_prerequisites
        build_local
        ;;
    build-docker)
        check_prerequisites
        build_docker
        ;;
    run-local)
        run_local
        ;;
    run-compose)
        run_docker_compose
        ;;
    stop-compose)
        stop_docker_compose
        ;;
    performance)
        performance_test
        ;;
    cleanup)
        cleanup
        ;;
    all)
        check_prerequisites
        build_local
        build_docker
        ;;
    help|--help|-h)
        show_help
        ;;
    *)
        print_error "Unknown command: $1"
        echo ""
        show_help
        exit 1
        ;;
esac 