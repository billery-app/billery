param(
    [string]$TauriArgs = ""
)

$OriginalLocation = Get-Location

# ============================================================================
# Build script for Billery Desktop (Tauri + Spring Boot + H2)
# Produces Windows installer (.exe via NSIS or .msi via WiX)
# ============================================================================

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RootDir = Split-Path -Parent $ScriptDir
$BackendDir = Join-Path $RootDir "backend"
$FrontendDir = Join-Path $RootDir "frontend"
# the Tauri project (it used to live in frontend/src-tauri)
$TauriDir = Join-Path $RootDir "app-desktop"
$ResourcesDir = Join-Path $TauriDir "resources"
$JarFile = Join-Path (Join-Path $BackendDir "target") "backend-1.0-SNAPSHOT.jar"
$JlinkOutput = Join-Path (Join-Path $BackendDir "target") "runtime"

$LogFile = Join-Path $RootDir "build-desktop.log"

function Write-Log {
    param([string]$Message)
    $timestamp = Get-Date -Format "HH:mm:ss"
    $line = "[$timestamp] $Message"
    Write-Host $line
    Add-Content -Path $LogFile -Value $line
}

function Invoke-Native {
    param([string]$Description, [scriptblock]$Command)
    Write-Log "  $Description"
    & $Command 2>&1 | Out-File -FilePath $LogFile -Append
    if ($LASTEXITCODE -ne 0) {
        throw "$Description failed (exit code: $LASTEXITCODE)"
    }
}

# Clear previous log
Remove-Item -Path $LogFile -ErrorAction Ignore
Write-Log "=== Building Billery Desktop ==="

function Step {
    param([int]$Num, [string]$Name)
    Write-Log ""
    Write-Log ("--- Step {0}: {1} ---" -f $Num, $Name)
}

