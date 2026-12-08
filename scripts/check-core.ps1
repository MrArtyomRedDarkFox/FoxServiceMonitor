$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
$work = Join-Path ([System.IO.Path]::GetTempPath()) ('foxmonitor-' + [guid]::NewGuid())
try {
    New-Item -ItemType Directory -Path $work | Out-Null
    javac -d $work src/main/java/ru/foxmonitor/Models.java src/main/java/ru/foxmonitor/ProbeClassifier.java src/main/java/ru/foxmonitor/StatisticsCalculator.java src/test/java/ru/foxmonitor/CoreChecks.java
    if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
    java -cp $work ru.foxmonitor.CoreChecks
    if ($LASTEXITCODE -ne 0) { throw 'tests failed' }
} finally { Remove-Item $work -Recurse -Force; Pop-Location }
