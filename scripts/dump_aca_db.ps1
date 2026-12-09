<#
.SYNOPSIS
    Reports ACA table counts and policy, then exports the database schema and data,
    certificates, and reference manifests from the running aca container.

.PARAMETER OutputDirectory
    Host directory in which to create a new aca-db-* export folder (default: current directory).
    The folder contains hirs_db.sql, certificates/*.der, and manifests/*.bin. Each binary
    file contains the bytes as stored in the database and is named by its hex-encoded row ID.
#>
[CmdletBinding()]
param([string] $OutputDirectory = '.')

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

function Invoke-AcaSql {
    param([string] $Sql, [switch] $NoHeaders)

    $options = @('--batch', '--quick', '--max-allowed-packet=1G')
    if ($NoHeaders) { $options += '--skip-column-names' }
    & $docker exec -e MYSQL_PWD aca mysql -u hirs_db -D hirs_db @options -e $Sql
    if ($LASTEXITCODE -ne 0) { throw "ACA database query failed (exit code $LASTEXITCODE): $Sql" }
}

function Export-AcaDatabase {
    param([string] $Path)

    # Copy native stdout directly so Windows PowerShell does not re-encode the SQL dump.
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $docker
    $startInfo.Arguments = 'exec -e MYSQL_PWD aca mysqldump -u hirs_db --single-transaction --quick --hex-blob --no-tablespaces --max-allowed-packet=1G hirs_db'
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardOutput = $true
    $file = [IO.File]::Create($Path)
    try {
        $process = [Diagnostics.Process]::Start($startInfo)
        try {
            $process.StandardOutput.BaseStream.CopyTo($file)
            $process.WaitForExit()
            if ($process.ExitCode -ne 0) { throw "mysqldump failed (exit code $($process.ExitCode))." }
        }
        finally { $process.Dispose() }
    }
    finally { $file.Dispose() }
}

function Export-AcaBlobs {
    param([string] $Table, [string] $Column, [string] $Directory, [string] $Extension)

    [void][IO.Directory]::CreateDirectory($Directory)
    $count = 0
    # HEX keeps NULs, tabs, and newlines in the stored bytes out of the mysql output format.
    Invoke-AcaSql -NoHeaders "select hex(id), hex($Column) from $Table where $Column is not null" |
        ForEach-Object {
            $id, $hex = $_ -split "`t", 2
            if ($id -notmatch '\A[0-9a-f]+\z' -or $null -eq $hex -or $hex.Length % 2 -ne 0) {
                throw "Unexpected binary export data from $Table."
            }
            if ($PSVersionTable.PSVersion -ge [version]'7.1') {
                $bytes = [Convert]::FromHexString($hex)
            }
            else {
                $bytes = New-Object 'byte[]' ($hex.Length / 2)
                for ($i = 0; $i -lt $bytes.Length; $i++) {
                    $bytes[$i] = [Convert]::ToByte($hex.Substring(2 * $i, 2), 16)
                }
            }
            $path = Join-Path $Directory ($id.ToLowerInvariant() + $Extension)
            [IO.File]::WriteAllBytes($path, $bytes)
            $count++
        }
    return $count
}

$previousMysqlPassword = $env:MYSQL_PWD
$partialDirectory = $null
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

    Write-Host 'ACA database tables (name, rows)' -ForegroundColor Cyan
    $tables = Invoke-AcaSql -NoHeaders "select table_name from information_schema.tables where table_schema = database() and table_type = 'BASE TABLE' order by table_name"
    foreach ($table in $tables) {
        $name = "$table".Trim()
        if ($name -notmatch '^[A-Za-z0-9_]+$') { continue }
        $count = Invoke-AcaSql -NoHeaders "select count(*) from $name"
        Write-Host ('  {0,-55} {1}' -f $name, "$count".Trim())
    }

    Write-Host ''
    Write-Host 'ACA policy settings' -ForegroundColor Cyan
    # \G prints one setting per line, whatever columns this ACA version has.
    Invoke-AcaSql 'select * from PolicySettings\G'

    $outputRoot = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
    $exportName = 'aca-db-{0}-{1}' -f (Get-Date -Format 'yyyyMMdd_HHmmss'), ([guid]::NewGuid().ToString('N').Substring(0, 8))
    $exportDirectory = Join-Path $outputRoot $exportName
    $partialDirectory = "$exportDirectory.partial"
    [void][IO.Directory]::CreateDirectory($partialDirectory)

    Write-Host ''
    Write-Host 'Exporting ACA database' -ForegroundColor Cyan
    Export-AcaDatabase (Join-Path $partialDirectory 'hirs_db.sql')
    $certificates = Export-AcaBlobs 'Certificate' 'certificateBytes' (Join-Path $partialDirectory 'certificates') '.der'
    $manifests = Export-AcaBlobs 'ReferenceManifest' 'rimBytes' (Join-Path $partialDirectory 'manifests') '.bin'
    [IO.Directory]::Move($partialDirectory, $exportDirectory)
    Write-Host "Exported hirs_db.sql, $certificates certificate(s), and $manifests manifest(s) to $exportDirectory"
}
catch {
    Write-Error $_.Exception.Message -ErrorAction Continue
    if ($partialDirectory -and [IO.Directory]::Exists($partialDirectory)) {
        Write-Host "Incomplete export: $partialDirectory"
    }
    exit 1
}
finally { $env:MYSQL_PWD = $previousMysqlPassword }
