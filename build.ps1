#requires -Version 7.0
# Build against a local, previously launched Fabric installation on Windows.
param(
    [Parameter(Mandatory)][string]$Instance,
    [string]$Install,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
$Instance = (Resolve-Path -LiteralPath $Instance).Path
if (!$Install) { $Install = Join-Path $Instance '..\..\Install' }
$Install = (Resolve-Path -LiteralPath $Install).Path
if (!$Jdk) { throw 'Pass -Jdk or set JAVA_HOME to your JDK 25 directory.' }
$javac = Join-Path $Jdk 'bin\javac.exe'
$jar = Join-Path $Jdk 'bin\jar.exe'
if ((& $javac -version) -notmatch '^javac 25(\.|$)') { throw 'Build with JDK 25.' }

$metadata = Get-Content -LiteralPath "$PSScriptRoot\src\fabric.mod.json" -Raw | ConvertFrom-Json
$mc = $metadata.depends.minecraft
$loader = $metadata.depends.fabricloader -replace '^>=', ''
$vanilla = "$Install\versions\$mc\$mc"
$profile = "fabric-loader-$loader-$mc"
$fabric = "$Install\versions\$profile\$profile.json"
$libs = (Get-Content -LiteralPath "$vanilla.json" -Raw | ConvertFrom-Json).libraries
$loaderLibs = (Get-Content -LiteralPath $fabric -Raw | ConvertFrom-Json).libraries
$api = Get-ChildItem -LiteralPath "$Instance\.fabric" -Recurse -Filter '*.jar' -File
if (!$api) { throw 'Launch the instance with Fabric API installed first.' }
$paths = @(
    "$vanilla.jar"
    foreach ($lib in $libs) {
        if ($lib.downloads.artifact.path) { Join-Path "$Install\libraries" $lib.downloads.artifact.path }
    }
    foreach ($lib in $loaderLibs) {
        $group, $name, $version = $lib.name.Split(':')
        $group = $group.Replace('.', '\')
        "$Install\libraries\$group\$name\$version\$name-$version.jar"
    }
    $api.FullName
)
$classpath = ($paths | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf }) -join ';'
$sources = (Get-ChildItem -LiteralPath "$PSScriptRoot\src" -File -Filter '*.java').FullName
$out = Join-Path $PSScriptRoot 'build'
$classes = Join-Path $out ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$artifact = Join-Path $out "ai-agent-connection-$($metadata.version).jar"
& $javac -proc:none -encoding UTF-8 -cp $classpath -d $classes @sources
if ($LASTEXITCODE) { throw 'Compilation failed.' }
& $jar cf $artifact -C $classes . -C "$PSScriptRoot\src" fabric.mod.json `
    -C $PSScriptRoot companion/bridge.mjs -C $PSScriptRoot companion/Setup.txt
if ($LASTEXITCODE) { throw 'Packaging failed.' }
Get-FileHash -LiteralPath $artifact -Algorithm SHA256
