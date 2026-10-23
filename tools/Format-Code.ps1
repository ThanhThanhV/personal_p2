[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$IdeaHome,
    [string]$JavaHome,
    [string[]]$Path,
    [switch]$Check
)

$ErrorActionPreference = 'Stop'
$taskRepository = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$taskFormatter = Join-Path $IdeaHome 'bin/format.bat'
$taskSettings = Join-Path $taskRepository 'config/intellij-code-style.xml'
if (-not (Test-Path -LiteralPath $taskFormatter -PathType Leaf)) {
    throw "Khong tim thay formatter IntelliJ: $taskFormatter"
}

if (-not $Path) {
    # Chi format Java dang thay doi, gom ca file moi; khong format lai toan repository.
    $taskTracked = & git -C $taskRepository diff --name-only --diff-filter=ACMR HEAD -- '*.java'
    if ($LASTEXITCODE -ne 0) { throw 'Khong doc duoc danh sach file Java da thay doi.' }
    $taskUntracked = & git -C $taskRepository ls-files --others --exclude-standard -- '*.java'
    if ($LASTEXITCODE -ne 0) { throw 'Khong doc duoc danh sach file Java moi.' }
    $Path = @($taskTracked) + @($taskUntracked)
}

$taskFiles = @($Path | Where-Object { $_ } | ForEach-Object {
    $taskAbsolute = if ([IO.Path]::IsPathRooted($_)) { [IO.Path]::GetFullPath($_) }
    else { [IO.Path]::GetFullPath((Join-Path $taskRepository $_)) }
    $taskPrefix = $taskRepository.TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
    if (-not $taskAbsolute.StartsWith($taskPrefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Chi cho phep format file trong repository: $taskAbsolute"
    }
    if (-not $taskAbsolute.EndsWith('.java', [StringComparison]::OrdinalIgnoreCase) -or
        -not (Test-Path -LiteralPath $taskAbsolute -PathType Leaf)) {
        throw "Can chi dinh file Java da ton tai: $taskAbsolute"
    }
    $taskAbsolute
} | Sort-Object -Unique)
if ($taskFiles.Count -eq 0) { Write-Output 'Khong co file Java can format.'; exit 0 }

# Runtime rieng de formatter khong tranh cache/config cua IDE dang mo.
$taskRuntime = Join-Path ([IO.Path]::GetTempPath()) ('scm-inv-intellij-formatter/' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $taskRuntime -Force | Out-Null
$taskProperties = Join-Path $taskRuntime 'formatter.properties'
$taskVmOptions = Join-Path $taskRuntime 'formatter.vmoptions'
$taskRuntimeForJava = $taskRuntime.Replace('\', '/')
$taskUtf8 = New-Object System.Text.UTF8Encoding($false)
$taskPropertyText = @"
idea.config.path=$taskRuntimeForJava/config
idea.system.path=$taskRuntimeForJava/system
idea.plugins.path=$taskRuntimeForJava/plugins
idea.log.path=$taskRuntimeForJava/log
idea.initially.ask.config=false
"@
[IO.File]::WriteAllText($taskProperties, $taskPropertyText, $taskUtf8)
[IO.File]::WriteAllText($taskVmOptions, "-Xms128m`n-Xmx1024m`n-XX:+UseG1GC`n-Djava.awt.headless=true", $taskUtf8)
$taskOldProperties = $env:IDEA_PROPERTIES
$taskOldVmOptions = $env:IDEA_VM_OPTIONS
$taskOldJdk = $env:IDEA_JDK
$taskHasDifferences = $false
try {
    $env:IDEA_PROPERTIES = $taskProperties
    $env:IDEA_VM_OPTIONS = $taskVmOptions
    if ($JavaHome) { $env:IDEA_JDK = $JavaHome }
    for ($taskOffset = 0; $taskOffset -lt $taskFiles.Count; $taskOffset += 12) {
        # Batch ngan de khong vuot gioi han command line Windows.
        # Moi tien trinh co cache rieng, tranh tranh chap file luc IntelliJ dong project tren Windows.
        $taskBatchProperties = $taskPropertyText.Replace($taskRuntimeForJava, "$taskRuntimeForJava/batch-$taskOffset")
        [IO.File]::WriteAllText($taskProperties, $taskBatchProperties, $taskUtf8)
        $taskLast = [Math]::Min($taskOffset + 11, $taskFiles.Count - 1)
        $taskArguments = @('-s', $taskSettings, '-charset', 'UTF-8')
        if ($Check) { $taskArguments += '-d' }
        $taskArguments += $taskFiles[$taskOffset..$taskLast]
        & $taskFormatter @taskArguments
        if ($LASTEXITCODE -ne 0) {
            if ($Check -and $LASTEXITCODE -eq 1) { $taskHasDifferences = $true }
            else { throw "Formatter that bai, exit code $LASTEXITCODE" }
        }
    }
} finally {
    $env:IDEA_PROPERTIES = $taskOldProperties
    $env:IDEA_VM_OPTIONS = $taskOldVmOptions
    $env:IDEA_JDK = $taskOldJdk
}
if ($taskHasDifferences) { Write-Output 'Con file Java chua dung code style.'; exit 1 }
Write-Output ("Da {0} {1} file Java bang IntelliJ IDEA formatter." -f $(if ($Check) { 'kiem tra' } else { 'format' }), $taskFiles.Count)
