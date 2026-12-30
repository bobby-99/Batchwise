param([switch]$AddWorkers)
$ErrorActionPreference = 'Stop'
$path = Join-Path $PSScriptRoot '../.env'
$names = 'CONSUMER_PASSWORD','PUBLISHER_PASSWORD','RABBIT_PASSWORD'
if ($AddWorkers) {
    $existing = Get-Content -LiteralPath $path | ForEach-Object { ($_ -split '=',2)[0] }
    $names = $names | Where-Object { $_ -notin $existing }
} else {
    if (Test-Path $path) { throw 'Existing .env preserved' }
    $names += 'APP_PASSWORD','AUTH_PASSWORD','MIGRATOR_PASSWORD','JWT_KEY','DEMO_PASSWORD'
}
$generator = [Security.Cryptography.RandomNumberGenerator]::Create()
$lines = foreach ($name in $names) {
    $bytes = New-Object byte[] 32
    $generator.GetBytes($bytes)
    $encoded = [Convert]::ToBase64String($bytes)
    if ($name -eq 'RABBIT_PASSWORD') { $encoded = $encoded.Replace('+','-').Replace('/','_').TrimEnd('=') }
    "$name=$encoded"
}
if ($lines) { $lines | Add-Content -Encoding ascii -LiteralPath $path }
$generator.Dispose()
