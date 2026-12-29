$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
if (!(Test-Path 'embedded/sdk/build/native/include/WebView2.h')) {
    $package='Microsoft.Web.WebView2'
    $version='1.0.2903.40'
    $url="https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$version/microsoft.web.webview2.$version.nupkg"
    Invoke-WebRequest -Uri $url -OutFile embedded/sdk.zip
    Expand-Archive -LiteralPath embedded/sdk.zip -DestinationPath embedded/sdk -Force
}
$jdk=Split-Path (Split-Path (Get-Command javac).Source);g++ -std=c++17 -O2 -shared -static -I"$jdk/include" -I"$jdk/include/win32" -Iembedded/sdk/build/native/include embedded/polus.cpp -o embedded/PolusBridge.dll -lole32 -luuid -luser32 -lgdi32
if ($LASTEXITCODE) {throw 'Bridge compilation failed'}
} finally {Pop-Location}

