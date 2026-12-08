# Runs the Gradle wrapper with a project-local Gradle home.
# Uses JAVA_HOME when set; it must point at a JDK 21 or newer.
$env:GRADLE_USER_HOME = Join-Path $PSScriptRoot '.gradle-home'
if (-not $env:JAVA_HOME) {
    $candidate = Get-ChildItem (Join-Path $env:USERPROFILE '.jdks') -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '21' } | Select-Object -First 1
    if ($candidate) { $env:JAVA_HOME = $candidate.FullName }
}
& (Join-Path $PSScriptRoot 'gradlew.bat') @args
exit $LASTEXITCODE
