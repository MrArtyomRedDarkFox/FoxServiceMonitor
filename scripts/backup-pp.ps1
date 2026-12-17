# FoxServiceMonitor PM11: backup the migrated test database only.
# Save this script in the project's scripts directory.
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$db = 'foxmonitor_pp_test'
$backupDir = Join-Path $project 'backups\pp'
$null = New-Item -ItemType Directory -Path $backupDir -Force
$started = [DateTimeOffset]::UtcNow
$stamp = $started.ToString('yyyyMMdd_HHmmss_fff')
$token = [Guid]::NewGuid().ToString('N').Substring(0,8)
$file = "${db}_${stamp}_${token}.dump"
$remote = "/tmp/$file"
$local = Join-Path $backupDir $file
$partial = "$local.partial"
$log = Join-Path $backupDir 'backup-run.log'
$status = 'FAILED'
$size = 0
$details = 'Backup or validation failed; see local log'
$logged = $false
function Invoke-DockerChecked {
    param([string[]]$CommandArgs)
    & docker @CommandArgs
    if ($LASTEXITCODE -ne 0) { throw "Docker command failed (exit $LASTEXITCODE)" }
}
function Write-RunLog([string]$message) {
    $line = "$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz') $message"
    Add-Content -LiteralPath $log -Value $line -Encoding UTF8
    Write-Host $line
}
Push-Location -LiteralPath $project
try {
    Write-RunLog "START $file"
    try {
        Invoke-DockerChecked -CommandArgs @('compose','exec','-T','db','pg_dump','-U','foxmonitor','-d',$db,'-Fc','-f',$remote)
        Invoke-DockerChecked -CommandArgs @('compose','exec','-T','db','pg_restore','-l',$remote) | Out-Null
        Invoke-DockerChecked -CommandArgs @('compose','cp',"db:$remote",$partial)
        $size = (Get-Item -LiteralPath $partial).Length
        if ($size -le 0) { throw 'Empty backup file' }
        Move-Item -LiteralPath $partial -Destination $local
        $status = 'SUCCESS'
        $details = 'pg_dump and archive TOC validation passed; copied to host'
    } catch {
        Write-RunLog "ERROR $($_.Exception.Message)"
        if (Test-Path -LiteralPath $partial) { Remove-Item -LiteralPath $partial -Force }
        $size = 0
    }
    $finished = [DateTimeOffset]::UtcNow
    if ($finished -lt $started) { $finished = $started }
    # All interpolated SQL values are generated locally (not user input).
    $sql = "INSERT INTO public.backup_log(started_at,finished_at,status,file_name,size_bytes,details) VALUES ('$($started.ToString('o'))','$($finished.ToString('o'))','$status','$file',$size,'$details');"
    try {
        Invoke-DockerChecked -CommandArgs @('compose','exec','-T','db','psql','-X','-U','foxmonitor','-d',$db,'-v','ON_ERROR_STOP=1','-c',$sql)
        $logged = $true
    } catch { Write-RunLog "DB LOG ERROR $($_.Exception.Message)" }
    try { Invoke-DockerChecked -CommandArgs @('compose','exec','-T','db','rm','-f',$remote) } catch { Write-RunLog 'WARN: temporary archive cleanup failed' }
    Write-RunLog "$status $file bytes=$size db_log=$logged"
} finally { Pop-Location }
if ($status -ne 'SUCCESS' -or -not $logged) { exit 1 }
exit 0
