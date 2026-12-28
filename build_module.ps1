param(
  [Parameter(Mandatory=$true)]
  [string]$modPath,
  
  [Parameter(Mandatory=$true)]
  [string]$outZip
)

$ErrorActionPreference = 'Stop'

# Resolve to an absolute path: the zip-entry relative-path math below
# ($file.FullName.Substring($modPath.Length + 1)) requires it. A relative
# -modPath silently produces mangled zip entries like 'ect/.../module.prop'.
$modPath = (Resolve-Path $modPath).ProviderPath.TrimEnd('\')

# 1. Validate module.prop fields
$propFile = Join-Path $modPath 'module.prop'
if (-not (Test-Path $propFile)) {
    Write-Host '  [FAIL] Missing module.prop' -ForegroundColor Red
    exit 1
}
$propText = [System.IO.File]::ReadAllText($propFile)
foreach ($req in @('id=', 'name=', 'version=', 'versionCode=', 'author=', 'description=')) {
    if ($propText -notmatch ('(?m)^' + [regex]::Escape($req))) {
        Write-Host ('  [FAIL] module.prop is missing required field: ' + $req) -ForegroundColor Red
        exit 1
    }
}
if ($propText -match '(?m)^metamodule\s*=\s*true\b') {
    Write-Host '  [FAIL] module.prop sets metamodule=true, which conflicts with NoMount!' -ForegroundColor Red
    exit 1
}
Write-Host '  [OK] module.prop metadata fields validated' -ForegroundColor Green

# 2. Forbidden Safety & Bashism Rules
$rules = @(
    @{ Pat = 'mount\s+.*-o\s+[^\r\n]*\brw\b'; Reason = 'VBMETA RISK: Attempting to mount a partition as read-write (rw)' },
    @{ Pat = 'remount\s*,\s*rw';              Reason = 'VBMETA RISK: Attempting remount,rw on a partition' },
    @{ Pat = '/dev/block/';                   Reason = 'BRICK RISK: Direct block device access (/dev/block/) is forbidden' },
    @{ Pat = 'by-name/';                      Reason = 'BRICK RISK: Partition by-name access is forbidden' },
    @{ Pat = '\bdd\s+(if|of)=';               Reason = 'BRICK RISK: Raw disk dump (dd) command is forbidden' },
    @{ Pat = '\bfastboot\b';                  Reason = 'BRICK RISK: fastboot command inside module script' },
    @{ Pat = '\b(flash_image|bootctl|magiskboot|lptools|superrepack|simg2img|avbctl)\b'; Reason = 'BRICK RISK: Raw partition/image flashing tool is forbidden' },
    @{ Pat = 'blockdev\s+--setrw';            Reason = 'BRICK RISK: blockdev --setrw is forbidden on locked bootloader' },
    @{ Pat = 'echo\s+[123]\s*>\s*/proc/sys/vm/drop_caches'; Reason = 'DIRTYFRAG RISK: Dropping pagecache (1, 2 or 3) wipes DirtyFrag temp-root!' },
    @{ Pat = 'vm\.drop_caches\s*=\s*[123]';   Reason = 'DIRTYFRAG RISK: sysctl vm.drop_caches=1/2/3 wipes DirtyFrag temp-root!' },
    @{ Pat = '^#!/bin/bash';                  Reason = 'ANDROID SHELL ERROR: Use #!/system/bin/sh instead of #!/bin/bash' },
    @{ Pat = '\[\[\s+';                       Reason = 'POSIX SH ERROR: Avoid Bash [[ ]] syntax; use standard POSIX [ ]' },
    @{ Pat = '(?m)^\s*source\s+';             Reason = 'POSIX SH ERROR: Use dot (.) instead of bash source command' },
    @{ Pat = '(?m)^\s*declare\s+-[aA]';       Reason = 'POSIX SH ERROR: Bash arrays (declare -a) are not supported in Android sh' }
)

$textFiles = Get-ChildItem -Path $modPath -Include *.sh,*.prop,*.conf,*.md,*.list,*.rc -Recurse
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

foreach ($f in $textFiles) {
    $raw = [System.IO.File]::ReadAllText($f.FullName)
    # Normalize CRLF and CR to pure Unix LF (\n)
    $lf = $raw -replace "`r`n", "`n" -replace "`r", "`n"
    
    if ($f.Extension -eq '.sh') {
        # Check shebang on line 1
        if (-not $lf.StartsWith('#!/system/bin/sh')) {
            Write-Host ('  [FAIL] ' + $f.Name + ' must start with #!/system/bin/sh on line 1') -ForegroundColor Red
            exit 1
        }
        # Scan only non-comment lines for forbidden patterns
        $lines = $lf -split "`n"
        for ($i = 0; $i -lt $lines.Count; $i++) {
            $line = $lines[$i]
            if ($i -gt 0 -and $line -match '^\s*#') { continue }
            foreach ($r in $rules) {
                if ($line -match $r.Pat) {
                    Write-Host ('  [FAIL] ' + $f.Name + ' (Line ' + ($i+1) + '): ' + $r.Reason) -ForegroundColor Red
                    Write-Host ('         Code: ' + $line.Trim()) -ForegroundColor Yellow
                    exit 1
                }
            }
        }
        # Ensure customize.sh does not contain a top-level exit command
        if ($f.Name -eq 'customize.sh' -and $lf -match '(?m)^\s*exit(\s+\d+)?\s*$') {
            Write-Host '  [FAIL] customize.sh must NOT contain a top-level exit statement (it is sourced by KernelSU)' -ForegroundColor Red
            exit 1
        }
    }
    # Save file with strict UTF-8 (No BOM) and Unix LF line endings
    [System.IO.File]::WriteAllText($f.FullName, $lf, $utf8NoBom)
    Write-Host ('  [OK] Audited + UTF8-NoBOM + LF enforced: ' + $f.Name) -ForegroundColor Green
}

# 2b. NoMount & Temp-Root Mount Tree Advisories (non-fatal checks)
$mountRoots = @('system', 'vendor', 'product', 'system_ext', 'odm') | Where-Object { Test-Path (Join-Path $modPath $_) }
if ($mountRoots.Count -gt 0) {
    $mountedFiles = @()
    foreach ($mr in $mountRoots) {
        $mountedFiles += Get-ChildItem -Path (Join-Path $modPath $mr) -Recurse -File
    }
    $earlyInit = $mountedFiles | Where-Object { $_.FullName -match '(\\etc\\init\\.*\.rc$|\\fstab\.|\\ueventd\.rc$)' }
    if ($earlyInit) {
        Write-Host '  [WARN] Early-init files (*.rc/fstab/ueventd) are NOT re-parsed on DirtyFrag late-load + soft reboot.' -ForegroundColor Yellow
    }
    $zygoteTargets = $mountedFiles | Where-Object { $_.Name -match '^(framework\.jar|services\.jar)$' -or $_.Extension -eq '.apk' -or $_.FullName -match '\\(overlay|privapp-permissions)\\' }
    if ($zygoteTargets) {
        Write-Host '  [INFO] Zygote/system_server targets detected: activate with SOFT REBOOT (ksud late-load --soft-reboot).' -ForegroundColor Cyan
    }
}
$koFiles = Get-ChildItem -Path $modPath -Include *.ko -Recurse -File
if ($koFiles) {
    Write-Host '  [WARN] Kernel module (.ko) detected: verify android15-6.6 (arm64) compatibility.' -ForegroundColor Yellow
}

# 3. Build Android-Compatible ZIP with forward-slash (/) entry paths
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$outDir = Split-Path -Parent $outZip
if (-not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}

if (Test-Path $outZip) {
    Remove-Item $outZip -Force
}

$zipStream = [System.IO.File]::Open($outZip, [System.IO.FileMode]::Create)
$archive   = New-Object System.IO.Compression.ZipArchive($zipStream, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    $allFiles = Get-ChildItem -Path $modPath -Recurse -File
    foreach ($file in $allFiles) {
        $relPath = $file.FullName.Substring($modPath.Length + 1).Replace('\', '/')
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $file.FullName, $relPath, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally {
    $archive.Dispose()
    $zipStream.Dispose()
}

Write-Host ('  [OK] Created Android-ready ZIP (Unix / paths): ' + $outZip) -ForegroundColor Cyan
