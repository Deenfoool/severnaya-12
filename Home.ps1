[CmdletBinding()]
param([switch]$Update,[switch]$Offline,[switch]$NoLaunch,[switch]$Test,[switch]$UseJar)
$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    if ($Test -and $UseJar) { throw 'Test requires a source build.' }
    if ($Update) {
        $branch=git branch --show-current
        if ($LASTEXITCODE -or $branch -ne 'main') { throw 'Switch to main first.' }
        $pending=git status --porcelain
        if ($LASTEXITCODE -or $pending) { throw 'Local edits found. Commit or reconcile them before updating.' }
        git pull --ff-only origin main
        if ($LASTEXITCODE) { throw 'Could not fast-forward main. Local files were not reset.' }
    }
    foreach ($asset in 'levels\Severnaya-12.bdengine','intro\Menu.bdengine','intro\Severnaya-12-Intro-v04.bdengine','intro\Intro-Track-v01.json','polus90\app\index.html','polus90\PolusBridge.dll','polus90\WebView2Loader.dll'){
        if (!(Test-Path -LiteralPath "run\$asset")) { throw "Missing run\$asset" }
    }
    $arguments=@('clean','build')
    if ($Offline) { $arguments+='--offline' }
    if ($Test) {
        & .\gradlew.bat @arguments -Pprobe
        if ($LASTEXITCODE) { throw 'Probe build failed.' }
        foreach ($folder in 'levels','intro','polus90\app','mods'){
            New-Item -ItemType Directory -Force "probe\$folder"|Out-Null
        }
        Copy-Item run\levels\Severnaya-12.bdengine probe\levels\
        Copy-Item run\intro\*.bdengine,run\intro\Intro-Track-v01.json probe\intro\
        Copy-Item run\polus90\app\index.html probe\polus90\app\
        Copy-Item run\polus90\*.dll probe\polus90\
        $archive=New-Item -ItemType Directory -Force ("backups\probe-"+[guid]::NewGuid())
        Get-ChildItem probe\mods -Filter 'bdengine-*.jar' -File | Move-Item -Destination $archive.FullName
        Copy-Item build\libs\bdengine-*.jar probe\mods\
        $proc=& .\Probe.ps1
        Set-Location -LiteralPath $PSScriptRoot
        if (!$proc.WaitForExit(240000)) { throw 'Probe timed out. Inspect probe\console.log' }
        foreach ($line in 'MENU OK GL 0','Intro OK','F5 journal OK','LIVING OK 6','CHECK GL 0') {
            if (!(Select-String -Quiet -SimpleMatch $line probe\console.log)) { throw "Missing $line. Inspect probe\error.log and probe\console.log" }
        }
        Write-Host 'Game tests passed.'
    }
    if (!$UseJar) {
        & .\gradlew.bat @arguments
        if ($LASTEXITCODE) { throw 'Release build failed.' }
    }
    $folder=if ($UseJar) {'dist'} else {'build\libs'}
    $files=@(Get-ChildItem -LiteralPath $folder -Filter 'bdengine-*.jar' -File)
    if ($files.Count -ne 1) { throw "Expected one release in $folder" }
    $jar=$files[0]
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip=[IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
        if ($zip.GetEntry('bdengine/Probe.class') -or !$zip.GetEntry('bdengine/Engine.class')) { throw 'Invalid release.' }
    } finally { $zip.Dispose() }
    $mods=New-Item -ItemType Directory -Force run\mods
    $old=@(Get-ChildItem -LiteralPath $mods.FullName -Filter 'bdengine-*.jar' -File)
    if ($old.Count -gt 1) { throw 'Multiple local BD Engine mods. Check run\mods.' }
    $backup=$null
    if ($old.Count) {
        $dir=New-Item -ItemType Directory -Force ("backups\release-"+[guid]::NewGuid())
        $backup=Join-Path $dir.FullName $old[0].Name
        Move-Item -LiteralPath $old[0].FullName -Destination $backup
    }
    try { Copy-Item -LiteralPath $jar.FullName -Destination $mods.FullName }
    catch {
        if ($backup) { Copy-Item -LiteralPath $backup -Destination $mods.FullName -Force }
        throw
    }
    Write-Host "Installed $($jar.Name)"
    if (!$NoLaunch) { & .\Start.ps1 }
} finally { Pop-Location }
