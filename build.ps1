<#
.SYNOPSIS
    Build, self-test and prepare the LingoFuse-javaAgent probe.

.DESCRIPTION
    Requires JDK 22 or later. Downloads the Jackson 2.17.2 jars into
    target\libs when missing, compiles main and test sources with javac,
    then runs the plain-Java protocol self-test.
#>

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$libDir = Join-Path $root 'target\libs'
$mainOut = Join-Path $root 'target\classes'
$testOut = Join-Path $root 'target\test-classes'

New-Item -ItemType Directory -Force -Path $libDir, $mainOut, $testOut | Out-Null

$base = 'https://repo1.maven.org/maven2/com/fasterxml/jackson/core'
$jars = @{
    'jackson-databind-2.17.2.jar'    = "$base/jackson-databind/2.17.2/jackson-databind-2.17.2.jar"
    'jackson-core-2.17.2.jar'        = "$base/jackson-core/2.17.2/jackson-core-2.17.2.jar"
    'jackson-annotations-2.17.2.jar' = "$base/jackson-annotations/2.17.2/jackson-annotations-2.17.2.jar"
}

foreach ($name in $jars.Keys) {
    $dest = Join-Path $libDir $name
    if (-not (Test-Path -LiteralPath $dest)) {
        Invoke-WebRequest -Uri $jars[$name] -OutFile $dest -TimeoutSec 120
    }
}

$javac = (Get-Command javac -ErrorAction Stop).Source
$java = (Get-Command java -ErrorAction Stop).Source
$cp = (($jars.Keys | Sort-Object | ForEach-Object { Join-Path $libDir $_ }) -join ';')

$mainSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\main\java') -Recurse -Filter '*.java' |
    ForEach-Object { $_.FullName })
if ($mainSources.Count -eq 0) {
    throw 'No Java main sources found.'
}

& $javac '--release' '22' '-encoding' 'UTF-8' '-cp' $cp '-d' $mainOut @mainSources
if ($LASTEXITCODE -ne 0) {
    throw "javac main compile failed with exit code $LASTEXITCODE"
}

$testSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\test\java') -Recurse -Filter '*.java' |
    ForEach-Object { $_.FullName })
if ($testSources.Count -gt 0) {
    & $javac '--release' '22' '-encoding' 'UTF-8' '-cp' "$mainOut;$cp" '-d' $testOut @testSources
    if ($LASTEXITCODE -ne 0) {
        throw "javac test compile failed with exit code $LASTEXITCODE"
    }
}

& $java '--enable-native-access=ALL-UNNAMED' '-cp' "$testOut;$mainOut;$cp" 'z_agenthub.ProtocolSelfTest'
if ($LASTEXITCODE -ne 0) {
    throw "ProtocolSelfTest failed with exit code $LASTEXITCODE"
}

Write-Host ''
Write-Host 'Build complete.'
Write-Host 'Run the probe (ensure the LingoFuse native library is on PATH):'
Write-Host 'java --enable-native-access=ALL-UNNAMED -cp "target/classes;target/libs/*" z_agenthub.ZAgentHubProbe'