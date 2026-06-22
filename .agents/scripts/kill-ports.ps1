# Utility script to kill processes listening on typical SCM Inv Service ports (8080, 5432, 6379, 9092, 5984, etc.)
param (
    [int[]]$Ports = @(8080, 5432, 6379, 9092, 5984)
)

Write-Host "Checking for processes on ports: $($Ports -join ', ')..." -ForegroundColor Cyan

foreach ($port in $Ports) {
    # Find process ID using Get-NetTCPConnection
    $connections = Get-NetTCPConnection -LocalPort $port -ErrorAction SilentlyContinue
    if ($connections) {
        $pids = $connections.OwningProcess | Select-Object -Unique
        foreach ($pid in $pids) {
            try {
                $process = Get-Process -Id $pid -ErrorAction SilentlyContinue
                if ($process) {
                    Write-Host "Killing process '$($process.Name)' (PID $pid) listening on port $port..." -ForegroundColor Yellow
                    Stop-Process -Id $pid -Force
                    Write-Host "Successfully killed PID $pid." -ForegroundColor Green
                }
            } catch {
                Write-Host "Failed to kill process PID $pid: $_" -ForegroundColor Red
            }
        }
    } else {
        Write-Host "Port $port is free." -ForegroundColor Gray
    }
}
