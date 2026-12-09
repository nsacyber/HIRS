<#
.SYNOPSIS
    Reports ACA table counts and policy, then exports the database schema and data,
    certificates, and reference manifests from the running aca container.

.PARAMETER OutputDirectory
    Host directory in which to create a new aca-db-* export folder (default: current directory).
    The folder contains hirs_db.sql, summary.txt, certificates and manifests grouped by type,
    and config/ with the container's HIRS files (excluding embeddedtomcat).
    Missing names and filename collisions fall back to the hex-encoded database row ID.
#>
[CmdletBinding()]
param([string] $OutputDirectory = '.')

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

function Invoke-AcaSql {
    param([string] $Sql, [switch] $NoHeaders)

    $options = @('--batch', '--quick', '--binary-as-hex', '--max-allowed-packet=1G')
    if ($NoHeaders) { $options += '--skip-column-names' }
    & $docker exec -e MYSQL_PWD aca mysql -u hirs_db -D hirs_db @options -e $Sql
    if ($LASTEXITCODE -ne 0) { throw "ACA database query failed (exit code $LASTEXITCODE): $Sql" }
}

function Save-DockerOutput {
    param([string] $Arguments, [IO.Stream] $Destination, [string] $Operation)

    # Copy native stdout directly so Windows PowerShell does not re-encode SQL or ZIP bytes.
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $docker
    $startInfo.Arguments = $Arguments
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardOutput = $true
    $process = [Diagnostics.Process]::Start($startInfo)
    try {
        $process.StandardOutput.BaseStream.CopyTo($Destination)
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "$Operation failed (exit code $($process.ExitCode))." }
    }
    finally { $process.Dispose() }
}

function Export-AcaDatabase {
    param([string] $Path)

    $file = [IO.File]::Create($Path)
    try {
        Save-DockerOutput 'exec -e MYSQL_PWD aca mysqldump -u hirs_db --single-transaction --quick --hex-blob --no-tablespaces --max-allowed-packet=1G hirs_db' $file 'mysqldump'
    }
    finally { $file.Dispose() }
}

