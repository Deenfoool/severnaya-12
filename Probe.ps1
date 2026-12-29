$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$m="$env:APPDATA\.minecraft"
$v=Get-Content "$m\versions\Custom\Custom.json" -Raw | ConvertFrom-Json
$game="$PSScriptRoot\probe"
if (!(Test-Path "$m\versions\Custom\Custom.jar")) { throw 'Custom profile missing. Use gradlew.bat runClient for a development launch.' }
New-Item -ItemType Directory -Force "$game\natives"|Out-Null
foreach ($native in 'glfw.dll','jemalloc.dll','lwjgl.dll','lwjgl_opengl.dll','lwjgl_stb.dll','OpenAL.dll') {
    if (!(Test-Path "$game\natives\$native")) { Copy-Item -LiteralPath "$m\versions\Custom\natives\$native" -Destination "$game\natives" }
}
$lib="$m\libraries"
$cp=foreach($l in $v.libraries){
 if($l.name -match 'linux|macos|windows-|objc'){continue}
 $path=$l.artifact.path -replace '^libraries/',''
 (Resolve-Path "$lib\$path").Path
}
$cp+="$m\versions\Custom\Custom.jar"
$opts=@('-Xms512M','-Xmx4G')
foreach($a in $v.arguments.jvm){
 if($a.rules){continue}
 $opts+=($a.values[0].Replace('${natives_directory}',"$game\natives").Replace('${library_directory}',$lib).Replace('${classpath_separator}',';').Replace('${classpath}',($cp -join ';')).Replace('${version_name}','Custom').Replace('${launcher_name}','BDengine').Replace('${launcher_version}','1.0'))
}
$opts+=@('cpw.mods.bootstraplauncher.BootstrapLauncher','--username','Explorer','--version','Custom','--gameDir',$game,'--assetsDir',"$m\assets",'--assetIndex','5','--accessToken','0','--userType','legacy','--width','1200','--height','700','--launchTarget','forgeclient','--fml.forgeVersion','47.4.10','--fml.mcVersion','1.20.1','--fml.forgeGroup','net.minecraftforge','--fml.mcpVersion','20230612.114412')
Set-Location $game
$opts|ForEach-Object {'"'+$_.Replace('\','/')+'"'}|Set-Content launch.args -Encoding ASCII
$java="$m\runtime\java-runtime-gamma\windows\java-runtime-gamma\bin\javaw.exe"
Start-Process -FilePath $java -ArgumentList '@launch.args' -WorkingDirectory $game -RedirectStandardOutput "$game\console.log" -RedirectStandardError "$game\error.log" -PassThru



