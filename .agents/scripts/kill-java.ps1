# Utility script to kill running Java/Spring Boot processes of this service
Write-Host "Searching for running java/javaw processes..." -ForegroundColor Cyan
$processes = Get-Process -Name "java", "javaw" -ErrorAction SilentlyContinue

if ($processes) {
    foreach ($proc in $processes) {
        try {
            $cmdLine = (Get-CimInstance Win32_Process -Filter "ProcessId = $($proc.Id)").CommandLine
            if ($cmdLine -like "*scm-inv*" -or $cmdLine -like "*inv*") {
                Write-Host "Killing Spring Boot/Java process (PID: $($proc.Id)) - Cmd: $cmdLine" -ForegroundColor Yellow
                Stop-Process -Id $proc.Id -Force
                Write-Host "Process PID $($proc.Id) terminated." -ForegroundColor Green
            } else {
                Write-Host "Skipping Java process (PID: $($proc.Id)) - Cmd: $cmdLine" -ForegroundColor Gray
            }
        } catch {
            Write-Host "Error checking process $($proc.Id): $_" -ForegroundColor Red
        }
    }
} else {
    Write-Host "No java/javaw processes running." -ForegroundColor Gray
}