function Export-WindowsAcaConfig {
    param([string] $Directory)

    # ZIP creation supports a non-seekable stream. No temporary files are needed in the container.
    $command = @'
$ErrorActionPreference = 'Stop'
$root = 'C:\ProgramData\hirs'
$output = [Console]::OpenStandardOutput()
$zip = [IO.Compression.ZipArchive]::new($output, [IO.Compression.ZipArchiveMode]::Create)
try {
    Get-ChildItem -LiteralPath $root -Force | Where-Object { $_.Name -ne 'embeddedtomcat' } |
        ForEach-Object {
            $_
            if ($_.PSIsContainer) { Get-ChildItem -LiteralPath $_.FullName -Recurse -Force }
        } | ForEach-Object {
            $name = $_.FullName.Substring($root.Length + 1).Replace('\', '/')
            if ($_.PSIsContainer) { [void]$zip.CreateEntry("$name/"); return }

            # Allow the running ACA to keep writing to its logs during the export.
            $share = [IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete
            $file = [IO.File]::Open($_.FullName, [IO.FileMode]::Open, [IO.FileAccess]::Read, $share)
            try {
                $entry = $zip.CreateEntry($name).Open()
                try { $file.CopyTo($entry) }
                finally { $entry.Dispose() }
            }
            finally { $file.Dispose() }
        }
}
finally { $zip.Dispose() }
'@
    $encodedCommand = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($command))
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archivePath = "$Directory.zip"
    $archive = [IO.File]::Open($archivePath, [IO.FileMode]::CreateNew)
    try {
        try {
            Save-DockerOutput "exec aca pwsh -NoProfile -NonInteractive -EncodedCommand $encodedCommand" $archive 'Windows ACA configuration export'
        }
        finally { $archive.Dispose() }
        [IO.Compression.ZipFile]::ExtractToDirectory($archivePath, $Directory)
    }
    finally { [IO.File]::Delete($archivePath) }
}

function Export-AcaConfig {
    param([string] $Directory)

    if ($platform -eq 'windows') {
        Export-WindowsAcaConfig $Directory
        return
    }
    $source = '/etc/hirs'
    $entries = & $docker exec aca find $source -mindepth 1 -maxdepth 1 -printf '%f\n'
    if ($LASTEXITCODE -ne 0) { throw "Could not list ACA configuration in $source (exit code $LASTEXITCODE)." }

    [void][IO.Directory]::CreateDirectory($Directory)
    foreach ($entry in $entries) {
        if ($entry -eq 'embeddedtomcat') { continue }
        & $docker cp "aca:$source/$entry" $Directory
        if ($LASTEXITCODE -ne 0) { throw "Could not copy $source/$entry (exit code $LASTEXITCODE)." }
    }
}

function ConvertFrom-AcaHex {
    param([string] $Hex)

    if ($null -eq $Hex -or $Hex.Length % 2 -ne 0) { throw 'Invalid hexadecimal export data.' }
    if ($PSVersionTable.PSVersion -ge [version]'7.1') {
        return ,([Convert]::FromHexString($Hex))
    }
    $bytes = New-Object 'byte[]' ($Hex.Length / 2)
    for ($i = 0; $i -lt $bytes.Length; $i++) {
        $bytes[$i] = [Convert]::ToByte($Hex.Substring(2 * $i, 2), 16)
    }
    return ,$bytes
}

function Get-AcaIssuerName {
    param([string] $Issuer)

    # Prefer the common name, then the organization or organizational unit. Respect escaped
    # separators so a comma or plus inside an attribute value does not split the name.
    $attributes = [regex]::Matches($Issuer, '(?:\\.|[^\\,+])+')
    foreach ($key in 'CN', 'O', 'OU') {
        foreach ($attribute in $attributes) {
            if ($attribute.Value -match "^\s*$key\s*=\s*(.+)$") {
                $name = $Matches[1] -replace '\\([,+\\])', '$1' -replace '\s', ''
                if ($name) { return $name }
            }
        }
    }
}

function Export-AcaBlobs {
    param([string] $Table, [string] $Column, [string] $Directory,
          [hashtable] $Types, [string] $DefaultSuffix, [switch] $Certificates)

    foreach ($folder in (@('other') + @($Types.Values | ForEach-Object { $_.Folder }) | Sort-Object -Unique)) {
        [void][IO.Directory]::CreateDirectory((Join-Path $Directory $folder))
    }
    $extra = "'', null"
    if ($Certificates) { $extra = "hex(convert(coalesce(issuerSorted, '') using utf8mb4)), ldevID+0" }
    $usedPaths = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    $count = 0
    # HEX protects filenames and blobs from mysql's text escaping and console encoding.
    Invoke-AcaSql -NoHeaders "select hex(id), DTYPE, hex(convert(coalesce(deviceName, '') using utf8mb4)), $extra, hex($Column) from $Table where $Column is not null order by id" |
        ForEach-Object {
            $id, $type, $deviceHex, $issuerHex, $ldevId, $hex = $_ -split "`t", 6
            if ($id -notmatch '\A[0-9a-f]+\z' -or $null -eq $hex) {
                throw "Unexpected binary export data from $Table."
            }
            $id = $id.ToLowerInvariant()
            if ($type -in 'IssuedAttestationCertificate', 'IssuedAttestationCertificates' -and $ldevId -in '0', '1') {
                $type = "IssuedAttestationCertificate:$ldevId"
            }
            $rule = $Types[$type]
            $folder = 'other'
            $suffix = $DefaultSuffix
            $stem = ''
            if ($rule) {
                $folder = $rule.Folder
                $suffix = $rule.Suffix
                $name = ''
                if ($folder -eq 'trust') {
                    $name = Get-AcaIssuerName ([Text.Encoding]::UTF8.GetString((ConvertFrom-AcaHex $issuerHex)))
                }
                elseif ($folder -ne 'issued_attestation') {
                    $name = [Text.Encoding]::UTF8.GetString((ConvertFrom-AcaHex $deviceHex))
                }
                if (-not [string]::IsNullOrWhiteSpace($name)) {
                    $name = ($name.Trim() -replace '[<>:"/\\|?*\x00-\x1f]', '_').TrimEnd('.', ' ')
                    if ($name) { $stem = $rule.Prefix + $name }
                }
            }
            # Use the ID for reserved Windows names and names too long for a single path segment.
            if (-not $stem -or $stem -match '^(CON|PRN|AUX|NUL|(?:COM|LPT)[1-9\u00b9\u00b2\u00b3])(?:\.|$)' -or
                [Text.Encoding]::UTF8.GetByteCount($stem + $suffix) -gt 255) { $stem = $id }
            $targetDirectory = Join-Path $Directory $folder
            $path = Join-Path $targetDirectory ($stem + $suffix)
            $duplicate = 0
            while (-not $usedPaths.Add($path)) {
                $duplicate++
                $fallback = if ($duplicate -eq 1) { $id } else { "$id-$duplicate" }
                $path = Join-Path $targetDirectory ($fallback + $suffix)
            }
            [IO.File]::WriteAllBytes($path, (ConvertFrom-AcaHex $hex))
            $count++
        }
    return $count
}

function Write-Summary {
    param([string] $Line = '', [ConsoleColor] $Color = [ConsoleColor]::Gray)

    Write-Host $Line -ForegroundColor $Color
    if ($summary) { $summary.WriteLine($Line) }
}

$certificateTypes = @{
    EndorsementCredential         = @{ Folder = 'endorsement'; Suffix = '.cer'; Prefix = 'ek.' }
    PlatformCredential            = @{ Folder = 'platform'; Suffix = '.cer' }
    'IssuedAttestationCertificate:0' = @{ Folder = 'identity'; Suffix = '.cer'; Prefix = 'iak.' }
    'IssuedAttestationCertificate:1' = @{ Folder = 'identity'; Suffix = '.cer'; Prefix = 'ldevid.' }
    IssuedAttestationCertificate  = @{ Folder = 'issued_attestation'; Suffix = '.cer' }
    CertificateAuthorityCredential = @{ Folder = 'trust'; Suffix = '.cer' }
}
$certificateTypes.EndorsementCertificate = $certificateTypes.EndorsementCertificates = $certificateTypes.EndorsementCredential
$certificateTypes.PlatformCertificate = $certificateTypes.PlatformCertificates = $certificateTypes.PlatformCredential
$certificateTypes.IssuedAttestationCertificates = $certificateTypes.IssuedAttestationCertificate
$certificateTypes.CertificateAuthorityCredentials = $certificateTypes.CertificateAuthorityCredential

$manifestTypes = @{
    BaseReferenceManifest      = @{ Folder = 'base'; Suffix = '.swidtag' }
    SupportReferenceManifest   = @{ Folder = 'support'; Suffix = '.rimel' }
    EventLogMeasurements       = @{ Folder = 'eventlog'; Suffix = '.measurements' }
    ComponentMeasurements      = @{ Folder = 'component'; Suffix = '.componentmeasurements' }
    ComponentReferenceManifest = @{ Folder = 'component'; Suffix = '.bin' }
}

$previousMysqlPassword = $env:MYSQL_PWD
$partialDirectory = $null
$summary = $null
try {
    $docker = (Get-Command docker -CommandType Application | Select-Object -First 1).Source
    $platform = & $docker inspect --format '{{.Platform}}' aca
    if ($LASTEXITCODE -ne 0) { throw "Could not inspect the 'aca' container (docker ps)." }
    if ($platform -eq 'windows') {
        $lines = & $docker exec aca cmd /c type 'C:\ProgramData\hirs\aca\aca.properties'
    }
    else {
        $lines = & $docker exec aca cat /etc/hirs/aca/aca.properties
    }
    $password = $null
    foreach ($line in $lines) {
        if ($line -match '^\s*hirs_db_password\s*=\s*(.+?)\s*$') { $password = $Matches[1] }
    }
    if (-not $password) {
        throw "Could not read the database password from the 'aca' container. Is it running? (docker ps)"
    }
    $env:MYSQL_PWD = $password

    $outputRoot = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
    $exportName = 'aca-db-{0}-{1}' -f (Get-Date -Format 'yyyyMMdd_HHmmss'), ([guid]::NewGuid().ToString('N').Substring(0, 8))
    $exportDirectory = Join-Path $outputRoot $exportName
    $partialDirectory = "$exportDirectory.partial"
    [void][IO.Directory]::CreateDirectory($partialDirectory)
    $summary = [IO.StreamWriter]::new((Join-Path $partialDirectory 'summary.txt'))
    $summary.AutoFlush = $true

    Write-Summary 'ACA database tables (name, rows)' Cyan
    $tables = Invoke-AcaSql -NoHeaders "select table_name from information_schema.tables where table_schema = database() and table_type = 'BASE TABLE' order by table_name"
    foreach ($table in $tables) {
        $name = "$table".Trim()
        if ($name -notmatch '^[A-Za-z0-9_]+$') { continue }
        $count = Invoke-AcaSql -NoHeaders "select count(*) from $name"
        Write-Summary ('  {0,-55} {1}' -f $name, "$count".Trim())
    }

    Write-Summary
    Write-Summary 'ACA policy settings' Cyan
    # \G prints one setting per line, whatever columns this ACA version has.
    Invoke-AcaSql 'select * from PolicySettings\G' | ForEach-Object { Write-Summary $_ }

    Write-Summary
    Write-Summary 'Exporting ACA database' Cyan
    Export-AcaDatabase (Join-Path $partialDirectory 'hirs_db.sql')
    $certificates = Export-AcaBlobs 'Certificate' 'certificateBytes' (Join-Path $partialDirectory 'certificates') $certificateTypes '.cer' -Certificates
    $manifests = Export-AcaBlobs 'ReferenceManifest' 'rimBytes' (Join-Path $partialDirectory 'manifests') $manifestTypes '.bin'
    Write-Summary 'Copying ACA configuration to config/' Cyan
    Export-AcaConfig (Join-Path $partialDirectory 'config')
    $result = "Exported hirs_db.sql, config/, $certificates certificate(s), and $manifests manifest(s) to $exportDirectory"
    $summary.WriteLine($result)
    $summary.Dispose()
    $summary = $null
    [IO.Directory]::Move($partialDirectory, $exportDirectory)
    Write-Summary $result
}
catch {
    Write-Error $_.Exception.Message -ErrorAction Continue
    if ($partialDirectory -and [IO.Directory]::Exists($partialDirectory)) {
        if ($summary) { $summary.WriteLine($_.Exception.Message) }
        Write-Host "Incomplete export: $partialDirectory"
    }
    exit 1
}
finally {
    if ($summary) { $summary.Dispose() }
    $env:MYSQL_PWD = $previousMysqlPassword
}