try {
    # Step 1: Build Vue frontend
    Step 1 "Building frontend"
    Set-Location $FrontendDir
    Invoke-Native "npm ci" { npm ci --legacy-peer-deps }
    Invoke-Native "npm run build" { npm run build }

    # Step 1.5: Copy frontend into Spring Boot static resources
    Step 1.5 "Copying frontend into backend"
    $staticDir = Join-Path $BackendDir "src\main\resources\static"
    if (Test-Path $staticDir) {
        Remove-Item -Recurse -Force (Join-Path $staticDir "*")
    }
    New-Item -ItemType Directory -Path $staticDir -Force | Out-Null
    Copy-Item -Recurse (Join-Path $FrontendDir "dist\*") $staticDir
    Write-Log "  Frontend copied to static resources"

    # Step 2: Build Spring Boot backend with desktop profile
    Step 2 "Building backend (desktop profile)"
    Set-Location $BackendDir
    Invoke-Native "mvn clean package -Pdesktop -DskipTests" { mvn clean package -Pdesktop -DskipTests }
    if (-not (Test-Path $JarFile)) {
        throw "JAR not found at $JarFile"
    }
    Write-Log "  JAR built: $(Get-Item $JarFile | Select-Object -ExpandProperty Length) bytes"

    # Verify JAR is a Spring Boot fat JAR (has repackage loader)
    Write-Log "  Verifying JAR contains BOOT-INF..."
    $jarContents = & jar tf $JarFile 2>$null
    if ($jarContents -match "BOOT-INF/") {
        Write-Log "  JAR verified: contains BOOT-INF/"
    } else {
        # Try listing with 7z or tar if jar command is not available
        $hasBootInf = $false
        if (Get-Command "tar" -ErrorAction SilentlyContinue) {
            $tarList = tar tf $JarFile 2>$null
            if ($tarList -match "BOOT-INF/") { $hasBootInf = $true }
        }
        if (-not $hasBootInf) {
            throw "JAR is not a Spring Boot fat JAR (missing BOOT-INF/)"
        }
    }

    # Step 3: Make the Java runtime with jlink from the JDK that built the JAR, like
    # build-desktop.sh: the same modules, German and English locale data (amounts as 1.234,56 €),
    # nothing downloaded (#22). The JAR is compiled for Java 25, so the JDK must be 25.
    Step 3 "Creating minimal JRE via jlink"
    $JreOutput = $JlinkOutput
    $JavaHome = $env:JAVA_HOME
    if (-not $JavaHome) {
        $javaCmd = Get-Command java -ErrorAction SilentlyContinue
        if (-not $javaCmd) { throw "No JDK found: set JAVA_HOME to a JDK 25." }
        $JavaHome = Split-Path -Parent (Split-Path -Parent $javaCmd.Source)
    }
    $JavaExe = Join-Path $JavaHome "bin\java.exe"
    $JlinkExe = Join-Path $JavaHome "bin\jlink.exe"
    $JdepsExe = Join-Path $JavaHome "bin\jdeps.exe"
    if (-not (Test-Path $JlinkExe)) { throw "jlink not found in ${JavaHome}: JAVA_HOME must point to a JDK 25, not a JRE." }
    $versionLine = (& $JavaExe -version 2>&1 | Select-Object -First 1).ToString()
    if ($versionLine -notmatch 'version "25') {
        throw "Building the desktop runtime needs JDK 25 (found: $versionLine). Set JAVA_HOME."
    }

    # Like build-desktop.sh: jdeps over the application classes and every library nested in the
    # Spring Boot JAR (BOOT-INF/lib); jdeps on the JAR itself sees only the launcher, which left out
    # jdk.xml.dom (the PDF renderer) and broke every PDF of the 0.5.0 desktop app.
    $DepsDir = Join-Path ([IO.Path]::GetTempPath()) ("billery-deps-" + [guid]::NewGuid())
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $DepsRoot = [IO.Path]::GetFullPath($DepsDir) + [IO.Path]::DirectorySeparatorChar
    $Zip = [IO.Compression.ZipFile]::OpenRead($JarFile)
    try {
        foreach ($Entry in $Zip.Entries) {
            if ($Entry.Name -and ($Entry.FullName -like "BOOT-INF/lib/*.jar" -or $Entry.FullName -like "BOOT-INF/classes/*")) {
                # No entry may land outside the temporary folder ("../" in a name: zip slip).
                $Dest = [IO.Path]::GetFullPath((Join-Path $DepsDir $Entry.FullName))
                if (-not $Dest.StartsWith($DepsRoot, [StringComparison]::OrdinalIgnoreCase)) {
                    throw "Unexpected path in ${JarFile}: $($Entry.FullName)"
                }
                New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Dest) | Out-Null
                [IO.Compression.ZipFileExtensions]::ExtractToFile($Entry, $Dest, $true)
            }
        }
    } finally { $Zip.Dispose() }
    $Targets = @(Get-ChildItem (Join-Path $DepsDir "BOOT-INF\lib") -Filter *.jar | ForEach-Object { $_.FullName }) + @(Join-Path $DepsDir "BOOT-INF\classes")
    $Found = foreach ($Target in $Targets) { & $JdepsExe --ignore-missing-deps --multi-release 25 --list-deps $Target 2>$null }
    $Modules = ($Found | ForEach-Object { ("$_".Trim() -split "/")[0] } | Where-Object { $_ -match '^(java|jdk)\.[a-z.]+$' } | Sort-Object -Unique) -join ","
    Remove-Item -Recurse -Force $DepsDir
    # Always in, the same list as build-desktop.sh: what the libraries of 0.5.0 need, locale data,
    # the modules reached only by reflection. If the discovery above fails, this still runs the app.
    $Extra = "java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,java.sql.rowset,java.transaction.xa,java.xml,java.xml.crypto,jdk.httpserver,jdk.jfr,jdk.localedata,jdk.management,jdk.net,jdk.unsupported,jdk.xml.dom"
    $Modules = if ($Modules) { "$Modules,$Extra" } else { $Extra }
    Write-Log "  Modules: $Modules"

    if (Test-Path $JreOutput) { Remove-Item -Recurse -Force $JreOutput }
    $JlinkArgs = @("--add-modules", $Modules, "--include-locales=de,en", "--output", $JreOutput,
                   "--strip-debug", "--no-header-files", "--no-man-pages", "--compress=zip-6")
    # A JDK without jmods (JEP 493) links from its own runtime image.
    $Jmods = Join-Path $JavaHome "jmods"
    if (Test-Path $Jmods) { $JlinkArgs = @("--module-path", $Jmods) + $JlinkArgs }
    Invoke-Native "jlink" { & $JlinkExe @JlinkArgs }
    Write-Log "  JRE created at $JreOutput"

    $jreSize = (Get-ChildItem -Recurse $JreOutput | Measure-Object -Property Length -Sum).Sum
    Write-Log "  JRE size: $([math]::Round($jreSize / 1MB, 1)) MB"

    # Step 4: Copy JAR and JRE into Tauri resources
    Step 4 "Copying artifacts to Tauri resources"
    if (Test-Path $ResourcesDir) {
        Remove-Item -Recurse -Force $ResourcesDir
    }
    New-Item -ItemType Directory -Path $ResourcesDir -Force | Out-Null

    Copy-Item $JarFile (Join-Path $ResourcesDir "app.jar")
    Write-Log "  Copied app.jar"

    Copy-Item -Recurse $JlinkOutput (Join-Path $ResourcesDir "runtime")
    Write-Log "  Copied runtime"

    Get-ChildItem -Recurse $ResourcesDir -Filter *.diz | Remove-Item -Force
    Get-ChildItem -Recurse $ResourcesDir -Filter src.zip | Remove-Item -Force
    Write-Log "  Resources prepared at: $ResourcesDir"

    # Verify JAR is repackaged (contains BOOT-INF/)
    $jar = Join-Path $ResourcesDir "app.jar"
    $size = (Get-Item $jar).Length
    if ($size -lt 10MB) {
        throw "JAR file is too small ($([math]::Round($size/1MB,1)) MB) - repackaging likely failed"
    }
    Write-Log "  JAR size: $([math]::Round($size/1MB,1)) MB"
    # Check for BOOT-INF in the resources copy
    $jarCheck = & jar tf $jar 2>$null
    if ($jarCheck -match "BOOT-INF/") {
        Write-Log "  JAR verified: contains BOOT-INF/"
    } else {
        throw "JAR in resources is missing BOOT-INF/ - not a Spring Boot fat JAR"
    }

    # Step 4.5: Install Tauri CLI dependencies
    Step 4.5 "Installing Tauri CLI dependencies"
    Set-Location $TauriDir
    if (-not (Test-Path (Join-Path $TauriDir "node_modules"))) {
        Invoke-Native "npm install" { npm install --legacy-peer-deps }
    } else {
        Write-Log "  node_modules already present, skipping npm install"
    }

    # Step 5: Build Tauri app
    Step 5 "Building Tauri app"
    Set-Location $TauriDir
    if ($TauriArgs) {
        Invoke-Native "npx tauri build" { npx tauri build $TauriArgs }
    } else {
        Invoke-Native "npx tauri build" { npx tauri build }
    }

    Write-Log ""
    Write-Log "=== Build complete! ==="
    $bundleDir = Join-Path (Join-Path (Join-Path $TauriDir "target") "release") "bundle"
    Write-Log "Check the following directory for installers:"
    Write-Log "  $bundleDir"
    if (Test-Path (Join-Path $bundleDir "nsis")) {
        $nsisFile = Get-ChildItem (Join-Path $bundleDir "nsis") -Filter *.exe | Select-Object -First 1
        if ($nsisFile) { Write-Log "  NSIS: $($nsisFile.FullName)" }
    }
    if (Test-Path (Join-Path $bundleDir "msi")) {
        $msiFile = Get-ChildItem (Join-Path $bundleDir "msi") -Filter *.msi | Select-Object -First 1
        if ($msiFile) { Write-Log "  MSI: $($msiFile.FullName)" }
    }

} catch {
    Write-Log ""
    Write-Log "ERROR: $_"
    Write-Log "Build failed. Check $LogFile for details."
    Write-Host "`nBuild failed. Full log at: $LogFile" -ForegroundColor Red
    exit 1
} finally {
    Set-Location $OriginalLocation
}
