#!/bin/bash

# TaskCenter Monitoring Stack Management Script

COMPOSE_FILE="docker-compose.monitoring.yml"
PROJECT_NAME="taskcenter-monitoring"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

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

# Function to check if Docker is running
check_docker() {
    if ! docker info > /dev/null 2>&1; then
        print_error "Docker is not running. Please start Docker first."
        exit 1
    fi
}

# Function to start monitoring stack
start_monitoring() {
    print_header "Starting TaskCenter Monitoring Stack"
    check_docker
    
    # Create logs directory if not exists
    mkdir -p service/logs
    
    # Start services
    docker-compose -f $COMPOSE_FILE -p $PROJECT_NAME up -d
    
    if [ $? -eq 0 ]; then
        print_status "Monitoring stack started successfully!"
        echo ""
        print_status "Services available at:"
        echo "  📊 Grafana:    http://localhost:3000 (admin/admin123)"
        echo "  📈 Prometheus: http://localhost:9090"
        echo "  🔗 Jaeger:     http://localhost:16686"
        echo "  📝 Loki:       http://localhost:3100"
        echo "  🖥️  Node Exp:   http://localhost:9100"
        echo "  🐳 cAdvisor:   http://localhost:8080"
    else
        print_error "Failed to start monitoring stack"
        exit 1
    fi
}

# Function to stop monitoring stack
stop_monitoring() {
    print_header "Stopping TaskCenter Monitoring Stack"
    docker-compose -f $COMPOSE_FILE -p $PROJECT_NAME down
    print_status "Monitoring stack stopped"
}

# Function to restart monitoring stack
restart_monitoring() {
    print_header "Restarting TaskCenter Monitoring Stack"
    stop_monitoring
    sleep 2
    start_monitoring
}

# Function to show status
show_status() {
    print_header "TaskCenter Monitoring Stack Status"
    docker-compose -f $COMPOSE_FILE -p $PROJECT_NAME ps
}

# Function to show logs
show_logs() {
    local service=$1
    if [ -z "$service" ]; then
        print_header "All Services Logs"
        docker-compose -f $COMPOSE_FILE -p $PROJECT_NAME logs -f
    else
        print_header "Logs for $service"
        docker-compose -f $COMPOSE_FILE -p $PROJECT_NAME logs -f $service
    fi
}

# Function to cleanup (remove volumes)
cleanup() {
    print_header "Cleaning up TaskCenter Monitoring Stack"
    print_warning "This will remove all data including dashboards, metrics, and logs!"
    read -p "Are you sure? (y/N): " -n 1 -r
    echo
    if [[ $REPLY =~ ^[Yy]$ ]]; then
        docker-compose -f $COMPOSE_FILE -p $PROJECT_NAME down -v
        docker volume prune -f
        print_status "Cleanup completed"
    else
        print_status "Cleanup cancelled"
    fi
}

# Function to backup data
backup_data() {
    print_header "Backing up Monitoring Data"
    local backup_dir="backup/$(date +%Y%m%d_%H%M%S)"
    mkdir -p $backup_dir
    
    # Backup Grafana data
    print_status "Backing up Grafana data..."
    docker run --rm -v ${PROJECT_NAME}_grafana-storage:/data -v $(pwd)/$backup_dir:/backup alpine tar czf /backup/grafana-backup.tar.gz /data
    
    # Backup Prometheus data
    print_status "Backing up Prometheus data..."
    docker run --rm -v ${PROJECT_NAME}_prometheus-storage:/data -v $(pwd)/$backup_dir:/backup alpine tar czf /backup/prometheus-backup.tar.gz /data
    
    print_status "Backup completed in $backup_dir"
}

# Function to restore data
restore_data() {
    local backup_dir=$1
    if [ -z "$backup_dir" ]; then
        print_error "Please specify backup directory"
        exit 1
    fi
    
    if [ ! -d "$backup_dir" ]; then
        print_error "Backup directory $backup_dir does not exist"
        exit 1
    fi
    
    print_header "Restoring Monitoring Data from $backup_dir"
    
    # Stop services first
    stop_monitoring
    
    # Restore Grafana data
    if [ -f "$backup_dir/grafana-backup.tar.gz" ]; then
        print_status "Restoring Grafana data..."
        docker run --rm -v ${PROJECT_NAME}_grafana-storage:/data -v $(pwd)/$backup_dir:/backup alpine tar xzf /backup/grafana-backup.tar.gz -C /
    fi
    
    # Restore Prometheus data
    if [ -f "$backup_dir/prometheus-backup.tar.gz" ]; then
        print_status "Restoring Prometheus data..."
        docker run --rm -v ${PROJECT_NAME}_prometheus-storage:/data -v $(pwd)/$backup_dir:/backup alpine tar xzf /backup/prometheus-backup.tar.gz -C /
    fi
    
    print_status "Restore completed. Starting services..."
    start_monitoring
}

# Function to show help
show_help() {
    echo "TaskCenter Monitoring Stack Management"
    echo ""
    echo "Usage: $0 [COMMAND] [OPTIONS]"
    echo ""
    echo "Commands:"
    echo "  start              Start the monitoring stack"
    echo "  stop               Stop the monitoring stack"
    echo "  restart            Restart the monitoring stack"
    echo "  status             Show status of all services"
    echo "  logs [service]     Show logs (all services or specific service)"
    echo "  cleanup            Stop and remove all data (volumes)"
    echo "  backup             Backup monitoring data"
    echo "  restore <dir>      Restore monitoring data from backup directory"
    echo "  help               Show this help message"
    echo ""
    echo "Examples:"
    echo "  $0 start                    # Start monitoring stack"
    echo "  $0 logs grafana            # Show Grafana logs"
    echo "  $0 restore backup/20231201_120000  # Restore from backup"
    echo ""
    echo "Services:"
    echo "  grafana, prometheus, loki, promtail, jaeger, node-exporter, cadvisor"
}

# Main script logic
case "$1" in
    start)
        start_monitoring
        ;;
    stop)
        stop_monitoring
        ;;
    restart)
        restart_monitoring
        ;;
    status)
        show_status
        ;;
    logs)
        show_logs $2
        ;;
    cleanup)
        cleanup
        ;;
    backup)
        backup_data
        ;;
    restore)
        restore_data $2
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