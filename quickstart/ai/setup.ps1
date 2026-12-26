param([switch]$SkipChromium)

$ErrorActionPreference = 'Stop'
$null = Get-Command java, mvn
$repository = Join-Path $PSScriptRoot '.ant/repository'
$bundle = Join-Path $PSScriptRoot '.ant-bundle/repository/ant'
$reactor = Join-Path $PSScriptRoot '../../ant-reactor.xml'
$workspace = Join-Path $PSScriptRoot '.ant'
New-Item -ItemType Directory -Path $repository -Force | Out-Null

function Invoke-Maven([string[]]$Arguments) {
    & mvn @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Maven failed with exit code $LASTEXITCODE" }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    if (Test-Path -LiteralPath $bundle -PathType Container) {
        Copy-Item -LiteralPath $bundle -Destination $repository -Recurse -Force
    } elseif (Test-Path -LiteralPath $reactor -PathType Leaf) {
        Invoke-Maven @('-B', '-ntp', '-f', $reactor, '-pl', 'ant-web,ant-cli', '-am',
            "-Dmaven.repo.local=$repository", '-DskipTests', 'install')
    } else {
        throw 'Use the extracted Quickstart ZIP or run setup inside the Ant source checkout.'
    }
    if (-not $SkipChromium -and $env:ANT_SKIP_CHROMIUM_INSTALL -ne '1') {
        Invoke-Maven @('-B', '-ntp', "-Dmaven.repo.local=$repository",
            'org.codehaus.mojo:exec-maven-plugin:3.8.0:java',
            '-Dexec.mainClass=com.microsoft.playwright.CLI', '-Dexec.classpathScope=test',
            '-Dexec.args=install chromium')
    }
    $cli = Join-Path $repository 'ant/ant-cli/1.0.0/ant-cli-1.0.0.jar'
    Copy-Item -LiteralPath $cli -Destination (Join-Path $workspace 'ant-cli.jar') -Force
    Write-Output 'Ready. Run: java -jar .ant/ant-cli.jar test . --json'
} finally {
    Pop-Location
}
