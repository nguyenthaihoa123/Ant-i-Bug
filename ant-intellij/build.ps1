param(
    [string]$IdeaHome = (Split-Path (Split-Path (Get-Command idea64.exe).Source)),
    [string]$Repository = "$HOME\.m2\repository",
    [switch]$Verify
)
$ErrorActionPreference = 'Stop'
if ((Get-Content "$IdeaHome\build.txt" -Raw) -notmatch '-243\.') { throw 'Expected IntelliJ Platform 243' }
$repo = (Resolve-Path $Repository).Path
$src = "$PSScriptRoot\src\main"
$descriptor = [xml](Get-Content -LiteralPath "$src\resources\META-INF\plugin.xml" -Raw -Encoding UTF8)
$version = $descriptor.'idea-plugin'.version
$out = Join-Path $PSScriptRoot ('target\build-' + [guid]::NewGuid().ToString('N').Substring(0,8))
$plugin = "$out\AntFramework"
$worker = "$plugin\worker"
$lib = "$plugin\lib"
New-Item -ItemType Directory -Path $worker,$lib,"$out\ui","$out\recorder","$out\tests" | Out-Null
foreach ($artifact in @(
    "ant\ant-cli\$version\ant-cli-$version.jar",
    'com\microsoft\playwright\playwright\1.64.0\playwright-1.64.0.jar',
    'com\microsoft\playwright\driver\1.64.0\driver-1.64.0.jar',
    'com\microsoft\playwright\driver-bundle\1.64.0\driver-bundle-1.64.0.jar',
    'com\google\code\gson\gson\2.14.0\gson-2.14.0.jar',
    'org\jspecify\jspecify\1.0.1\jspecify-1.0.1.jar'
)) { Copy-Item -LiteralPath "$repo\$artifact" -Destination $worker }
function Invoke-BuildCommand([string]$program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "$program failed ($LASTEXITCODE)" }
}
$sdk = "$IdeaHome\lib\*"
$flags = @('--release','21','-proc:none','-encoding','UTF-8')
Invoke-BuildCommand javac ($flags + @('-cp',$sdk,'-d',"$out\ui","$src\java\ant\idea\Actions.java"))
Invoke-BuildCommand jar @('cf',"$lib\ant-tools.jar",'-C',"$out\ui",'.','-C',"$src\resources",'META-INF')
Invoke-BuildCommand javac ($flags + @('-cp',"$worker\*",'-d',"$out\recorder","$src\java\ant\idea\Recorder.java"))
Invoke-BuildCommand jar @('cf',"$worker\recorder.jar",'-C',"$out\recorder",'.','-C',"$src\resources",'record.js')
$zip = "$out\AntFramework.zip"
Invoke-BuildCommand jar @('--create','--no-manifest','--file',$zip,'-C',$out,'AntFramework')
Write-Output $zip
if ($Verify) {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $cp = "$worker\*;$lib\*;$sdk"
    Invoke-BuildCommand javac ($flags + @('-cp',$cp,'-d',"$out\tests","$PSScriptRoot\src\test\java\ant\idea\RecorderCheck.java"))
    $sample = "$out\Sample Project"
    Invoke-BuildCommand java @('-cp',"$worker\*",'ant.cli.AntCli','init',$sample)
    Invoke-BuildCommand java @('-cp',"$worker\*",'ant.cli.AntCli','generate','test','Orders',$sample)
    Invoke-BuildCommand java @('-cp',"$out\tests;$cp",'ant.idea.RecorderCheck',$sample,"$PSScriptRoot\example.html")
    Invoke-BuildCommand mvn @('-o','-B','-ntp','-f',"$sample\pom.xml","-Dmaven.repo.local=$repo",'test','-Dtest=OrdersTest,ReplayTest')
}
